package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Verify the recipes that win after pack resolution, including every repeated handle or binding cell. */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ComponentIngredientTests {
    private static List<ItemStack> protectedInputs(GameTestHelper test, Item raw) {
        var head = Equipment.parts(Equipment.create("axe", "stone")).getFirst();
        var assembled = Equipment.assemble(head, new ItemStack(Items.STICK),
            new ItemStack(raw == Items.STICK ? Items.STRING : raw));
        var detached = Equipment.parts(assembled).get(raw == Items.STICK ? 1 : 2);
        test.assertTrue(detached.is(raw) && detached.isDamageableItem(), "missing reusable fitting");
        var worn = detached.copy();
        worn.setDamageValue(1);
        var broken = detached.copy();
        broken.setDamageValue(broken.getMaxDamage());
        var named = new ItemStack(raw);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
        var trained = new ItemStack(raw);
        CustomData.update(DataComponents.CUSTOM_DATA, trained, tag -> tag.putBoolean("protected_test", true));
        var enchanted = new ItemStack(raw);
        enchanted.enchant(test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.UNBREAKING), 1);
        return List.of(detached, worn, broken, named, trained, enchanted);
    }

    private static int check(GameTestHelper test, ResourceLocation id, int width, Item... materials) {
        var world = test.getLevel();
        var manager = world.getRecipeManager();
        int height = materials.length / width;
        var stacks = Arrays.stream(materials).map(i -> i == Items.AIR ? ItemStack.EMPTY : new ItemStack(i, 4)).toList();
        var grid = CraftingInput.of(width, height, stacks);
        var holder = manager.getRecipeFor(RecipeType.CRAFTING, grid, world)
            .orElseThrow(() -> new IllegalStateException("no usable recipe for " + id));
        var name = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
        var made = holder.value().assemble(grid, world.registryAccess());
        test.assertTrue(holder.id().equals(id) && Fittings.isCore(made) && ItemStack.matches(made, Fittings.core(name)),
            id + " unexpectedly resolved to " + holder.id() + " -> " + made);

        int checked = 0;
        for (int slot = 0; slot < materials.length; slot++) {
            Item raw = materials[slot];
            if (raw != Items.STICK && raw != Items.STRING && raw != Items.LEATHER) continue;
            checked++;
            // Recipe viewers and the vanilla book must still have a plain, usable ingredient to display.
            var icons = holder.value().getIngredients();
            int mirror = slot / width * width + width - 1 - slot % width;
            var options = icons.get(icons.get(slot).test(stacks.get(slot)) ? slot : mirror).getItems();
            test.assertTrue(Arrays.stream(options).anyMatch(s -> s.is(raw) && s.isComponentsPatchEmpty()),
                id + " missing display ingredient " + slot);
            for (var part : protectedInputs(test, raw)) {
                var modified = new ArrayList<>(stacks);
                modified.set(slot, part);
                var candidate = CraftingInput.of(width, height, modified);
                test.assertTrue(!holder.value().matches(candidate, world)
                    && manager.getRecipeFor(RecipeType.CRAFTING, candidate, world).isEmpty(),
                    id + " consumed a protected input at " + slot + " " + part);
            }
        }
        return checked;
    }

    private static int builtin(GameTestHelper test, String name, int width, Item... items) {
        return check(test, ResourceLocation.withDefaultNamespace(name), width, items);
    }

    @GameTest(template = "empty", batch = "component_ingredients")
    public static void toolsAndArmor(GameTestHelper test) {
        Item grip = Items.STICK, tie = Items.LEATHER, gap = Items.AIR;
        var tools = Map.of("wooden", Items.OAK_PLANKS, "stone", Items.COBBLESTONE, "iron", Items.IRON_INGOT,
            "golden", Items.GOLD_INGOT, "diamond", Items.DIAMOND);
        int checked = 0;
        for (var entry : tools.entrySet()) {
            var head = entry.getValue();
            checked += builtin(test, entry.getKey() + "_hoe", 2, head, head, gap, grip, gap, grip);
            checked += builtin(test, entry.getKey() + "_shovel", 1, head, grip, grip);
        }
        checked += builtin(test, "brush", 1, Items.FEATHER, Items.COPPER_INGOT, grip);
        checked += builtin(test, "leather_helmet", 3, tie,tie,tie, tie,gap,tie);
        checked += builtin(test, "leather_chestplate", 3, tie,gap,tie, tie,tie,tie, tie,tie,tie);
        checked += builtin(test, "leather_leggings", 3, tie,tie,tie, tie,gap,tie, tie,gap,tie);
        checked += builtin(test, "leather_boots", 3, tie,gap,tie, tie,gap,tie);
        test.assertTrue(checked == 45, "tool or armor input coverage changed");
        // Planks and stone are still tags. Verify a second material and the mirrored hoe shape.
        builtin(test, "wooden_hoe", 2, Items.SPRUCE_PLANKS, Items.SPRUCE_PLANKS, grip, gap, grip, gap);
        builtin(test, "stone_shovel", 1, Items.BLACKSTONE, grip, grip);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "component_ingredients")
    public static void bowsAndRod(GameTestHelper test) {
        Item grip = Items.STICK, tie = Items.STRING, hook = Items.TRIPWIRE_HOOK, gap = Items.AIR;
        int checked = builtin(test, "bow", 3, gap,grip,tie, grip,gap,tie, gap,grip,tie);
        checked += builtin(test, "crossbow", 3, grip,Items.IRON_INGOT,grip, tie,hook,tie, gap,grip,gap);
        checked += builtin(test, "fishing_rod", 3, gap,gap,grip, gap,grip,tie, grip,gap,tie);
        var metals = Map.of("steel", Materials.STEEL_INGOT.get(), "frost_iron", Materials.FROST_IRON_INGOT.get(),
            "ember_steel", Materials.EMBER_STEEL_INGOT.get());
        for (var entry : metals.entrySet()) {
            var ingot = entry.getValue();
            var prefix = "fittings/" + entry.getKey();
            checked += check(test, ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, prefix + "_bow"),
                3, gap,ingot,tie, grip,gap,tie, gap,ingot,tie);
            checked += check(test, ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, prefix + "_crossbow"),
                3, ingot,grip,ingot, tie,hook,tie, gap,grip,gap);
        }
        test.assertTrue(checked == 40, "ranged or rod input coverage changed");
        test.succeed();
    }
}
