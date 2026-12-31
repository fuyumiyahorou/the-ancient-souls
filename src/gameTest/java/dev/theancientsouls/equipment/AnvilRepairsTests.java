package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.minecraft.world.item.armortrim.TrimMaterials;
import net.minecraft.world.item.armortrim.TrimPatterns;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AnvilRepairsTests {
    private static final String BATCH = "part_repairs";

    private static void checkSlots(GameTestHelper test, ItemStack input, AnvilRepairs.Quote quote, int damage) {
        var original = Equipment.parts(input);
        var output = Equipment.parts(quote.result());
        test.assertTrue(output.size() == original.size() && !output.isEmpty(), "part count changed");
        for (int i = 0; i < original.size(); i++) {
            var expected = original.get(i);
            if (i == quote.index()) {
                test.assertTrue(ItemStack.matches(expected, quote.part()), "wrong preview at " + i);
                expected.setDamageValue(damage);
                expected.remove(DataComponents.REPAIR_COST);
            }
            test.assertTrue(ItemStack.matches(expected, output.get(i)), "changed part " + i + " fixing " + quote.index());
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void twoIronEdges(GameTestHelper test) {
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(Equipment.head("axe", "iron"),
                Equipment.head("axe", "iron"), new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        var parts = Equipment.parts(axe);
        int[] damage = {95, 37, 19, 360};
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            part.setDamageValue(damage[i]);
            part.set(DataComponents.CUSTOM_NAME, Component.literal("part-" + i));
            part.set(DataComponents.REPAIR_COST, i + 2);
            var growth = new CompoundTag();
            growth.putInt("practice", 9 + i);
            growth.putInt("reinforcement", i);
            CustomData.update(DataComponents.CUSTOM_DATA, part, tag -> tag.put(Equipment.MOD + ":honing", growth));
        }
        var rune = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS);
        parts.get(3).enchant(rune, 2);
        axe = Equipment.withParts(axe, parts);
        var name = Component.literal("Two edges");
        axe.set(DataComponents.CUSTOM_NAME, name);
        axe.set(DataComponents.REPAIR_COST, 63);
        var original = axe.copy();
        var iron = new ItemStack(Items.IRON_INGOT, 6);
        var quotes = AnvilRepairs.options(axe, iron);
        test.assertTrue(quotes.size() == 2 && !axe.isEnchanted(), "both worn iron blades should be selectable");
        var front = quotes.getFirst();
        var rear = quotes.getLast();
        test.assertTrue(front.index() == 0 && front.before() == 265 && front.after() == 360 && front.units() == 1
                && !front.result().isEnchanted() && !front.result().isDamaged(), "front edge misquoted");
        // The rear head carries reinforcement III, restored on assembly (360 + 18%).
        test.assertTrue(rear.max() == 425 && rear.index() == 3 && rear.before() == 0 && rear.after() == 425 && rear.units() == 2
                && EnchantmentHelper.getEnchantmentsForCrafting(rear.result()).getLevel(rune) == 2
                && rear.result().getDamageValue() == 95,
                "rear repair index=" + rear.index() + " before=" + rear.before() + " after=" + rear.after()
                        + " units=" + rear.units() + " level=" + EnchantmentHelper.getEnchantmentsForCrafting(rear.result()).getLevel(rune)
                        + " damage=" + rear.result().getDamageValue());
        checkSlots(test, axe, front, 0);
        checkSlots(test, axe, rear, 0);
        for (var quote : quotes) {
            test.assertTrue(name.equals(quote.result().get(DataComponents.CUSTOM_NAME))
                    && !quote.result().has(DataComponents.REPAIR_COST)
                    && ItemStack.matches(quote.material(), iron.copyWithCount(1)), "name, penalty or cost icon");
        }
        var half = AnvilRepairs.options(axe, iron.copyWithCount(1)).getLast();
        test.assertTrue(half.units() == 1 && half.after() == 213, "partial rear repair");
        checkSlots(test, axe, half, 212);
        test.assertTrue(ItemStack.matches(axe, original) && iron.getCount() == 6, "quote consumed inputs");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void previewAndPriority(GameTestHelper test) {
        var sword = EquipmentTemplate.SWORD.assemble(List.of(Equipment.head("sword", "wooden"),
                new ItemStack(Items.STICK), Equipment.guard("wooden"), new ItemStack(Items.STRING)));
        var parts = Equipment.parts(sword);
        for (var part : parts) part.setDamageValue(part.getMaxDamage());
        sword = Equipment.withParts(sword, parts);
        var preview = AnvilRepairs.options(sword, ItemStack.EMPTY);
        test.assertTrue(preview.size() == 4 && preview.getFirst().index() == 0 && Equipment.broken(sword),
                "missing priority for a broken blade");
        for (var option : preview) {
            test.assertTrue(option.result().isEmpty() && option.units() == 0 && option.before() == 0
                    && option.after() == 0 && option.material().is(option.index() == 2 ? Items.STRING : Items.STICK),
                    "preview should only suggest supplies");
        }
        var stick = new ItemStack(Items.STICK);
        var first = AnvilRepairs.options(sword, stick).getFirst();
        test.assertTrue(first.index() == 0 && first.before() == 0 && first.after() == 30 && first.max() == 59,
                "odd durability or reserved point counted incorrectly");
        checkSlots(test, sword, first, 29);
        var remaining = AnvilRepairs.options(first.result(), stick);
        test.assertTrue(remaining.size() == 3 && remaining.get(0).index() == 1 && remaining.get(1).index() == 0
                && remaining.get(2).index() == 3, "broken grip should precede a working blade and guard");
        checkSlots(test, first.result(), remaining.getFirst(), 120);
        checkSlots(test, first.result(), remaining.getLast(), 29);
        var binding = AnvilRepairs.options(sword, new ItemStack(Items.STRING, 2)).getFirst();
        test.assertTrue(binding.index() == 2 && binding.units() == 2 && Equipment.broken(binding.result()),
                "binding repair revived the broken head");
        checkSlots(test, sword, binding, 0);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void guardIngredients(GameTestHelper test) {
        for (var material : Equipment.materials()) {
            var guard = Equipment.guard(material.name());
            guard.setDamageValue(guard.getMaxDamage());
            var ingredient = AnvilRepairs.options(guard, ItemStack.EMPTY).getFirst().material();
            var supplied = new ItemStack(Honing.supply(Equipment.head("sword", material.name())), 2);
            test.assertTrue(ItemStack.matches(ingredient, supplied.copyWithCount(1)), "guard material " + material.name());
            var fixed = AnvilRepairs.options(guard, supplied).getFirst();
            test.assertTrue(fixed.index() == 0 && fixed.units() == 2 && !fixed.result().isDamaged()
                    && Equipment.isGuard(fixed.result()) && Equipment.inactive(guard), "detached guard " + material.name());
            if (!material.name().equals("iron")) {
                test.assertTrue(AnvilRepairs.options(guard, new ItemStack(Items.IRON_INGOT)).isEmpty(),
                        "non-iron guard accepted generic head supply");
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void trimAndLoadedAmmo(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        var trim = new ArmorTrim(access.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                access.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY), true);
        var armor = Equipment.assemble(Fittings.core("steel_chestplate"), new ItemStack(Items.BONE),
                Materials.REDCRAG_SCALE.toStack());
        var parts = Equipment.parts(armor);
        parts.get(2).setDamageValue(91);
        armor = Equipment.withParts(armor, parts);
        armor.set(DataComponents.TRIM, trim);
        armor.setDamageValue(armor.getMaxDamage() - 1);
        var leather = AnvilRepairs.options(armor, new ItemStack(Items.LEATHER)).getFirst();
        test.assertTrue(leather.index() == 2 && Equipment.broken(leather.result())
                && trim.equals(leather.result().get(DataComponents.TRIM)), "lining changed plate");
        checkSlots(test, armor, leather, 0);
        var plate = AnvilRepairs.options(armor, new ItemStack(Items.COBBLESTONE, 4)).getFirst();
        test.assertTrue(plate.index() == 0 && plate.units() == 2 && !Equipment.broken(plate.result())
                && trim.equals(plate.result().get(DataComponents.TRIM)), "plate repair or trim");
        checkSlots(test, armor, plate, 0);

        var bow = Equipment.assemble(Fittings.core("ember_steel_crossbow"), new ItemStack(Items.STICK),
                new ItemStack(Items.STRING));
        parts = Equipment.parts(bow);
        parts.get(2).setDamageValue(5);
        bow = Equipment.withParts(bow, parts);
        var ammo = ChargedProjectiles.of(new ItemStack(Items.FIREWORK_ROCKET));
        bow.set(DataComponents.CHARGED_PROJECTILES, ammo);
        var string = AnvilRepairs.options(bow, new ItemStack(Items.STRING)).getFirst();
        checkSlots(test, bow, string, 0);
        test.assertTrue(ammo.equals(string.result().get(DataComponents.CHARGED_PROJECTILES)), "lost ammunition");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectModifiedSupplies(GameTestHelper test) {
        var blade = Equipment.head("sword", "wooden");
        var grip = Equipment.parts(Equipment.create("pickaxe", "wooden")).get(1);
        test.assertTrue(!AnvilRepairs.accepts(new ItemStack(Items.STICK)) && AnvilRepairs.accepts(grip)
                && AnvilRepairs.accepts(blade) && AnvilRepairs.options(blade, new ItemStack(Items.STICK)).isEmpty(),
                "raw material or healthy part");
        blade.setDamageValue(3);
        grip.setDamageValue(4);
        for (var material : List.of(Items.STICK, Items.IRON_INGOT, Items.COPPER_INGOT, Items.FLINT, Items.COBBLESTONE)) {
            var supply = new ItemStack(material);
            test.assertTrue(AnvilRepairs.options(blade, supply).size() == 1, "missing head supply " + material);
            var named = supply.copy();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Keep"));
            var marked = supply.copy();
            CustomData.update(DataComponents.CUSTOM_DATA, marked, tag -> tag.putBoolean("keep", true));
            for (var invalid : List.of(named, marked, grip, new ItemStack(Items.COAL), blade)) {
                test.assertTrue(AnvilRepairs.options(blade, invalid).isEmpty()
                        && AnvilRepairs.options(grip, invalid).isEmpty(), "consumed a protected or invalid item");
            }
        }
        test.assertTrue(AnvilRepairs.options(blade.copyWithCount(2), new ItemStack(Items.STICK)).isEmpty(),
                "invalid stack of parts converted into one");
        test.succeed();
    }
}
