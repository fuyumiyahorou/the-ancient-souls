package dev.theancientsouls.guide;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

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

    /** A server pack may replace an output while keeping the recipe ID and enchanted-book item. */
    public static boolean matchesBook(String path, ItemStack result) {
        if (!result.is(Items.ENCHANTED_BOOK) || result.getCount() != 1) return false;
        var entries = result.get(DataComponents.STORED_ENCHANTMENTS);
        if (entries == null || entries.size() != 1) return false;
        var key = entries.keySet().iterator().next();
        return key.is(ResourceLocation.fromNamespaceAndPath(MOD_ID, path)) && entries.getLevel(key) == 1;
    }
}
