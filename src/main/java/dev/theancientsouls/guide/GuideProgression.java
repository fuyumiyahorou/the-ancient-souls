package dev.theancientsouls.guide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Reading order only. No unlocks, milestones or inventory operations. */
public final class GuideProgression {
    private GuideProgression() {}

    public static final List<String> PLATES = List.of(
            "leather", "gold", "chainmail", "frost_iron", "violet_steel",
            "white_gold", "violet_gold", "regal", "bronze", "rock_shell", "steel",
            "ember_steel", "dark_steel", "red_gold", "dark_gold", "copper",
            "iron", "diamond", "netherite", "royal", "turtle");
    public static final List<String> BOOKS = List.of(
            "pinnacle_sharpness", "pinnacle_power", "pinnacle_efficiency", "pinnacle_protection", "pinnacle_unbreaking");

    /** Each ingredient occupies its own slot, even when four slots show the same steel.
     * Pad narrow shaped rows without moving a hole or losing the last row of a loose recipe. */
    public static List<List<ItemStack>> cells(List<Ingredient> ingredients, FeatureFlagSet enabled,
                                             int width, int columns) {
        if (width < 1 || width > columns || columns > 3 || ingredients.size() > width * columns) return List.of();
        var cells = new ArrayList<List<ItemStack>>(columns * columns);
        for (int i = 0; i < columns * columns; i++) cells.add(List.of(ItemStack.EMPTY));
        for (int i = 0; i < ingredients.size(); i++) {
            var input = ingredients.get(i);
            if (input.isEmpty()) continue;
            var choices = Arrays.stream(input.getItems()).filter(item -> !item.isEmpty() && item.isItemEnabled(enabled))
                    .filter(input::test).toList();
            if (choices.isEmpty()) return List.of();
            cells.set(i / width * columns + i % width, choices);
        }
        return cells;
    }

    /** Different slot periods let the flower and sweetener show every pairing on a pinned page. */
    public static ItemStack displayed(List<ItemStack> choices, long millis) {
        return choices.get((int)(millis / 1600 % choices.size()));
    }

    /** A server pack may replace an output while keeping the recipe ID and enchanted-book item. */
    public static boolean matchesBook(String path, ItemStack result) {
        if (!result.is(Items.ENCHANTED_BOOK) || result.getCount() != 1) return false;
        var entries = result.get(DataComponents.STORED_ENCHANTMENTS);
        if (entries == null || entries.size() != 1) return false;
        var key = entries.keySet().iterator().next();
        return key.is(ResourceLocation.fromNamespaceAndPath(MOD_ID, path)) && entries.getLevel(key) == 1;
    }
}
