package dev.theancientsouls;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.CrossbowAttackMob;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class LoadoutTests {
    @GameTest(template = "empty")
    public static void spawnStrengthAndPersistence(GameTestHelper test) {
        var common = Set.of("stone","copper","iron");
        var veteran = Set.of("bronze","iron","steel");
        checkPool(test, EntityType.ZOMBIE, "", common);
        checkPool(test, EntityType.ZOMBIE, "elite", veteran);
        checkPool(test, EntityType.PIGLIN_BRUTE, "", veteran);
        checkPool(test, EntityType.ZOMBIE, "boss", Set.of("steel","frost_iron","ember_steel"));
        test.succeed();
    }

    private static void checkPool(GameTestHelper test, EntityType<? extends Mob> type, String mark, Set<String> materials) {
        var level = test.getLevel();
        var mob = type.create(level);
        mob.getRandom().setSeed(77113);
        if (!mark.isEmpty()) mob.getPersistentData().putBoolean(TheAncientSouls.MOD_ID + ":" + mark, true);
        var seen = new HashSet<Item>();
        var sharp = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        for (int i = 0; i < 30; i++) {
            ItemStack blade = new ItemStack(Items.IRON_SWORD);
            blade.enchant(sharp, 2);
            mob.setItemSlot(EquipmentSlot.MAINHAND, blade);
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            GearPolicy.outfit(new EntityJoinLevelEvent(mob, level, false));
            var gear = mob.getMainHandItem();
            test.assertTrue(GearPolicy.generated(gear) && gear.getEnchantments().getLevel(sharp) == 2
                    && GearPolicy.generated(mob.getItemBySlot(EquipmentSlot.HEAD)), "unmarked or unenchanted mob gear");
            seen.add(Equipment.parts(gear).getFirst().getItem());
        }
        test.assertTrue(seen.size() == materials.size() && materials.stream().allMatch(material ->
            seen.contains(Equipment.parts(Equipment.create("sword", material)).getFirst().getItem())), "unexpected pool " + seen);
        var weapon = mob.getMainHandItem();
        weapon.hurtAndBreak(17, mob, EquipmentSlot.MAINHAND);
        var before = weapon.copy();
        var restart = type.create(level);
        restart.load(mob.saveWithoutId(new CompoundTag()));
        GearPolicy.outfit(new EntityJoinLevelEvent(restart, level, true));
        test.assertTrue(ItemStack.matches(before, restart.getMainHandItem()) && GearPolicy.generated(restart.getMainHandItem()),
                "weapon rerolled or lost state on restart");
    }

    @GameTest(template = "empty")
    public static void returnPickedWeaponOnce(GameTestHelper test) {
        var level = test.getLevel();
        var mob = EntityType.ZOMBIE.create(level);
        mob.setPos(test.absolutePos(new BlockPos(1,1,1)).getCenter());
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        level.addFreshEntity(mob);
        mob.setDropChance(EquipmentSlot.MAINHAND, 2f);
        var parts = Equipment.parts(Equipment.create("sword","ember_steel"));
        parts.getFirst().enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS), 3);
        var weapon = Equipment.assemble(parts.getFirst(), parts.get(1), parts.get(2));
        weapon.set(DataComponents.CUSTOM_NAME, Component.literal("River Blade"));
        weapon.hurtAndBreak(42, mob, EquipmentSlot.MAINHAND);
        var area = mob.getBoundingBox().inflate(1.5);
        test.assertTrue(!mob.equipItemIfPossible(weapon.copy()).isEmpty()
                && ItemStack.matches(mob.getMainHandItem(), weapon), "stronger player blade rejected or changed");
        var old = level.getEntitiesOfClass(ItemEntity.class, area);
        test.assertTrue(old.size() == 1 && !Equipment.isEquipment(old.getFirst().getItem()), "original blade escaped intact");
        var saved = mob.saveWithoutId(new CompoundTag());
        mob.discard();
        var reloaded = EntityType.ZOMBIE.create(level);
        reloaded.load(saved);
        level.addFreshEntity(reloaded);
        reloaded.kill();
        var returns = level.getEntitiesOfClass(ItemEntity.class, area, item -> Equipment.isEquipment(item.getItem()));
        test.assertTrue(returns.size() == 1 && ItemStack.matches(weapon, returns.getFirst().getItem()),
                "picked weapon lost, duplicated or decomposed");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void crossbowAfterSwap(GameTestHelper test) {
        var level = test.getLevel();
        for (Mob user : List.<Mob>of(EntityType.PIGLIN.create(level), EntityType.PILLAGER.create(level))) {
            user.setPos(test.absolutePos(new BlockPos(2,1,2)).getCenter());
            user.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
            level.addFreshEntity(user);
            var crossbow = user.getMainHandItem();
            test.assertTrue(GearPolicy.generated(crossbow) && Fittings.fitted(crossbow)
                    && user.canFireProjectileWeapon((ProjectileWeaponItem)crossbow.getItem()), "no modular crossbow");
            var target = EntityType.COW.create(level);
            target.setPos(user.position().add(0,0,2));
            user.setTarget(target);
            for (int i = 0; i < 2; i++) {
                crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
                ((CrossbowAttackMob)user).performRangedAttack(target, 1);
                var arrows = level.getEntitiesOfClass(AbstractArrow.class, user.getBoundingBox().inflate(3), a -> a.getOwner() == user);
                test.assertTrue(arrows.size() == i + 1 && !CrossbowItem.isCharged(crossbow), "failed to shoot and unload");
                user.setItemSlot(EquipmentSlot.MAINHAND, Equipment.create("sword", "steel"));
                ((CrossbowAttackMob)user).performRangedAttack(target, 1);
                user.setItemSlot(EquipmentSlot.MAINHAND, crossbow);
            }
            user.discard();
        }
        test.succeed();
    }
}
