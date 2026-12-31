package dev.theancientsouls.curse.compass;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.expedition.WitherSpoils;
import java.util.HashSet;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/** Only unique, transferable boss materials qualify. No player claims, generic drops or client-provided provenance. */
final class CompassRecipe extends CustomRecipe {
    private static final Map<String,String> SOURCES=Map.of(
            "blood_fang","vampire_lord","hollow_plate","hollow_knight","lunar_heart","moon_wolf",
            "marshal_sigil","bone_marshal","warden_resonance","warden","frost_plate","guardian_snow",
            "wind_membrane","guardian_sky","ring_basalt","delve_1","censer_heart","delve_2",
            "spire_seal","spire_cinder_warden");

    CompassRecipe(CraftingBookCategory category) { super(category); }

    @Nullable static String source(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var wither=WitherSpoils.source(stack);
        if (wither!=null) return wither;
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals(MOD_ID) ? SOURCES.get(id.getPath()) : null;
    }

    private static boolean distinct(CraftingInput input) {
        if (input.ingredientCount()!=3) return false;
        var origins=new HashSet<String>();
        for (int i=0;i<input.size();i++) {
            var stack=input.getItem(i);
            if (stack.isEmpty()) continue;
            var id=source(stack);
            if (id==null || !origins.add(id)) return false;
        }
        return origins.size()==3;
    }

    @Override public boolean matches(CraftingInput input,Level level) { return distinct(input); }
    @Override public ItemStack assemble(CraftingInput input,HolderLookup.Provider access) {
        return distinct(input) ? ImmortalCompass.ITEM.toStack() : ItemStack.EMPTY;
    }
    @Override public boolean canCraftInDimensions(int width,int height) { return width*height>=3; }
    @Override public RecipeSerializer<?> getSerializer() { return ImmortalCompass.RECIPE.get(); }
}
