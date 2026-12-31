package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.GameRules;

/** A grouped list of actual part recipes. Selects only untouched ingredients from the inventory. */
final class AssemblyCore {
    private AssemblyCore() {}

    static List<List<RecipeHolder<CraftingRecipe>>> catalog(ServerPlayer player) {
        var level=player.serverLevel();
        Map<String,List<RecipeHolder<CraftingRecipe>>> groups=new java.util.TreeMap<>();
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            var id=holder.id();
            if (!id.getNamespace().equals(TheAncientSouls.MOD_ID) && !id.getNamespace().equals("minecraft")) continue;
            var recipe=holder.value();
            if (recipe.getClass()!=ShapedRecipe.class && recipe.getClass()!=ShapelessRecipe.class) continue;
            var output=recipe.getResultItem(level.registryAccess());
            if (output.getCount()!=1 || !output.isItemEnabled(level.enabledFeatures())) continue;
            String key;
            if (Fittings.isCore(output)) key=EquipmentTemplate.forHead(output).name();
            else if (Equipment.isHandle(output) && output.isDamageableItem()) key="grips";
            else if (Equipment.isBinding(output) && output.isDamageableItem()) key="linings";
            else continue;
            groups.computeIfAbsent(key,k->new ArrayList<>()).add(holder);
        }
        for (var group : groups.values()) group.sort(Comparator.comparing(r->r.id().toString()));
        return List.copyOf(groups.values());
    }

    record Draft(List<ItemStack> after, List<ItemStack> supplies, ItemStack output, boolean ready) {}

    static Draft simulate(ServerPlayer player, RecipeHolder<CraftingRecipe> holder, int quantity) {
        var world=player.serverLevel();
        if (quantity<1 || quantity>AssemblyPlan.limit(player)
                || world.getRecipeManager().byKey(holder.id()).orElse(null)!=holder) return null;
        var recipe=holder.value();
        var input=recipe.getIngredients();
        if (input.isEmpty() || input.size()>9) return null;
        int width=recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : Math.min(3,input.size());
        int height=Math.ceilDiv(input.size(),width);
        var output=recipe.getResultItem(world.registryAccess());
        var inventory=player.getInventory();
        var draft=new ArrayList<>(inventory.items);
        var used=new LinkedHashMap<net.minecraft.world.item.Item,Integer>();
        boolean enough=!world.getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING)
                || player.getRecipeBook().contains(holder.id());
        for (int i=0; i<quantity; i++) {
            var grid=new ArrayList<ItemStack>();
            for (var ingredient : input) {
                if (ingredient.isEmpty()) {
                    grid.add(ItemStack.EMPTY);
                    continue;
                }
                ItemStack piece=ItemStack.EMPTY;
                for (int slot=0; slot<draft.size(); slot++) {
                    var stack=draft.get(slot);
                    if (!PartBench.plain(stack) || !ingredient.test(stack)) continue;
                    piece=stack.copyWithCount(1);
                    draft.set(slot,stack.getCount()==1 ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount()-1));
                    break;
                }
                if (piece.isEmpty()) {
                    enough=false;
                    for (var choice : ingredient.getItems()) {
                        if (PartBench.plain(choice) && ingredient.test(choice)) {
                            piece=choice.copyWithCount(1);
                            break;
                        }
                    }
                    if (piece.isEmpty()) return null;
                }
                grid.add(piece);
                used.merge(piece.getItem(),1,Integer::sum);
            }
            while (grid.size()<width*height) grid.add(ItemStack.EMPTY);
            var pattern=CraftingInput.of(width,height,grid);
            if (!recipe.matches(pattern,world)
                    || !ItemStack.matches(output,recipe.assemble(pattern,world.registryAccess()))
                    || recipe.getRemainingItems(pattern).stream().anyMatch(s->!s.isEmpty())) return null;
        }
        if (player.isCreative()) draft=new ArrayList<>(inventory.items);
        for (int i=0; i<quantity && enough; i++) {
            int empty=-1;
            for (int j=0; j<draft.size(); j++) if (draft.get(j).isEmpty()) { empty=j; break; }
            if (empty==-1) enough=false;
            else draft.set(empty,output.copy());
        }
        var costs=used.entrySet().stream().map(e->new ItemStack(e.getKey(),e.getValue())).toList();
        return new Draft(draft,costs,output.copy(),enough);
    }
}
