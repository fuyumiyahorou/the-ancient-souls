package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;

/** Use the world's resolved shaped recipes. Never consume a trained grip as an ordinary stick. */
final class PartBench {
    static final List<String> PATTERNS = List.of("_axe_head","_pickaxe_head","_sword_blade","_sword_guard",
            "_spear_head","_dagger_blade","_long_shaft","_short_grip");
    static final int[] SLOTS = {0,1,4,5};
    private static final TagKey<Item> FASTENERS=TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"guard_fasteners"));
    record Quote(ResourceLocation recipe, ItemStack output, int material, int extras, ItemStack supply) {}

    // The tag only routes a stack to a slot. Actual payment must match the resolved recipe.
    static boolean auxiliary(ItemStack stack) {
        return stack.is(Materials.PLANT_FIBER.get()) || stack.is(FASTENERS);
    }

    static List<ItemStack> fasteners(Level level,ItemStack raw,ItemStack guard) {
        if (!Equipment.isGuard(guard)) return List.of();
        var id=BuiltInRegistries.ITEM.getKey(guard.getItem()).withPrefix("equipment/");
        var holder=level.getRecipeManager().byKey(id).orElse(null);
        if (holder==null || !(holder.value() instanceof ShapedRecipe recipe)) return List.of();
        for (var slot:recipe.getIngredients()) if (!slot.isEmpty() && !slot.test(raw))
            return choices(slot,level);
        return List.of();
    }

    private static List<ItemStack> choices(Ingredient slot, Level world) {
        return java.util.Arrays.stream(slot.getItems()).filter(PartBench::plain)
                .filter(PartBench::auxiliary).filter(slot::test)
                .filter(s -> s.isItemEnabled(world.enabledFeatures())).toList();
    }

    static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && stack.isComponentsPatchEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    static Quote quote(ServerPlayer player, ItemStack raw, int pattern) {
        return quote(player,raw,pattern,ItemStack.EMPTY);
    }

    static Quote quote(ServerPlayer player, ItemStack raw, int pattern,ItemStack offered) {
        if (!plain(raw) || auxiliary(raw)) return null;
        var world = player.serverLevel();
        var unit = raw.copyWithCount(1);
        int variants=pattern>=6 ? 4 : Equipment.materials().size();
        for (int i=0; i<variants; i++) {
            String base=pattern>=6 ? List.of("","bone","steel","frost_iron").get(i) : Equipment.materials().get(i).name();
            String name = base.isEmpty() ? PATTERNS.get(pattern).substring(1) : base+PATTERNS.get(pattern);
            var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"equipment/" + name);
            var holder = world.getRecipeManager().byKey(id).orElse(null);
            if (holder == null || !(holder.value() instanceof ShapedRecipe recipe)
                    || world.getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING)
                    && !player.getRecipeBook().contains(id)) continue;
            int units = 0, ties = 0;
            ItemStack supply=ItemStack.EMPTY;
            var grid = new ArrayList<ItemStack>();
            for (var ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) grid.add(ItemStack.EMPTY);
                else if (ingredient.test(unit)) { grid.add(unit.copy()); units++; }
                else {
                    // A guard uses exactly one alternative, so a single bench slot can
                    // reproduce every supported workbench input, including a batch.
                    if (supply.isEmpty()) {
                        if (pattern!=3) supply=Materials.PLANT_FIBER.toStack();
                        else if (plain(offered) && auxiliary(offered) && ingredient.test(offered)
                                && offered.isItemEnabled(world.enabledFeatures())) supply=offered.copyWithCount(1);
                        else {
                            var options=choices(ingredient,world);
                            if (options.isEmpty()) break;
                            supply=options.getFirst().copyWithCount(1);
                        }
                    }
                    if (!ingredient.test(supply)) break;
                    grid.add(supply.copy());
                    ties++;
                }
            }
            if (units == 0 || grid.size()!=recipe.getIngredients().size()) continue;
            var input = CraftingInput.of(recipe.getWidth(),recipe.getHeight(),grid);
            if (!recipe.matches(input,world) || recipe.getRemainingItems(input).stream().anyMatch(s -> !s.isEmpty()))
                continue;
            var result = recipe.assemble(input,world.registryAccess());
            if (result.getCount()!=1 || !result.isItemEnabled(world.enabledFeatures())
                    || !BuiltInRegistries.ITEM.getKey(result.getItem()).equals(id.withPath(name))
                    || !Equipment.isHead(result) && !Equipment.isGuard(result) && !Equipment.isHandle(result)) continue;
            return new Quote(id,result,units,ties,supply);
        }
        return null;
    }
}
