package dev.theancientsouls.traits;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ElementalAlloyTests {
    private static final String BATCH = "elemental_alloys";

    private static ItemStack core(String id) {
        return Equipment.assemble(Fittings.core(id), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    private static ItemStack head(String type, String material) {
        return Equipment.parts(Equipment.create(type, material)).getFirst();
    }

    private static Arrow arrow(GameTestHelper test, LivingEntity shooter, ItemStack weapon) {
        var shot = new Arrow(test.getLevel(), shooter, new ItemStack(Items.ARROW), weapon);
        shot.setPos(test.absolutePos(new BlockPos(2, 2, 2)).getCenter());
        test.assertTrue(test.getLevel().addFreshEntity(shot), "arrow did not launch");
        return shot;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void electricBlades(GameTestHelper test) {
        // A Vindicator's fixed two-point hit also receives the saved world's pressure multiplier.
        // Isolate that independent system before asserting that shock itself adds zero damage.
        try (var pressure=new dev.theancientsouls.expedition.DelveBattlePressure(test.getLevel())) {
            electricBladesAtBaseline(test);
        }
    }

    private static void electricBladesAtBaseline(GameTestHelper test) {
        var level = test.getLevel();
        var attacker = EntityType.VINDICATOR.create(level);
        var damage = level.damageSources().mobAttack(attacker);
        var cow = EntityType.COW.create(level);
        var sword = Equipment.create("sword", "violet_steel");
        attacker.setItemSlot(EquipmentSlot.MAINHAND, sword);
        float before = cow.getHealth();
        test.assertTrue(cow.hurt(damage, 2) && cow.getHealth() == before - 2 && !cow.isOnFire()
                && !sword.isEnchanted() && cow.hasEffect(MobEffects.WEAKNESS)
                && cow.getEffect(MobEffects.WEAKNESS).getDuration() == 40, "electric hit or recursive damage: hp="
                + cow.getHealth()+" before="+before+" weakness="+cow.getEffect(MobEffects.WEAKNESS)
                +" pressure="+dev.theancientsouls.expedition.WorldPressure.points(level));
        cow.removeEffect(MobEffects.WEAKNESS);
        test.assertTrue(!cow.hurt(damage, 2) && !cow.hasEffect(MobEffects.WEAKNESS), "rejected hit shocked target");
        var gold = Equipment.create("sword", "violet_gold");
        attacker.setItemSlot(EquipmentSlot.MAINHAND, gold);
        cow.invulnerableTime = 0;
        test.assertTrue(cow.hurt(damage, 2) && cow.hasEffect(MobEffects.WEAKNESS)
                && cow.getEffect(MobEffects.WEAKNESS).getDuration() == 80, "gold upgrade missing");
        cow.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 140, 1));
        MaterialTraits.onHit(gold, cow, attacker);
        var stronger = cow.getEffect(MobEffects.WEAKNESS);
        test.assertTrue(stronger.getAmplifier() == 1 && stronger.getDuration() == 140, "stronger weakness was replaced");
        cow.removeEffect(MobEffects.WEAKNESS);
        gold.setDamageValue(gold.getMaxDamage() - 1);
        MaterialTraits.onHit(gold, cow, attacker);
        var guarded = EquipmentTemplate.SWORD.assemble(List.of(head("sword", "hardwood"), new ItemStack(Items.STICK),
                Equipment.guard("violet_gold"), new ItemStack(Items.STRING)));
        test.assertTrue(!guarded.isEmpty(), "mixed guard fixture");
        MaterialTraits.onHit(guarded, cow, attacker);
        MaterialTraits.onHit(Equipment.create("axe", "violet_gold"), cow, attacker);
        test.assertTrue(!cow.hasEffect(MobEffects.WEAKNESS), "broken blade, guard or axe supplied shock");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void electricAllegianceAndArrowReload(GameTestHelper test) {
        var level = test.getLevel();
        var shooter = EntityType.PILLAGER.create(level);
        var ally = EntityType.COW.create(level);
        var board = level.getScoreboard();
        var team = board.addPlayerTeam("arc_" + shooter.getId());
        try {
            board.addPlayerToTeam(shooter.getScoreboardName(), team);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            var sword = Equipment.create("sword", "violet_gold");
            MaterialTraits.onHit(sword, ally, shooter);
            var pet = EntityType.WOLF.create(level);
            pet.setTame(true, false);
            pet.setOwnerUUID(shooter.getUUID());
            MaterialTraits.onHit(sword, pet, shooter);
            test.assertTrue(!ally.hasEffect(MobEffects.WEAKNESS) && !pet.hasEffect(MobEffects.WEAKNESS), "friendly melee shock");
            for (String kind : List.of("bow", "crossbow")) {
                var weapon = core((kind.equals("bow") ? "violet_steel_" : "violet_gold_") + kind);
                var original = arrow(test, shooter, weapon);
                var saved = original.saveWithoutId(new CompoundTag());
                original.discard();
                shooter.setItemSlot(EquipmentSlot.MAINHAND, core("red_gold_bow"));
                var shot = EntityType.ARROW.create(level);
                shot.load(saved);
                shot.setOwner(shooter);
                test.assertTrue(level.addFreshEntity(shot) && !shot.isOnFire(), "arrow lost launch material");
                var hit = level.damageSources().arrow(shot, shooter);
                ally.invulnerableTime = 0;
                test.assertTrue(ally.hurt(hit, 1) && !ally.hasEffect(MobEffects.WEAKNESS), "arrow shocked an ally");
                var victim = EntityType.COW.create(level);
                test.assertTrue(victim.hurt(hit, 1) && victim.hasEffect(MobEffects.WEAKNESS)
                        && victim.getEffect(MobEffects.WEAKNESS).getDuration() == (kind.equals("bow") ? 40 : 80)
                        && !victim.isOnFire(), "arrow hit had wrong effect");
                var wrong = EntityType.COW.create(level);
                shot.setOwner(ally);
                test.assertTrue(wrong.hurt(hit, 1) && !wrong.hasEffect(MobEffects.WEAKNESS), "unverified shooter shocked a target");
                shot.discard();
            }
        } finally {
            board.removePlayerTeam(team);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void fireAndFrostUpgrades(GameTestHelper test) {
        var level = test.getLevel();
        var attacker = EntityType.VINDICATOR.create(level);
        var aspect = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.FIRE_ASPECT);
        for (int rank = 0; rank <= 2; rank++) {
            var blade = head("sword", "red_gold");
            if (rank > 0) blade.enchant(aspect, rank);
            var sword = Equipment.assemble(blade, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
            attacker.setItemSlot(EquipmentSlot.MAINHAND, sword);
            var cow = EntityType.COW.create(level);
            test.assertTrue(attacker.doHurtTarget(cow) && cow.getRemainingFireTicks() == (rank == 2 ? 160 : 120),
                    "red gold and Fire Aspect did not take the longer duration " + rank);
        }
        var frozen = EntityType.COW.create(level);
        MaterialTraits.onHit(Equipment.create("sword", "white_gold"), frozen, attacker);
        test.assertTrue(frozen.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                && frozen.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getDuration() == 80, "white gold blade");
        var start = test.absolutePos(new BlockPos(8, 5, 8));
        for (int i = 0; i < 3; i++) {
            String material = i == 0 ? "white_gold" : "red_gold";
            var shot = arrow(test, attacker, core(material + "_crossbow"));
            var cow = EntityType.COW.create(level);
            shot.setPos(start.getCenter());
            shot.setDeltaMovement(0, 0, 3);
            cow.setPos(start.south(2).getBottomCenter());
            test.assertTrue(level.addFreshEntity(cow), "missing arrow target");
            test.assertTrue(Math.max(0, shot.getRemainingFireTicks()) == (i == 0 ? 0 : 160), "wrong launch fire");
            if (i == 2) shot.clearFire();
            shot.tick();
            test.assertTrue(cow.getHealth() < cow.getMaxHealth(), "missing arrow damage");
            if (i == 0) {
                test.assertTrue(!cow.isOnFire() && cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                        && cow.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getDuration() == 80, "white gold arrow");
            } else {
                test.assertTrue(Math.max(0, cow.getRemainingFireTicks()) == (i == 1 ? 160 : 0), "red gold impact or extinguishing");
            }
            cow.discard();
            shot.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void physicalOnlyAndBrokenCores(GameTestHelper test) {
        var level = test.getLevel();
        var shooter = EntityType.SKELETON.create(level);
        for (var material : List.of("hardwood", "ebony", "dark_steel", "dark_gold")) {
            var sword = Equipment.create("sword", material);
            var victim = EntityType.COW.create(level);
            MaterialTraits.onHit(sword, victim, shooter);
            test.assertTrue(!sword.isEmpty() && !sword.isEnchanted() && !victim.isOnFire()
                    && victim.getActiveEffects().isEmpty(), "physical blade gained element " + material);
        }
        for (var material : List.of("dark_steel", "dark_gold", "white_gold", "red_gold", "violet_gold", "violet_steel")) {
            var bow = core(material + "_bow");
            var lines = new ArrayList<Component>();
            MaterialTraits.tooltip(bow, lines);
            test.assertTrue(lines.size() == 1 && !bow.isEnchanted(), "missing innate shot " + material);
            if (material.startsWith("dark_")) {
                var shot = arrow(test, shooter, bow);
                RangedTraits.launched(new EntityJoinLevelEvent(shot, level, false));
                test.assertTrue(Math.abs(shot.getBaseDamage() - (material.equals("dark_steel") ? 2.6 : 2.9)) < 1e-6
                        && !shot.isOnFire(), "physical bonus repeated or missing " + material);
                shot.discard();
            }
            bow.setDamageValue(bow.getMaxDamage() - 1);
            lines.clear();
            MaterialTraits.tooltip(bow, lines);
            var broken = arrow(test, shooter, bow);
            var cow = EntityType.COW.create(level);
            test.assertTrue(lines.isEmpty() && broken.getBaseDamage() == 2 && !broken.isOnFire()
                    && cow.hurt(level.damageSources().arrow(broken, shooter), 1) && cow.getActiveEffects().isEmpty(),
                    "broken bow retained a trait " + material);
            broken.discard();
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void rainToolsAndRearBlade(GameTestHelper test) {
        var user = test.makeMockPlayer(GameType.SURVIVAL);
        var pos = new BlockPos(8, 5, 8);
        user.setPos(test.absolutePos(pos).getBottomCenter());
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(head("axe", "violet_steel"), head("axe", "violet_gold"),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        var pick = Equipment.create("pickaxe", "violet_gold");
        var log = Blocks.OAK_LOG.defaultBlockState();
        var stone = Blocks.STONE.defaultBlockState();
        test.setBlock(pos.above(3), Blocks.STONE);
        test.assertTrue(MaterialTraits.harvestMultiplier(axe, user, log) == 1, "dry camp supplied conductivity");
        test.setBlock(pos, Blocks.WATER);
        user.baseTick();
        test.assertTrue(user.isInWater() && MaterialTraits.harvestMultiplier(axe, user, log) == 1.4f
                && MaterialTraits.harvestMultiplier(pick, user, stone) == 1
                && MaterialTraits.harvestMultiplier(axe, user, stone) == 1
                && MaterialTraits.harvestMultiplier(pick, user, log) == 1, "wrong wet blocks or double-axe cap");
        var parts = Equipment.parts(axe);
        var rear = parts.get(3);
        rear.setDamageValue(rear.getMaxDamage());
        test.assertTrue(MaterialTraits.harvestMultiplier(Equipment.withParts(axe, parts), user, log) == 1.2f,
                "broken rear head still accelerated gathering");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void upgradedPlates(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        var rune = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(MaterialTraits.REGULATION);
        for (var metal : List.of("violet_steel", "white_gold", "red_gold", "violet_gold", "dark_steel", "dark_gold")) {
            var chest = core(metal + "_chestplate");
            wearer.setItemSlot(EquipmentSlot.CHEST, chest);
            int expected = metal.startsWith("dark_") ? 0 : metal.equals("violet_steel") ? 4 : 5;
            test.assertTrue(!chest.isEmpty() && MaterialTraits.outfit(wearer).regulation() == expected, "plate " + metal);
        }
        var plate = Fittings.core("white_gold_chestplate");
        plate.enchant(rune, 3);
        var chest = Equipment.assemble(plate, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        wearer.setItemSlot(EquipmentSlot.CHEST, chest);
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 6, "plate and regulation stacked");
        wearer.setItemSlot(EquipmentSlot.LEGS, core("red_gold_leggings"));
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 8, "gold regulation cap exceeded");
        chest.setDamageValue(chest.getMaxDamage() - 1);
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 4, "disabled plate retained regulation");
        test.succeed();
    }
}
