package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class CombatTests {
    private static final class Fighter extends FakePlayer {
        Fighter(GameTestHelper test, String kind) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-fighter"));
            setGameMode(GameType.SURVIVAL);
            setPos(test.absolutePos(new BlockPos(2, 1, 1)).getBottomCenter());
            setYRot(0);
            setXRot(16);
            setOnGround(true);
            PlayerState.setSkill(this, "attack", 30);
            PlayerState.setSkill(this, "gathering", 30);
            var weapon = Equipment.create(kind, "iron");
            setItemInHand(InteractionHand.MAIN_HAND, weapon);
            // FakePlayer.tick is empty. Apply the equipped modifiers and advance the attack clock explicitly.
            weapon.forEachModifier(EquipmentSlot.MAINHAND, (key, mod) -> getAttribute(key).addOrUpdateTransientModifier(mod));
            ready();
        }

        void ready() {
            tickCount += 30;
            attackStrengthTicker = 60;
        }
    }

    private static Cow target(GameTestHelper test, int x, int z) {
        var cow = test.spawn(EntityType.COW, x, 1, z);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(60);
        cow.setHealth(60);
        return cow;
    }

    @GameTest(template = "empty")
    public static void swordArcAndThrust(GameTestHelper test) {
        var p = new Fighter(test, "sword");
        PlayerState.vitals(p).putFloat("stamina", 0);
        var center = target(test, 2, 3);
        var side = target(test, 4, 3);
        var rear = target(test, 2, 0);
        var dog = test.spawn(EntityType.WOLF, 1, 1, 3);
        dog.tame(p);
        float dogHp = dog.getHealth();
        p.attack(dog);
        p.attack(rear);
        p.attack(center);
        test.assertTrue(dog.getHealth() == dogHp && rear.getHealth() == 60, "ally or rear target was hit");
        test.assertTrue(side.getHealth() < 60 && center.getHealth() == 54, "sword arc missed or duplicated the primary");
        test.assertTrue(p.getMainHandItem().getDamageValue() == 1, "sweep wore the blade twice");
        p.ready();
        side.invulnerableTime = center.invulnerableTime = 0;
        float before = side.getHealth();
        p.attack(center);
        test.assertTrue(side.getHealth() < before, "return cut failed");
        p.ready();
        side.invulnerableTime = center.invulnerableTime = 0;
        before = side.getHealth();
        p.attack(center);
        test.assertTrue(side.getHealth() == before && center.getHealth() < 42, "thrust swept or lost the finisher");
        test.assertTrue(Combat.stamina(p) == 0, "ordinary chain changed stamina");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void axeArcAndOffhand(GameTestHelper test) {
        var p = new Fighter(test, "axe");
        var off = Equipment.create("sword", "frost_iron");
        p.setItemInHand(InteractionHand.OFF_HAND, off);
        var center = target(test, 2, 3);
        var side = target(test, 4, 3);
        p.attack(center);
        test.assertTrue(center.getHealth() == 52 && side.getHealth() == 60 && !off.isDamaged()
            && !center.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "axe borrowed offhand arc or trait");
        p.ready();
        center.invulnerableTime = 0;
        p.attack(center);
        test.assertTrue(center.getHealth() == 45 && center.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
            && side.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "wrong offhand damage or frost effect");
        test.assertTrue(p.getMainHandItem().getDamageValue() == 2 && off.getDamageValue() == 1,
            "wrong hand wore down");
        p.ready();
        center.invulnerableTime = 0;
        p.attack(center);
        test.assertTrue(center.getHealth() == 35 && off.getDamageValue() == 1, "axe chop did not follow offhand");
        p.ready();
        center.invulnerableTime = 0;
        PlayerState.vitals(p).putFloat("hp_left_arm", 0);
        p.attack(center);
        test.assertTrue(off.getDamageValue() == 1 && p.getMainHandItem().getDamageValue() == 6,
            "disabled arm still attacked");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void heavyAndCover(GameTestHelper test) {
        var p = new Fighter(test, "sword");
        var center = target(test, 2, 3);
        var side = target(test, 3, 3);
        test.setBlock(2, 2, 2, Blocks.STONE);
        p.attack(center);
        Combat.action(p, 0);
        test.assertTrue(center.getHealth() == 60 && Combat.stamina(p) == 100, "wall let a hit through");
        test.setBlock(2, 2, 2, Blocks.AIR);
        Combat.action(p, 0);
        center.invulnerableTime = 0;
        Combat.action(p, 0);
        p.attack(center);
        test.assertTrue(Math.abs(center.getHealth() - 49.2f) < 0.001f && side.getHealth() == 60
            && Combat.stamina(p) == 80 && p.getMainHandItem().getDamageValue() == 1, "heavy repeated or swept");
        p.ready();
        test.setBlock(3, 2, 3, Blocks.STONE);
        p.attack(center);
        test.assertTrue(center.getHealth() < 49.2f && side.getHealth() == 60, "sweep crossed cover");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void dodgeRecovery(GameTestHelper test) {
        var p = new Fighter(test, "sword");
        Combat.action(p, 3);
        Combat.action(p, 1);
        test.assertTrue(Combat.stamina(p) == 75 && p.getDeltaMovement().x < -0.8, "wrong dodge or double charge");
        p.tickCount += 19;
        Combat.tick(new PlayerTickEvent.Post(p));
        test.assertTrue(Combat.stamina(p) == 75, "recovery started too early");
        p.tickCount++;
        Combat.tick(new PlayerTickEvent.Post(p));
        test.assertTrue(Math.abs(Combat.stamina(p) - 75.6f) < 0.001f, "wrong recovery rate");
        PlayerState.vitals(p).putFloat("hp_left_leg", 0);
        Combat.action(p, 1);
        test.assertTrue(Math.abs(Combat.stamina(p) - 75.6f) < 0.001f, "disabled leg dodged");
        test.succeed();
    }
}
