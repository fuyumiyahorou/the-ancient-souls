package dev.theancientsouls.materials;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AlloySourceTests {
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(id(name)).orElseThrow();
    }

    private static void unlock(GameTestHelper test, String name) {
        var advancement = test.getLevel().getServer().getAdvancements().get(id("recipes/materials/" + name));
        test.assertTrue(advancement != null && advancement.value().rewards().recipes().contains(id(name)),
                "missing recipe book unlock for " + name);
    }

    // Use shuffled slots and resolve every matching recipe to catch collisions with part patterns.
    private static ItemStack craft(GameTestHelper test, String name, int count, Item... ingredients) {
        var world = test.getLevel();
        int width = ingredients.length == 4 ? 2 : 3;
        var slots = new ArrayList<ItemStack>();
        for (Item item : ingredients) slots.add(new ItemStack(item));
        while (slots.size() < width * 2) slots.add(ItemStack.EMPTY);
        var grid = CraftingInput.of(width, 2, slots);
        var matches = world.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, grid, world);
        test.assertTrue(matches.size() == 1 && matches.getFirst().id().equals(id(name)),
                "missing or conflicting recipe " + name + " " + matches);
        var recipe = matches.getFirst().value();
        var result = recipe.assemble(grid, world.registryAccess());
        test.assertTrue(ItemStack.matches(result, new ItemStack(item(name), count))
                && recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty),
                "incorrect yield or refunded materials for " + name);
        for (int i = 0; i < ingredients.length; i++) {
            var shortGrid = new ArrayList<>(slots);
            shortGrid.set(i, ItemStack.EMPTY);
            test.assertTrue(!recipe.matches(CraftingInput.of(width, 2, shortGrid), world),
                    name + " accepted a missing ingredient at " + i);
        }
        unlock(test, name);
        return result;
    }

    private static Item alloy(GameTestHelper test, String metal, Item... ingredients) {
        var world = test.getLevel();
        var recipes = world.getRecipeManager();
        String blend = metal + "_blend";
        var batch = craft(test, blend, 2, ingredients);
        var slow = new SingleRecipeInput(batch.split(1));
        var fast = new SingleRecipeInput(batch.split(1));
        var normal = recipes.getRecipesFor(RecipeType.SMELTING, slow, world);
        var blast = recipes.getRecipesFor(RecipeType.BLASTING, fast, world);
        String ingot = metal + "_ingot";
        String furnaceId = ingot + "_from_smelting_" + blend;
        String blastId = ingot + "_from_blasting_" + blend;
        test.assertTrue(batch.isEmpty() && normal.size() == 1 && blast.size() == 1
                && normal.getFirst().id().equals(id(furnaceId)) && blast.getFirst().id().equals(id(blastId)),
                "incorrect furnace routes for " + blend);
        var furnace = normal.getFirst().value();
        var blaster = blast.getFirst().value();
        var first = furnace.assemble(slow, world.registryAccess());
        var second = blaster.assemble(fast, world.registryAccess());
        test.assertTrue(furnace.getCookingTime() == 200 && blaster.getCookingTime() == 100
                && ItemStack.matches(first, new ItemStack(item(ingot))) && ItemStack.matches(first, second),
                "one blend must yield one identical ingot in either furnace: " + metal);
        unlock(test, furnaceId);
        unlock(test, blastId);
        return first.getItem();
    }

    @GameTest(template = "empty", batch = "alloy_sources")
    public static void steelAndGoldRoutes(GameTestHelper test) {
        Item steel = Materials.STEEL_INGOT.get();
        Item violet = alloy(test, "violet_steel", Items.REDSTONE, steel, Items.AMETHYST_SHARD, steel);
        Item dark = alloy(test, "dark_steel", steel, Items.COAL, steel, Items.BLACKSTONE);
        var bases = List.of(Materials.FROST_IRON_INGOT.get(), Materials.EMBER_STEEL_INGOT.get(), violet, dark);
        var colors = List.of("white", "red", "violet", "dark");
        for (int i = 0; i < bases.size(); i++) {
            var base = bases.get(i);
            alloy(test, colors.get(i) + "_gold", Items.GOLD_INGOT, base, Materials.AETHER_CRYSTAL.get(),
                    base, Items.GOLD_INGOT);
            var crystal = Materials.AETHER_CRYSTAL.toStack();
            crystal.set(DataComponents.CUSTOM_NAME, Component.literal("Keep lining"));
            var grid = CraftingInput.of(3, 2, List.of(new ItemStack(base), new ItemStack(base), crystal,
                    new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.GOLD_INGOT), ItemStack.EMPTY));
            test.assertTrue(test.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid,
                    test.getLevel()).isEmpty(), "reserved crystal consumed by " + colors.get(i));
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "alloy_sources")
    public static void compressedTimber(GameTestHelper test) {
        Item fiber = Materials.PLANT_FIBER.get();
        for (var log : List.of(Items.OAK_LOG, Items.STRIPPED_MANGROVE_LOG, Items.CHERRY_WOOD,
                Items.CRIMSON_STEM, Items.STRIPPED_WARPED_HYPHAE)) {
            craft(test, "hardwood", 1, log, fiber, Items.COPPER_INGOT, log);
        }
        var wood = craft(test, "hardwood", 1, Items.STRIPPED_ACACIA_WOOD, Items.COPPER_INGOT,
                Items.WARPED_STEM, fiber);
        craft(test, "ebony", 1, Items.QUARTZ, Items.CHARCOAL, wood.getItem(), Items.OBSIDIAN);
        var binding = new ItemStack(fiber);
        binding.set(DataComponents.CUSTOM_NAME, Component.literal("Keep binding"));
        wood.set(DataComponents.CUSTOM_NAME, Component.literal("Keep handle"));
        var hardwood = CraftingInput.of(2, 2, List.of(new ItemStack(Items.OAK_LOG), new ItemStack(Items.OAK_LOG),
                new ItemStack(Items.COPPER_INGOT), binding));
        var ebony = CraftingInput.of(2, 2, List.of(wood, new ItemStack(Items.CHARCOAL),
                new ItemStack(Items.QUARTZ), new ItemStack(Items.OBSIDIAN)));
        for (var grid : List.of(hardwood, ebony))
            test.assertTrue(test.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid,
                    test.getLevel()).isEmpty(), "woodworking consumed a protected part");
        test.succeed();
    }
}
