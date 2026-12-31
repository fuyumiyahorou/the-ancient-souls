package dev.theancientsouls;

import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.behavior.CrossbowAttack;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.CrossbowAttackMob;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class KitLoadoutTests {
    private static final List<String> MATERIALS = List.of("steel", "frost_iron", "ember_steel", "violet_steel", "dark_steel",
            "white_gold", "red_gold", "violet_gold", "dark_gold");

    @GameTest(template = "empty", batch = "kit_loadout")
    public static void rankedArmorAndRangedCores(GameTestHelper test) {
        var common = Set.of("leather", "copper", "chainmail", "iron");
        var veteran = Set.of("bronze", "iron", "steel", "diamond");
        var boss = Set.of("frost_iron", "ember_steel");
        pool(test, EntityType.SKELETON, "", common, Set.of("bow"));
        pool(test, EntityType.PIGLIN, "", common, Set.of("crossbow"));
        pool(test, EntityType.PILLAGER, "", common, Set.of("steel_crossbow"));
        pool(test, EntityType.ILLUSIONER, "", veteran, Set.of("steel_bow"));
        pool(test, EntityType.STRAY, Elites.ELITE, veteran, Set.of("steel_bow"));
        pool(test, EntityType.STRAY, Elites.Kind.SENTINEL.name(), veteran, Set.of("frost_iron_bow"));
        pool(test, EntityType.PIGLIN, Elites.Kind.CHAMPION.name(), veteran, Set.of("frost_iron_crossbow", "ember_steel_crossbow"));
        pool(test, EntityType.SKELETON, TheAncientSouls.MOD_ID + ":boss", boss, Set.of("frost_iron_bow", "ember_steel_bow"));
        pool(test, EntityType.PIGLIN, TheAncientSouls.MOD_ID + ":boss", boss, Set.of("frost_iron_crossbow", "ember_steel_crossbow"));
        test.succeed();
    }

    private static void pool(GameTestHelper test, EntityType<? extends Mob> type, String flag,
                             Set<String> plates, Set<String> ranged) {
        var mob = type.create(test.getLevel());
        mob.getRandom().setSeed(77113);
        if (flag.equals(Elites.Kind.SENTINEL.name()) || flag.equals(Elites.Kind.CHAMPION.name())) {
            mob.getPersistentData().putBoolean(Elites.ELITE, true);
            mob.getPersistentData().putString(TheAncientSouls.MOD_ID + ":elite_kind", flag);
        } else if (!flag.isEmpty()) mob.getPersistentData().putBoolean(flag, true);
        boolean bow = mob instanceof AbstractSkeleton || type == EntityType.ILLUSIONER;
        var armorSeen = new HashSet<String>();
        var weaponsSeen = new HashSet<String>();
        var armor = List.of(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS);
        for (int i = 0; i < 32; i++) {
            var template = new ItemStack(bow ? Items.BOW : Items.CROSSBOW);
            if (!bow) template.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
            mob.setItemSlot(EquipmentSlot.MAINHAND, template);
            var original = (ArmorItem)armor.get(i % armor.size());
            var slot = original.getEquipmentSlot();
            mob.setItemSlot(slot, new ItemStack(original));
            GearPolicy.outfit(new EntityJoinLevelEvent(mob, test.getLevel(), false));
            var weapon = mob.getMainHandItem();
            var plate = mob.getItemBySlot(slot);
            test.assertTrue(GearPolicy.generated(weapon) && GearPolicy.generated(plate)
                    && plate.getItem() instanceof ArmorItem fitted && fitted.getEquipmentSlot() == slot
                    && mob.getOffhandItem().isEmpty(), "invalid generated slots for " + type);
            test.assertTrue(bow || CrossbowItem.isCharged(weapon), "lost preloaded bolt");
            var name = BuiltInRegistries.ITEM.getKey(Equipment.parts(plate).getFirst().getItem()).getPath();
            armorSeen.add(name.substring("core_".length(), name.lastIndexOf('_')));
            weaponsSeen.add(BuiltInRegistries.ITEM.getKey(Equipment.parts(weapon).getFirst().getItem()).getPath()
                    .substring("core_".length()));
        }
        test.assertTrue(plates.equals(armorSeen) && ranged.equals(weaponsSeen),
                "unexpected kit for " + type + " " + flag + " " + armorSeen + " " + weaponsSeen);
    }

    private static ItemStack fitted(String core) {
        return Equipment.assemble(Fittings.core(core), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    @GameTest(template = "site", batch = "kit_finalize")
    public static void eliteRollPrecedesEquipment(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(12, 5, 12));
        var original = level.getBiome(pos).unwrapKey().orElseThrow();
        try {
            test.setBiome(Biomes.SNOWY_PLAINS);
            // First RNG draws: seed 4096 -> nextInt(8) = 0, seed 97 -> nextInt(1000) = 38.
            finalizeKit(test, EntityType.STRAY, pos, MobSpawnType.NATURAL, 4096, Elites.Kind.SENTINEL,
                    Set.of("frost_iron_bow"));
            finalizeKit(test, EntityType.PILLAGER, pos, MobSpawnType.NATURAL, 97, Elites.Kind.CHAMPION,
                    Set.of("frost_iron_crossbow", "ember_steel_crossbow"));
            finalizeKit(test, EntityType.PILLAGER, pos, MobSpawnType.PATROL, 97, Elites.Kind.NORMAL,
                    Set.of("steel_crossbow"));
            test.setBiome(Biomes.PLAINS);
            finalizeKit(test, EntityType.STRAY, pos, MobSpawnType.NATURAL, 4096, Elites.Kind.NORMAL, Set.of("bow"));
        } finally {
            test.setBiome(original);
        }
        test.succeed();
    }

    private static void finalizeKit(GameTestHelper test, EntityType<? extends Mob> type, BlockPos pos,
                                    MobSpawnType reason, long seed, Elites.Kind expected, Set<String> cores) {
        var level = test.getLevel();
        var mob = type.create(level);
        mob.setPos(pos.getBottomCenter());
        mob.getRandom().setSeed(seed);
        EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(pos), reason, null);
        boolean elite = expected != Elites.Kind.NORMAL;
        test.assertTrue(mob.getPersistentData().getBoolean(Elites.ELITE) == elite
                && (!elite || expected.name().equals(mob.getPersistentData().getString(TheAncientSouls.MOD_ID + ":elite_kind")))
                && GearPolicy.disabled(mob.getMainHandItem()), "wrong pre-join template or elite " + expected);
        test.assertTrue(level.addFreshEntity(mob), "spawn denied");
        var weapon = mob.getMainHandItem();
        var saved = mob.saveWithoutId(new CompoundTag());
        test.assertTrue(GearPolicy.generated(weapon)
                && cores.stream().anyMatch(id -> Equipment.parts(weapon).getFirst().is(Fittings.core(id).getItem()))
                && saved.getList("HandDropChances", Tag.TAG_FLOAT).getFloat(0) == (elite ? .25F : .1F),
                "wrong post-join core or drop chance " + expected + " " + weapon);
        mob.discard();
    }

    @GameTest(template = "site", batch = "kit_fire")
    public static void skeletonBowSwap(GameTestHelper test) {
        var level = test.getLevel();
        var skeleton = EntityType.SKELETON.create(level);
        skeleton.setPos(test.absolutePos(new BlockPos(7, 5, 7)).getCenter());
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        level.addFreshEntity(skeleton);
        var target = EntityType.COW.create(level);
        target.setPos(skeleton.position().add(0, 0, 5));
        skeleton.setTarget(target);
        for (String material : MATERIALS) {
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, fitted("bow"));
            var next = fitted(material + "_bow");
            test.assertTrue(!skeleton.equipItemIfPossible(next.copy()).isEmpty()
                    && ItemStack.matches(next, skeleton.getMainHandItem()), "bow upgrade rejected " + material);
            if (material.equals("frost_iron"))
                test.assertTrue(skeleton.equipItemIfPossible(fitted("ember_steel_bow")).isEmpty()
                        && ItemStack.matches(next, skeleton.getMainHandItem()), "unworn peer bow replaced");
            test.assertTrue(skeleton.equipItemIfPossible(fitted("bow")).isEmpty(), "accepted bow downgrade");
            test.assertTrue(skeleton.goalSelector.getAvailableGoals().stream()
                    .anyMatch(g -> g.getGoal() instanceof RangedBowAttackGoal<?> && g.getGoal().canUse()),
                    "missing live bow goal " + material);
            skeleton.performRangedAttack(target, 1);
            checkShot(test, skeleton, target, next);
        }
        var broken = skeleton.getMainHandItem().copy();
        broken.setDamageValue(broken.getMaxDamage() - 1);
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, broken);
        skeleton.performRangedAttack(target, 1);
        test.assertTrue(!skeleton.canFireProjectileWeapon((ProjectileWeaponItem)broken.getItem())
                && arrows(skeleton).isEmpty() && skeleton.goalSelector.getAvailableGoals().stream()
                .noneMatch(g -> g.getGoal() instanceof RangedBowAttackGoal<?>), "broken bow remained active");
        skeleton.discard();
        test.succeed();
    }

    @GameTest(template = "site", batch = "kit_fire")
    public static void offhandRangedSwap(GameTestHelper test) {
        var level = test.getLevel();
        for (Mob user : List.<Mob>of(EntityType.STRAY.create(level), EntityType.PILLAGER.create(level))) {
            boolean bow = user instanceof AbstractSkeleton;
            user.setPos(test.absolutePos(new BlockPos(7, 5, 7)).getCenter());
            var sword = Equipment.create("sword", "bronze");
            user.setItemSlot(EquipmentSlot.MAINHAND, sword);
            var weapon = fitted(bow ? "frost_iron_bow" : "frost_iron_crossbow");
            user.setItemSlot(EquipmentSlot.OFFHAND, weapon);
            level.addFreshEntity(user);
            var target = EntityType.COW.create(level);
            target.setPos(user.position().add(0, 0, 5));
            user.setTarget(target);
            if (user instanceof AbstractSkeleton skeleton) skeleton.performRangedAttack(target, 1);
            else {
                weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
                ((CrossbowAttackMob)user).performRangedAttack(target, 1);
            }
            checkShot(test, user, target, weapon);
            test.assertTrue(user.getMainHandItem() == sword && !CrossbowItem.isCharged(weapon),
                    "offhand shot consumed the wrong weapon");
            user.discard();
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "kit_fire")
    public static void crossbowGoalAndCharge(GameTestHelper test) {
        var level = test.getLevel();
        for (Mob shooter : List.<Mob>of(EntityType.PIGLIN.create(level), EntityType.PILLAGER.create(level))) {
            shooter.setPos(test.absolutePos(new BlockPos(7, 5, 7)).getCenter());
            shooter.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
            level.addFreshEntity(shooter);
            var target = EntityType.COW.create(level);
            target.setPos(shooter.position().add(0, 0, 5));
            if (shooter instanceof Piglin piglin) {
                piglin.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, target);
                piglin.getBrain().setMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES,
                        new NearestVisibleLivingEntities(piglin, List.of(target)));
            } else shooter.setTarget(target);
            for (String material : MATERIALS) {
                var weapon = fitted(material + "_crossbow");
                shooter.setItemSlot(EquipmentSlot.MAINHAND, weapon);
                test.assertTrue(shooter.getTarget() == target && shooter.canFireProjectileWeapon((ProjectileWeaponItem)weapon.getItem()),
                        "target or projectile type lost");
                if (shooter instanceof Piglin piglin) {
                    var attack = new CrossbowAttack<Piglin, LivingEntity>();
                    test.assertTrue(attack.tryStart(level, piglin, level.getGameTime()), "piglin brain refused " + material);
                } else {
                    test.assertTrue(shooter.goalSelector.getAvailableGoals().stream()
                            .anyMatch(g -> g.getGoal() instanceof RangedCrossbowAttackGoal<?> && g.getGoal().canUse()),
                            "pillager lost its goal " + material);
                }
                // Let the real crossbow draw its ammunition from Monster.getProjectile.
                var crossbow = (CrossbowItem)weapon.getItem();
                crossbow.releaseUsing(weapon, level, shooter, weapon.getUseDuration(shooter) - CrossbowItem.getChargeDuration(weapon, shooter));
                test.assertTrue(CrossbowItem.isCharged(weapon), "failed to load " + material);
                ((CrossbowAttackMob)shooter).performRangedAttack(target, 1);
                checkShot(test, shooter, target, weapon);
                test.assertTrue(!CrossbowItem.isCharged(weapon), "spent bolt remained");
                weapon.setDamageValue(weapon.getMaxDamage() - 1);
                weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
                ((CrossbowAttackMob)shooter).performRangedAttack(target, 1);
                test.assertTrue(!shooter.canFireProjectileWeapon(crossbow) && arrows(shooter).isEmpty()
                        && CrossbowItem.isCharged(weapon), "broken crossbow fired");
            }
            shooter.discard();
        }
        test.succeed();
    }

    private static List<AbstractArrow> arrows(Mob shooter) {
        return shooter.level().getEntitiesOfClass(AbstractArrow.class, shooter.getBoundingBox().inflate(3),
                arrow -> arrow.isAlive() && arrow.getOwner() == shooter);
    }

    private static void checkShot(GameTestHelper test, Mob shooter, LivingEntity target, ItemStack weapon) {
        var fired = arrows(shooter);
        test.assertTrue(fired.size() == 1, "wrong arrow count for " + weapon);
        var arrow = fired.getFirst();
        test.assertTrue(arrow.getWeaponItem() != null && arrow.getWeaponItem().is(weapon.getItem())
                && arrow.getDeltaMovement().dot(target.position().subtract(shooter.position())) > 0,
                "wrong weapon or aim for " + weapon);
        arrow.discard();
    }

    @GameTest(template = "site", batch = "kit_pickup")
    public static void piglinPrefersAndReturnsPlayerCrossbow(GameTestHelper test) {
        var level = test.getLevel();
        var mob = EntityType.PIGLIN.create(level);
        mob.setPos(test.absolutePos(new BlockPos(7, 5, 7)).getCenter());
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_SWORD));
        level.addFreshEntity(mob);
        mob.setCanPickUpLoot(true);
        var broken = fitted("steel_crossbow");
        broken.setDamageValue(broken.getMaxDamage() - 1);
        test.assertTrue(!mob.wantsToPickUp(new ItemStack(Items.CROSSBOW)) && !mob.wantsToPickUp(broken),
                "piglin targeted a disabled or broken weapon");
        mob.setDropChance(EquipmentSlot.MAINHAND, 2f);
        var area = mob.getBoundingBox().inflate(2);
        var first = fitted("steel_crossbow");
        test.assertTrue(!mob.equipItemIfPossible(first.copy()).isEmpty(), "piglin did not prefer a fitted crossbow");
        test.assertTrue(mob.equipItemIfPossible(new ItemStack(Items.GOLD_INGOT)).isEmpty()
                && mob.equipItemIfPossible(new ItemStack(Items.CROSSBOW)).isEmpty(), "adult lost its crossbow preference");
        var weapon = fitted("ember_steel_crossbow");
        weapon.set(DataComponents.CUSTOM_NAME, Component.literal("Ash"));
        weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        test.assertTrue(!mob.equipItemIfPossible(weapon.copy()).isEmpty()
                && mob.equipItemIfPossible(first.copy()).isEmpty(), "crossbow upgrade or downgrade");
        var old = level.getEntitiesOfClass(ItemEntity.class, area);
        test.assertTrue(old.stream().noneMatch(item -> GearPolicy.generated(item.getItem()))
                && old.stream().filter(item -> ItemStack.matches(first, item.getItem())).count() == 1,
                "generated drop or discarded player's first bow");
        mob.kill();
        var dropped = level.getEntitiesOfClass(ItemEntity.class, area);
        test.assertTrue(dropped.stream().filter(item -> ItemStack.matches(weapon, item.getItem())).count() == 1,
                "lost, changed or duplicated charged player weapon");
        test.succeed();
    }
}
