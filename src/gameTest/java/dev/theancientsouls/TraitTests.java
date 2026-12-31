package dev.theancientsouls;

import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.traits.MaterialTraits;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class TraitTests {
    private static Mob hit(GameTestHelper test, ItemStack weapon, int ticks) {
        var attacker = EntityType.VINDICATOR.create(test.getLevel());
        var target = EntityType.COW.create(test.getLevel());
        attacker.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        boolean success = attacker.doHurtTarget(target);
        test.assertTrue(success != Equipment.broken(weapon), "broken weapon or valid attack handled incorrectly");
        test.assertTrue(Math.max(0, target.getRemainingFireTicks()) == ticks, "wrong burn duration for " + weapon);
        target.clearFire();
        test.assertTrue(!attacker.doHurtTarget(target) && !target.isOnFire(), "rejected hit ignited the target");
        return target;
    }

    @GameTest(template = "empty")
    public static void bladeEffects(GameTestHelper test) {
        var sword = Equipment.create("sword", "ember_steel");
        test.assertTrue(!sword.isEnchanted(), "material wrote a rune");
        hit(test, sword, 60);
        var parts = Equipment.parts(sword);
        var blade = parts.getFirst();
        var fire = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.FIRE_ASPECT);
        blade.enchant(fire, 1);
        hit(test, Equipment.withParts(sword, parts), 80);
        parts.get(1).enchant(fire, 1);
        hit(test, Equipment.withParts(sword, parts), 160);
        parts.set(0, Equipment.parts(Equipment.create("sword", "iron")).getFirst());
        hit(test, Equipment.withParts(sword, parts), 80);
        parts.get(1).setDamageValue(parts.get(1).getMaxDamage());
        hit(test, Equipment.withParts(sword, parts), 0);
        parts.set(0, blade);
        blade.setDamageValue(blade.getMaxDamage());
        var disabled = Equipment.withParts(sword, parts);
        test.assertTrue(Equipment.broken(disabled) && !disabled.isEnchanted(), "broken core still active");
        hit(test, disabled, 0);
        blade.setDamageValue(0);
        hit(test, Equipment.withParts(sword, parts), 80);
        blade.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        hit(test, Equipment.withParts(sword, parts), 60);
        hit(test, Equipment.create("axe", "ember_steel"), 0);
        hit(test, Equipment.create("pickaxe", "ember_steel"), 0);
        var slowed = hit(test, Equipment.create("sword", "frost_iron"), 0);
        test.assertTrue(slowed.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "frost blade did not slow");
        var immune = EntityType.BLAZE.create(test.getLevel());
        MaterialTraits.onHit(sword, immune);
        test.assertTrue(immune.getRemainingFireTicks() <= 0, "immune target ignited");
        test.succeed();
    }

    private static ItemStack armor(String id, ItemStack lining) {
        return Equipment.assemble(Fittings.core(id), Items.STICK.getDefaultInstance(), lining);
    }

    @GameTest(template = "empty")
    public static void temperatureSources(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        var rune = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(MaterialTraits.REGULATION);
        test.assertTrue(rune.is(EnchantmentTags.IN_ENCHANTING_TABLE), "regulation unavailable at table");
        var chest = armor("ember_steel_chestplate", Bosses.EMBER.toStack());
        var legs = armor("frost_iron_leggings", Bosses.FROST.toStack());
        var head = armor("frost_iron_helmet", Bosses.WIND.toStack());
        var boots = Fittings.core("iron_boots");
        boots.enchant(rune, 3);
        var feet = Equipment.assemble(boots, Items.STICK.getDefaultInstance(), Items.STRING.getDefaultInstance());
        wearer.setItemSlot(EquipmentSlot.HEAD, head);
        wearer.setItemSlot(EquipmentSlot.CHEST, chest);
        wearer.setItemSlot(EquipmentSlot.LEGS, legs);
        wearer.setItemSlot(EquipmentSlot.FEET, feet);
        var all = MaterialTraits.outfit(wearer);
        test.assertTrue(all.regulation() == 8 && all.sprint() == 1 && all.heat() == 1 && all.cold() == 1,
            "9 material points and 6 enchanted should yield 8");
        test.assertTrue(all.adjustAir(0) == 8 && all.adjustAir(50) == 42 && all.adjustAir(20) == 21,
            "regulation should approach neutral from both directions");
        test.assertTrue(all.adjustBody(Survival.nextTemperature(37, all.adjustAir(-30))) < 37 &&
            all.adjustBody(Survival.nextTemperature(37, all.adjustAir(75))) > 37, "extreme climate neutralized");
        var parts = Equipment.parts(chest);
        parts.getFirst().setDamageValue(parts.getFirst().getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(chest, parts));
        var broken = MaterialTraits.outfit(wearer);
        test.assertTrue(broken.regulation() == 6 && broken.heat() == 0, "broken chest should leave 5 vs 6");
        wearer.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 5, "lost remaining innate regulation");
        parts.getFirst().setDamageValue(0);
        parts.get(2).setDamageValue(parts.get(2).getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(chest, parts));
        var repaired = MaterialTraits.outfit(wearer);
        test.assertTrue(repaired.regulation() == 8 && repaired.heat() == 0, "broken lining disabled repaired core");

        wearer.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        wearer.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
        wearer.setItemSlot(EquipmentSlot.FEET, feet);
        var hood = Fittings.core("iron_helmet");
        hood.enchant(rune, 3);
        wearer.setItemSlot(EquipmentSlot.HEAD,
            Equipment.assemble(hood, Items.STICK.getDefaultInstance(), Items.STRING.getDefaultInstance()));
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 8, "two rank III pieces should produce rank IV");
        feet.setDamageValue(feet.getMaxDamage() - 1);
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 6, "broken boots retained their enchantment");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void liningCapsAndRepeatedReads(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        for (var trophy : new ItemStack[]{ Bosses.WIND.toStack(), Bosses.FROST.toStack(), Bosses.EMBER.toStack() }) {
            wearer.setItemSlot(EquipmentSlot.HEAD, armor("iron_helmet", trophy));
            wearer.setItemSlot(EquipmentSlot.CHEST, armor("iron_chestplate", trophy));
            wearer.setItemSlot(EquipmentSlot.LEGS, armor("iron_leggings", trophy));
            wearer.setItemSlot(EquipmentSlot.FEET, armor("iron_boots", trophy));
            var outfit = MaterialTraits.outfit(wearer);
            test.assertTrue(outfit.cold() + outfit.heat() + outfit.sprint() == 3, "lining cap exceeded");
        }
        var before = wearer.getItemBySlot(EquipmentSlot.CHEST).copy();
        long start = System.nanoTime();
        int total = 0;
        for (int i = 0; i < 10000; i++) total += MaterialTraits.outfit(wearer).heat();
        long elapsed = System.nanoTime() - start;
        test.assertTrue(total == 30000 && ItemStack.matches(before, wearer.getItemBySlot(EquipmentSlot.CHEST)),
            "repeated reads changed the armor");
        com.mojang.logging.LogUtils.getLogger().info("10,000 four-piece material checks in {} ns", elapsed);
        test.succeed();
    }
}
