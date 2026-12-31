package dev.theancientsouls.combat;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.RuleCodec;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CombatReachTests {
    private static final class Fighter extends FakePlayer {
        Fighter(GameTestHelper test, ItemStack item) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-reach"));
            setGameMode(GameType.SURVIVAL);
            setPos(test.absolutePos(new BlockPos(2, 1, 0)).getBottomCenter());
            setYRot(0);
            setXRot(14);
            setOnGround(true);
            PlayerState.setSkill(this, "attack", 30);
            setItemInHand(InteractionHand.MAIN_HAND, item);
            item.forEachModifier(EquipmentSlot.MAINHAND,
                (key, mod) -> getAttribute(key).addOrUpdateTransientModifier(mod));
            ready();
        }

        void ready() { tickCount += 30; attackStrengthTicker = 60; }
    }

    private static Cow enemy(GameTestHelper test, int x, int z) {
        var target = test.spawn(EntityType.COW, x, 1, z);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(60);
        target.setHealth(60);
        return target;
    }

    @GameTest(template = "empty")
    public static void spearStopsAtFirstBodyAndWall(GameTestHelper test) {
        var spear = Equipment.create("spear", "iron");
        var p = new Fighter(test, spear);
        var near = enemy(test, 2, 2);
        var far = enemy(test, 2, 4);
        var side = enemy(test, 3, 2);
        test.assertTrue(p.entityInteractionRange() == 4.5, "missing spear reach");
        p.attack(far);
        p.attack(side);
        test.assertTrue(!spear.isDamaged() && far.getHealth() == 60 && side.getHealth() == 60,
            "spear selected an enemy behind the first body or beside the point");
        p.attack(near);
        test.assertTrue(near.getHealth() < 60 && side.getHealth() == 60 && far.getHealth() == 60
            && spear.getDamageValue() == 1 && Combat.stamina(p) == 100, "spear swept or charged stamina");
        near.discard();
        p.ready();
        test.setBlock(2, 2, 2, Blocks.STONE);
        p.attack(far);
        Combat.action(p, 0);
        test.assertTrue(far.getHealth() == 60 && Combat.stamina(p) == 100, "blocked spear passed wall");
        test.setBlock(2, 2, 2, Blocks.AIR);
        Combat.action(p, 0);
        test.assertTrue(far.getHealth() < 60 && Combat.stamina(p) == 80 && spear.getDamageValue() == 2,
            "long thrust failed or charged the wrong price");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void daggerTurnOwnsReachAndEnchantments(GameTestHelper test) {
        var spear = Equipment.create("spear", "iron");
        var p = new Fighter(test, spear);
        var dagger = Equipment.create("dagger", "iron");
        var parts = Equipment.parts(dagger);
        parts.getFirst().enchant(test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.FIRE_ASPECT), 1);
        dagger = Equipment.withParts(dagger, parts);
        p.setItemInHand(InteractionHand.OFF_HAND, dagger);
        PlayerState.vitals(p).putFloat("stamina", 0);
        var far = enemy(test, 2, 4);
        p.attack(far);
        test.assertTrue(far.getHealth() < 60 && !far.isOnFire() && !dagger.isDamaged(), "main borrowed offhand");
        float after = far.getHealth();
        p.ready();
        far.invulnerableTime = 0;
        p.attack(far);
        test.assertTrue(far.getHealth() == after && !dagger.isDamaged(), "dagger borrowed spear reach");
        var near = enemy(test, 2, 2);
        p.attack(near);
        test.assertTrue(near.getHealth() < 60 && near.isOnFire() && dagger.getDamageValue() == 1
            && spear.getDamageValue() == 1 && Combat.stamina(p) == 0, "offhand strike lost its own enchantment");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void steelShaftOwnsOffhandHeavyAndReach(GameTestHelper test) {
        var dagger = Equipment.create("dagger", "iron");
        var spear = Equipment.create("spear", "iron");
        var parts = Equipment.parts(spear);
        parts.set(1, EquipmentTemplate.SPEAR.options(1).stream().filter(stack ->
            BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals("steel_long_shaft")).findFirst().orElseThrow());
        spear = Equipment.withParts(spear, parts);
        var p = new Fighter(test, dagger);
        p.setItemInHand(InteractionHand.OFF_HAND, spear);
        PlayerState.setSkill(p, "attack", Equipment.level(spear) - 2);
        var near = enemy(test, 2, 2);
        var far = enemy(test, 2, 4);
        Combat.action(p, Combat.EXTENDED_ATTACK);
        test.assertTrue(far.getHealth() == 60 && near.getHealth() == 60, "a miss skipped the main hand");
        p.attack(near);
        near.discard();
        p.ready();
        Combat.action(p, 0);
        test.assertTrue(far.getHealth() == 60 && Combat.stamina(p) == 100 && !spear.isDamaged(),
            "undertrained offhand performed a heavy strike");
        PlayerState.setSkill(p,"attack",Equipment.level(spear));
        PlayerState.vitals(p).putFloat("stamina", 23);
        Combat.action(p, 0);
        test.assertTrue(Math.abs(far.getHealth() - (60 - 8.25f * 1.8f)) < .01
                && Combat.stamina(p) == 0 && dagger.getDamageValue() == 1 && spear.getDamageValue() == 1,
            "wrong shaft damage, stamina or wear for offhand heavy");
        PlayerState.setSkill(p,"attack",Equipment.level(spear)-2);
        p.ready();
        near = enemy(test, 2, 2);
        p.attack(near);
        near.discard();
        p.ready();
        far.invulnerableTime = 0;
        float before = far.getHealth();
        test.setBlock(2, 2, 2, Blocks.STONE);
        Combat.action(p, Combat.EXTENDED_ATTACK);
        test.assertTrue(far.getHealth() == before && spear.getDamageValue() == 1, "extended click crossed a wall");
        test.setBlock(2, 2, 2, Blocks.AIR);
        Combat.action(p, Combat.EXTENDED_ATTACK);
        test.assertTrue(Math.abs(before - far.getHealth() - 8.25f * .8f) < .01 && spear.getDamageValue() == 2
            && dagger.getDamageValue() == 2 && Combat.stamina(p) == 0, "ordinary offhand lost reach or spent stamina");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void trainingUnlocksElementalStrike(GameTestHelper test) {
        var sword = Equipment.create("sword", "white_gold");
        var p = new Fighter(test, sword);
        var target = enemy(test, 2, 2);
        PlayerState.setSkill(p, "attack", 1);
        p.attack(target);
        test.assertTrue(target.getHealth() < 60 && !target.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),
                "novice lost ordinary damage or triggered a frost blade");
        PlayerState.setSkill(p, "attack", Equipment.requirement(sword, "attack"));
        target.invulnerableTime = 0;
        p.ready();
        p.attack(target);
        test.assertTrue(target.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),
                "training did not restore the same blade's frost effect");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void staleSpearRangeCannotTransfer(GameTestHelper test) {
        var p = new Fighter(test, Equipment.create("spear", "iron"));
        var dagger = Equipment.create("dagger", "iron");
        p.setItemInHand(InteractionHand.MAIN_HAND, dagger);
        var far = enemy(test, 2, 4);
        p.attack(far);
        Combat.action(p, 0);
        test.assertTrue(far.getHealth() == 60 && !dagger.isDamaged() && Combat.stamina(p) == 100,
            "new dagger used stale spear attributes in the slot-change tick");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void twinDaggersAlternateWithoutSweeping(GameTestHelper test) {
        var primary = Equipment.create("dagger", "iron");
        var secondary = Equipment.create("dagger", "steel");
        var p = new Fighter(test, primary);
        p.setItemInHand(InteractionHand.OFF_HAND, secondary);
        var target = enemy(test, 2, 2);
        var side = enemy(test, 3, 2);
        test.assertTrue(p.getCurrentItemAttackStrengthDelay() < 10 && p.entityInteractionRange() == 2.5,
            "dagger did not trade reach for speed");
        PlayerState.vitals(p).putFloat("stamina", 0);
        for (int i = 1; i <= 4; i++) {
            target.invulnerableTime = 0;
            float health = target.getHealth();
            p.attack(target);
            test.assertTrue(target.getHealth() < health && side.getHealth() == 60 && Combat.stamina(p) == 0
                && primary.getDamageValue() == (i+1)/2 && secondary.getDamageValue() == i/2,
                "dagger turn " + i + " swept, charged stamina or wore the wrong hand");
            p.ready();
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void battleAxeSpeedAndScaledHeavy(GameTestHelper test) {
        var head = Equipment.parts(Equipment.create("axe", "netherite")).getFirst();
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(head, head.copy(),
            new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        var p = new Fighter(test, axe);
        int required = Equipment.requirement(axe, "attack");
        PlayerState.setSkill(p, "attack", required - 4);
        PlayerState.setSkill(p, "gathering", Equipment.requirement(axe, "gathering") - 2);
        PlayerState.setSkill(p, "agility", Equipment.requirement(axe, "agility"));
        var tick = new PlayerTickEvent.Post(p);
        double speed = p.getAttributeValue(Attributes.ATTACK_SPEED);
        Combat.tick(tick);
        test.assertTrue(Math.abs(p.getAttributeValue(Attributes.ATTACK_SPEED) - speed*.76) < .001,
            "battle axe used lowest rank instead of largest deficit");
        PlayerState.setSkill(p, "attack", required);
        Combat.tick(tick);
        test.assertTrue(Math.abs(p.getAttributeValue(Attributes.ATTACK_SPEED) - speed*.88) < .001,
            "in-place training failed to update handling");
        var current = Workshop.current();
        var materials = new HashMap<>(current.materials());
        materials.put("netherite", new WorkshopRules.Material(8, 5, 5));
        WorkshopFixture.run(new WorkshopRules(materials, current.weights(), current.runes()), () -> {
            Combat.tick(tick);
            test.assertTrue(Math.abs(p.getAttributeValue(Attributes.ATTACK_SPEED) - speed) < .001,
                "handling retained a stale material requirement after reload");
        });
        Combat.tick(tick);
        test.assertTrue(Math.abs(p.getAttributeValue(Attributes.ATTACK_SPEED) - speed*.88) < .001,
            "restoring workshop rules left a stale speed modifier");
        var target = enemy(test, 2, 2);
        Combat.action(p, 0);
        test.assertTrue(target.getHealth() == 60 && Combat.stamina(p) == 100, "gathering deficit allowed heavy");
        PlayerState.setSkill(p,"gathering",Equipment.requirement(axe,"gathering"));
        Combat.tick(tick);
        Combat.action(p,0);
        test.assertTrue(target.getHealth() < 60 && Combat.stamina(p) == 80, "trained battle axe blocked");
        var rules = RuleCodec.decode("custom_axe", """
            {"stamina":{"heavy_cost":33}}
            """, Rules.DEFAULTS);
        test.assertTrue(SkillEffects.heavyCost(rules, 0) == 33 && SkillEffects.heavyCost(rules, 2) == 40
            && SkillEffects.heavyCost(rules, 10) == 66 && SkillEffects.heavyCost(rules, 15) == 66,
            "custom base did not scale by ten percent per missing rank");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void agilitySpeedsOnlyDodgeRecovery(GameTestHelper test) {
        for (int rank : new int[]{1, 4, 13, 30}) {
            var p = new Fighter(test, Equipment.create("dagger", "iron"));
            PlayerState.setSkill(p, "agility", rank);
            Combat.action(p, 1);
            p.tickCount += rank == 1 ? 13 : rank == 4 ? 12 : 9;
            Combat.action(p, 1);
            test.assertTrue(Combat.stamina(p) == 75, "premature dodge at rank " + rank);
            p.tickCount++;
            Combat.action(p, 1);
            test.assertTrue(Combat.stamina(p) == 50, "wrong dodge cost or cooldown at rank " + rank);
        }
        test.succeed();
    }
}
