package dev.theancientsouls.traits;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.survival.Survival;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ThermalLiningTests {
    private static ItemStack stitch(GameTestHelper test, ItemStack... materials) {
        var world = test.getLevel();
        var input = CraftingInput.of(2, 2, List.of(materials));
        var matches = world.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, world);
        test.assertTrue(matches.size() == 1, "missing or ambiguous lining recipe " + matches);
        return matches.getFirst().value().assemble(input, world.registryAccess());
    }

    private static ItemStack armor(String slot, ItemStack lining) {
        return Equipment.assemble(Fittings.core("iron_" + slot), new ItemStack(Items.STICK), lining);
    }

    @GameTest(template = "empty")
    public static void stitchAndSwapLining(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        var fur = stitch(test, new ItemStack(Items.WHITE_WOOL), new ItemStack(Items.LEATHER),
            new ItemStack(Items.STRING), ItemStack.EMPTY);
        var mesh = stitch(test, Materials.PLANT_FIBER.toStack(), new ItemStack(Items.STRING),
            new ItemStack(Items.STRING), ItemStack.EMPTY);
        test.assertTrue(fur.is(Linings.FUR.get()) && mesh.is(Linings.MESH.get())
            && !EquipmentTemplate.SPEAR.accepts(2, fur), "lining identity or wrong template");
        var chest = armor("chestplate", fur);
        wearer.setItemSlot(EquipmentSlot.CHEST, chest);
        test.assertTrue(MaterialTraits.outfit(wearer).adjustAir(0) == 3, "fur did not insulate");
        var parts = Equipment.parts(chest);
        var saved = parts.set(2, mesh);
        var changed = Equipment.withParts(chest, parts);
        wearer.setItemSlot(EquipmentSlot.CHEST, changed);
        test.assertTrue(MaterialTraits.outfit(wearer).adjustAir(42) == 39 && ItemStack.matches(saved, fur)
            && ItemStack.matches(Equipment.parts(changed).getFirst(), Equipment.parts(chest).getFirst()),
            "swap changed plate or kept the fur effect");
        parts = Equipment.parts(changed);
        parts.get(2).setDamageValue(parts.get(2).getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(changed, parts));
        test.assertTrue(MaterialTraits.outfit(wearer).adjustAir(42) == 42, "broken mesh still cooled");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void adaptiveLiningAndEnchantmentShareOneLimit(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        var lining = stitch(test, Materials.FROST_IRON_INGOT.toStack(), Materials.EMBER_STEEL_INGOT.toStack(),
            Materials.AETHER_CRYSTAL.toStack(), new ItemStack(Items.LEATHER));
        test.assertTrue(lining.is(Linings.ADAPTIVE.get()), "adaptive lining recipe");
        var chest = armor("chestplate", lining);
        var boots = Fittings.core("iron_boots");
        boots.enchant(test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(MaterialTraits.REGULATION), 3);
        wearer.setItemSlot(EquipmentSlot.HEAD, armor("helmet", lining));
        wearer.setItemSlot(EquipmentSlot.CHEST, chest);
        wearer.setItemSlot(EquipmentSlot.LEGS, armor("leggings", lining));
        wearer.setItemSlot(EquipmentSlot.FEET, Equipment.assemble(boots, new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        var outfit = MaterialTraits.outfit(wearer);
        test.assertTrue(!chest.isEnchanted() && outfit.regulation() == 8 && outfit.adjustAir(20) == 21
            && Survival.nextTemperature(37, outfit.adjustAir(-30)) < 37
            && Survival.nextTemperature(37, outfit.adjustAir(75)) > 37, "regulation cap or extremes");
        var parts = Equipment.parts(chest);
        parts.get(2).setDamageValue(parts.get(2).getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(chest, parts));
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 6, "broken lining should leave five vs six");
        wearer.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 5, "remaining linings lost");
        parts.get(2).setDamageValue(0);
        wearer.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(chest, parts));
        test.assertTrue(MaterialTraits.outfit(wearer).regulation() == 8, "repair did not restore automatic adjustment");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void frostGripAndColdWear(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        var spear = Equipment.create("spear", "iron");
        var parts = Equipment.parts(spear);
        var grip = EquipmentTemplate.SPEAR.options(1).stream().filter(stack ->
            BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals("frost_iron_long_shaft")).findFirst().orElseThrow();
        parts.set(1, grip);
        wearer.setItemSlot(EquipmentSlot.MAINHAND, Equipment.withParts(spear, parts));
        wearer.setItemSlot(EquipmentSlot.OFFHAND, grip.copy());
        var outfit = MaterialTraits.outfit(wearer);
        test.assertTrue(outfit.adjustAir(-5) == -4 && outfit.adjustAir(42) == 42 && outfit.adjustAir(20.5F) == 21,
            "frost grip warmed hot air, exceeded neutral or counted a spare");
        grip.setDamageValue(grip.getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.MAINHAND, Equipment.withParts(spear, parts));
        test.assertTrue(MaterialTraits.outfit(wearer).adjustAir(-5) == -5
            && MaterialTraits.frostProtection(0, 0) == 20 && MaterialTraits.frostProtection(30, -1) == 40
            && MaterialTraits.frostProtection(10, .01F) == 10, "broken grip or incorrect cold threshold");
        test.succeed();
    }
}
