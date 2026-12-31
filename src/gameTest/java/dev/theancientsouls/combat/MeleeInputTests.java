package dev.theancientsouls.combat;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MeleeInputTests {
    private static final class Fighter extends FakePlayer {
        Fighter(GameTestHelper test) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-contact"));
            setGameMode(GameType.SURVIVAL);
            setPos(test.absolutePos(new BlockPos(1, 1, 1)).getBottomCenter());
            setYRot(0);
            setXRot(14);
            setOnGround(true);
            PlayerState.setSkill(this, "attack", 30);
            var sword = Equipment.create("sword", "iron");
            setItemInHand(InteractionHand.MAIN_HAND, sword);
            sword.forEachModifier(EquipmentSlot.MAINHAND, (key, mod) -> getAttribute(key).addOrUpdateTransientModifier(mod));
            ready();
        }

        void ready() {
            advance(30);
        }

        void advance(int ticks) {
            tickCount += ticks;
            attackStrengthTicker = 60;
        }

        // FakePlayer.tick skips the normal equipment change comparison.
        void equip(EquipmentSlot slot, ItemStack stack) {
            var before = getItemBySlot(slot).copy();
            setItemSlot(slot, stack);
            Combat.equipmentChanged(new LivingEquipmentChangeEvent(this, slot, before, getItemBySlot(slot)));
        }
    }

    private static Cow target(GameTestHelper test) {
        var cow = test.spawn(EntityType.COW, 1, 1, 3);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(60);
        cow.setHealth(60);
        return cow;
    }

    @GameTest(template = "empty")
    public static void highFencePostAndOpenSide(GameTestHelper test) {
        var p = new Fighter(test);
        var cow = target(test);
        // The whole ray is above the fence's block cell. At the post it is
        // about 1.37 blocks above the floor, below the 1.5-block collision top.
        test.setBlock(1, 1, 2, Blocks.OAK_FENCE);
        p.attack(cow);
        Combat.receive(p, new Combat.Action(0, 1));
        test.assertTrue(cow.getHealth() == 60 && !p.getMainHandItem().isDamaged() && Combat.stamina(p) == 100,
            "normal or heavy strike crossed the top of a fence post");
        // Shift the ray beside the post but keep it inside the same cow's box.
        p.setPos(p.position().add(.32, 0, 0));
        Combat.receive(p, new Combat.Action(0, 2));
        test.assertTrue(Math.abs(cow.getHealth() - 49.2f) < .001f && p.getMainHandItem().getDamageValue() == 1
            && Combat.stamina(p) == 80, "empty space beside the post blocked a valid heavy hit");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void slabOpeningAndOffhandAxeReach(GameTestHelper test) {
        var p = new Fighter(test);
        var cow = target(test);
        p.setXRot(18);
        PlayerState.setSkill(p, "gathering", 30);
        var axe = Equipment.create("axe", "iron");
        p.setItemInHand(InteractionHand.OFF_HAND, axe);
        var pos = new BlockPos(1, 2, 2);
        var slab = Blocks.STONE_SLAB.defaultBlockState();
        test.setBlock(pos, slab.setValue(SlabBlock.TYPE, SlabType.BOTTOM));
        p.attack(cow);
        test.assertTrue(cow.getHealth() == 60 && !p.getMainHandItem().isDamaged(), "hit through the lower slab");
        test.setBlock(pos, slab.setValue(SlabBlock.TYPE, SlabType.TOP));
        p.attack(cow);
        test.assertTrue(cow.getHealth() == 54 && !axe.isDamaged(), "gap below slab missed or used the offhand");
        test.setBlock(pos, Blocks.AIR.defaultBlockState());
        p.ready();
        p.setXRot(8);
        cow.invulnerableTime = 0;
        cow.setPos(p.position().add(0, 0, 3.18));
        test.assertTrue(Stroke.CUT.reaches(p, cow), "fixture outside main sword reach");
        p.attack(cow);
        test.assertTrue(cow.getHealth() == 54 && !axe.isDamaged(), "offhand axe inherited sword reach");
        cow.setPos(p.position().add(0, 0, 3));
        p.attack(cow);
        test.assertTrue(cow.getHealth() == 46 && axe.getDamageValue() == 2 && p.getMainHandItem().getDamageValue() == 1
            && Combat.stamina(p) == 100, "out-of-reach input spent the axe turn or charged stamina");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void temporaryHandChangeResetsComboOnly(GameTestHelper test) {
        var p = new Fighter(test);
        var cow = target(test);
        var main = p.getMainHandItem();
        var off = Equipment.create("sword", "frost_iron");
        p.equip(EquipmentSlot.OFFHAND, off);
        p.attack(cow);
        for (var slot : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
            var original = p.getItemBySlot(slot);
            p.equip(slot, ItemStack.EMPTY);
            p.equip(slot, original);
            cow.invulnerableTime = 0;
            p.advance(1);
            float before = cow.getHealth();
            p.attack(cow);
            test.assertTrue(cow.getHealth() == before, "switch reset recovery " + slot);
            p.ready();
            var unworn = main.copy();
            p.attack(cow);
            test.assertTrue(cow.getHealth() == before - 6 && !off.isDamaged(), "stale offhand turn " + slot);
            Combat.equipmentChanged(new LivingEquipmentChangeEvent(p, EquipmentSlot.MAINHAND, unworn, main));
        }
        cow.invulnerableTime = 0;
        p.ready();
        p.attack(cow);
        test.assertTrue(cow.getHealth() == 35 && main.getDamageValue() == 3 && off.getDamageValue() == 1
            && Combat.stamina(p) == 100, "ordinary wear reset the combo");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void heavyBurstAtRecoveryBoundary(GameTestHelper test) {
        var p = new Fighter(test);
        var cow = target(test);
        PlayerState.vitals(p).putFloat("stamina", 19);
        Combat.receive(p, new Combat.Action(0, 1));
        test.assertTrue(cow.getHealth() == 60 && Combat.stamina(p) == 19, "insufficient stamina still struck");
        PlayerState.vitals(p).putFloat("stamina", 40);
        Combat.receive(p, new Combat.Action(0, 1));
        test.assertTrue(cow.getHealth() == 60 && Combat.stamina(p) == 40, "replayed a rejected request");
        Combat.receive(p, new Combat.Action(0, 2));
        cow.invulnerableTime = 0;
        p.advance(19);
        for (int sequence = 3; sequence <= 10; sequence++) Combat.receive(p, new Combat.Action(0, sequence));
        p.advance(1);
        Combat.receive(p, new Combat.Action(0, 10));
        test.assertTrue(Math.abs(cow.getHealth() - 49.2f) < .001f && Combat.stamina(p) == 20
            && p.getMainHandItem().getDamageValue() == 1, "cooldown burst spent stamina or queued damage");
        Combat.receive(p, new Combat.Action(0, 11));
        test.assertTrue(Math.abs(cow.getHealth() - 38.4f) < .001f && Combat.stamina(p) == 0,
            "fresh heavy failed at the twenty-tick boundary");
        p.ready();
        cow.invulnerableTime = 0;
        p.attack(cow);
        test.assertTrue(Math.abs(cow.getHealth() - 32.4f) < .001f && Combat.stamina(p) == 0
            && p.getMainHandItem().getDamageValue() == 3, "zero stamina blocked an ordinary follow-up");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void heavyThroughTrapdoorGapOnlyOnce(GameTestHelper test) {
        var p = new Fighter(test);
        var cow = target(test);
        var pos = new BlockPos(1, 2, 2);
        var hatch = Blocks.OAK_TRAPDOOR.defaultBlockState();
        test.setBlock(pos, hatch.setValue(TrapDoorBlock.OPEN, true));
        var blocked = new Combat.Action(0, 10);
        Combat.receive(p, blocked);
        test.assertTrue(cow.getHealth() == 60 && Combat.stamina(p) == 100, "vertical hatch did not block the hit");
        test.setBlock(pos, hatch);
        Combat.receive(p, blocked);
        test.assertTrue(cow.getHealth() == 60 && Combat.stamina(p) == 100, "blocked input replayed after cover moved");
        var accepted = new Combat.Action(0, 11);
        Combat.receive(p, accepted);
        float health = cow.getHealth();
        test.assertTrue(health < 60 && Combat.stamina(p) == 80, "horizontal hatch blocked the opening above it");
        p.ready();
        cow.invulnerableTime = 0;
        Combat.receive(p, accepted);
        test.assertTrue(cow.getHealth() == health && Combat.stamina(p) == 80 && p.getMainHandItem().getDamageValue() == 1,
            "late duplicate heavy hit after cooldown");
        Combat.receive(p, new Combat.Action(0, 12));
        test.assertTrue(cow.getHealth() < health && Combat.stamina(p) == 60, "fresh heavy did not recover");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void dodgeSequenceIsPerConnection(GameTestHelper test) {
        var p = new Fighter(test);
        var second = new Fighter(test);
        var dodge = new Combat.Action(3, Integer.MAX_VALUE);
        var cooldown = new Combat.Action(1, Integer.MIN_VALUE);
        Combat.receive(p, dodge);
        Combat.receive(second, dodge);
        Combat.receive(p, cooldown);
        p.ready();
        Combat.receive(p, dodge);
        Combat.receive(p, cooldown);
        test.assertTrue(Combat.stamina(p) == 75 && Combat.stamina(second) == 75 && p.getDeltaMovement().x < -0.8,
            "late or reordered dodge charged twice, or sequence leaked across players");
        Combat.receive(p, new Combat.Action(1, Integer.MIN_VALUE + 1));
        test.assertTrue(Combat.stamina(p) == 50 && p.getDeltaMovement().z > 0.8, "sequence wrap blocked fresh dodge");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void sweepUsesOneContactPoint(GameTestHelper test) {
        var p = new Fighter(test);
        p.setXRot(0);
        var cow = target(test);
        // The near corner is 2.97 blocks away, but the sweep ray enters the box at 3.04.
        cow.setPos(p.position().add(2.95, 0.5, 2.05));
        test.assertTrue(cow.getBoundingBox().distanceToSqr(p.getEyePosition()) < 9 && !Stroke.CUT.reaches(p, cow),
            "a different corner extended the sweep beyond its reach");
        cow.setPos(p.position().add(2.85, 0.5, 2.05));
        test.assertTrue(Stroke.CUT.reaches(p, cow), "reachable front surface was rejected because center was too far");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void blockedOffhandAndArmRecovery(GameTestHelper test) {
        var p = new Fighter(test);
        var cow = target(test);
        var off = Equipment.create("sword", "frost_iron");
        p.setItemInHand(InteractionHand.OFF_HAND, off);
        p.attack(cow);
        p.ready();
        cow.invulnerableTime = 0;
        test.setBlock(1, 2, 2, Blocks.STONE);
        p.attack(cow);
        Combat.receive(p, new Combat.Action(0, 1));
        test.assertTrue(cow.getHealth() == 54 && !off.isDamaged(), "offhand crossed cover or wore on a miss");
        test.setBlock(1, 2, 2, Blocks.AIR);
        p.attack(cow);
        test.assertTrue(cow.getHealth() == 47 && off.getDamageValue() == 1, "blocked hit spent the offhand turn");
        p.ready();
        cow.invulnerableTime = 0;
        PlayerState.vitals(p).putFloat("hp_left_arm", 0);
        p.attack(cow);
        p.ready();
        cow.invulnerableTime = 0;
        PlayerState.vitals(p).putFloat("hp_left_arm", 6);
        p.attack(cow);
        test.assertTrue(p.getMainHandItem().getDamageValue() == 3 && off.getDamageValue() == 1 && Combat.stamina(p) == 100,
            "restored arm borrowed a stale offhand turn or ordinary attacks charged stamina");
        test.succeed();
    }
}
