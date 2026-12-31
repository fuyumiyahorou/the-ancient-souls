package dev.theancientsouls.materials;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.advancements.critereon.InventoryChangeTrigger;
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

    private static void unlock(GameTestHelper test, String name, Item... discoveries) {
        var advancement = test.getLevel().getServer().getAdvancements().get(id("recipes/materials/" + name));
        test.assertTrue(advancement != null && advancement.value().rewards().recipes().contains(id(name)),
                "missing recipe book unlock for " + name);
        for (var ingredient : discoveries) {
            test.assertTrue(advancement.value().requirements().test(key -> {
                var trigger = advancement.value().criteria().get(key);
                return trigger != null && trigger.triggerInstance() instanceof InventoryChangeTrigger.TriggerInstance change
                        && change.items().size() == 1 && change.items().getFirst().test(new ItemStack(ingredient));
            }),
                    name + " not discoverable from " + ingredient);
        }
    }

    // Use shuffled slots and resolve every matching recipe to catch collisions with part patterns.
    private static ItemStack craft(GameTestHelper test, String name, int count, Item... ingredients) {
        var world = test.getLevel();
        int width = ingredients.length == 4 ? 2 : 3;
        int height = (ingredients.length + width - 1) / width;
        var slots = new ArrayList<ItemStack>();
        for (Item item : ingredients) slots.add(new ItemStack(item));
        while (slots.size() < width * height) slots.add(ItemStack.EMPTY);
        var grid = CraftingInput.of(width, height, slots);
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
            test.assertTrue(!recipe.matches(CraftingInput.of(width, height, shortGrid), world),
                    name + " accepted a missing ingredient at " + i);
        }
        unlock(test, name);
        return result;
    }

    private static void furnaces(GameTestHelper test, String input, String prefix, String output) {
        var world = test.getLevel();
        var recipes = world.getRecipeManager();
        var slow = new SingleRecipeInput(new ItemStack(item(input)));
        var fast = new SingleRecipeInput(new ItemStack(item(input)));
        var normal = recipes.getRecipesFor(RecipeType.SMELTING, slow, world);
        var blast = recipes.getRecipesFor(RecipeType.BLASTING, fast, world);
        String furnaceId = prefix + "_from_smelting_" + input;
        String blastId = prefix + "_from_blasting_" + input;
        test.assertTrue(normal.size() == 1 && blast.size() == 1
                && normal.getFirst().id().equals(id(furnaceId)) && blast.getFirst().id().equals(id(blastId)),
                "incorrect furnace routes for " + input);
        var furnace = normal.getFirst().value();
        var blaster = blast.getFirst().value();
        var first = furnace.assemble(slow, world.registryAccess());
        var second = blaster.assemble(fast, world.registryAccess());
        test.assertTrue(furnace.getCookingTime() == 200 && blaster.getCookingTime() == 100
                && ItemStack.matches(first, new ItemStack(item(output))) && ItemStack.matches(first, second),
                "one input must yield one identical product in either furnace: " + input);
        unlock(test, furnaceId, item(input));
        unlock(test, blastId, item(input));
    }

    private static void sources(GameTestHelper test, String output, Set<ResourceLocation> expected) {
        var world = test.getLevel();
        var observed = new HashSet<ResourceLocation>();
        var product = item(output);
        for (var holder : world.getRecipeManager().getRecipes()) {
            if (!holder.value().getResultItem(world.registryAccess()).is(product)) continue;
            observed.add(holder.id());
            for (var ingredient : holder.value().getIngredients()) {
                if (output.equals("steel_blend") && ingredient.test(new ItemStack(Items.IRON_INGOT))) continue;
                test.assertTrue(ingredient.getItems().length == 1, "ambiguous alloy input " + holder.id());
            }
        }
        test.assertTrue(observed.equals(expected), "unexpected sources for " + output + ": " + observed);
    }

    @GameTest(template = "empty", batch = "alloy_sources")
    public static void frostOreOnlyProducesFlux(GameTestHelper test) {
        var expected = new HashSet<ResourceLocation>();
        for (var input : List.of("raw_frost_iron", "frost_iron_ore", "deepslate_frost_iron_ore")) {
            // The old recipe ids are persisted by players' recipe books.
            furnaces(test, input, "frost_iron_ingot", "frost_flux");
            expected.add(id("frost_iron_ingot_from_smelting_" + input));
            expected.add(id("frost_iron_ingot_from_blasting_" + input));
        }
        sources(test, "frost_flux", expected);
        test.succeed();
    }

    private static void alloy(GameTestHelper test, String metal, int count, Item... ingredients) {
        var blend = metal + "_blend";
        var ingot = metal + "_ingot";
        craft(test, blend, count, ingredients);
        sources(test, blend, Set.of(id(blend)));
        furnaces(test, blend, ingot, ingot);
        sources(test, ingot, Set.of(id(ingot + "_from_smelting_" + blend), id(ingot + "_from_blasting_" + blend)));
    }

    @GameTest(template = "empty", batch = "alloy_sources")
    public static void steelRequiresRockShell(GameTestHelper test) {
        var shell = item("rock_shell");
        var iron = Items.IRON_INGOT;
        var charcoal = Items.CHARCOAL;
        alloy(test, "steel", 4, iron, charcoal, iron, shell, iron, charcoal, iron);
        unlock(test, "steel_blend", iron, shell);
        var world = test.getLevel();
        var legacy = CraftingInput.of(2, 1, List.of(new ItemStack(iron), new ItemStack(charcoal)));
        test.assertTrue(world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, legacy, world).isEmpty(),
                "old one-iron one-charcoal recipe still available");
        var named = new ItemStack(shell);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Reserved shell"));
        var modified = CraftingInput.of(3, 3, List.of(new ItemStack(iron), new ItemStack(charcoal), new ItemStack(iron),
                named, new ItemStack(iron), new ItemStack(charcoal), new ItemStack(iron), ItemStack.EMPTY, ItemStack.EMPTY));
        test.assertTrue(world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, modified, world).isEmpty(),
                "steel consumed a protected shell");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "alloy_sources")
    public static void steelAndGoldRoutes(GameTestHelper test) {
        Item steel = Materials.STEEL_INGOT.get();
        Item flux = item("frost_flux");
        Item gem = item("chime_gem");
        var metals = List.of("frost_iron", "ember_steel", "violet_steel", "dark_steel");
        var trophies = List.of(item("frost_marrow"), item("flame_gland"), item("storm_sac"), item("umbral_marrow"));
        var additives = List.of(Items.SNOWBALL, Materials.EMBER_CORE.get(), Items.AMETHYST_SHARD, Items.BLACKSTONE);
        var colors = List.of("white", "red", "violet", "dark");
        for (int i = 0; i < metals.size(); i++) {
            var metal = metals.get(i);
            alloy(test, metal, 4, steel, trophies.get(i), steel, additives.get(i), flux, steel, steel);
            unlock(test, metal + "_blend", steel, flux, trophies.get(i));
            var base = item(metal + "_ingot");
            var gold = colors.get(i) + "_gold";
            alloy(test, gold, 2, Items.GOLD_INGOT, base, Materials.AETHER_CRYSTAL.get(), base, gem, Items.GOLD_INGOT);
            unlock(test, gold + "_blend", base, Materials.AETHER_CRYSTAL.get(), gem);
            for (int slot : List.of(2, 5)) {
                var slots = List.of(new ItemStack(base), new ItemStack(base), Materials.AETHER_CRYSTAL.toStack(),
                        new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.GOLD_INGOT), new ItemStack(gem));
                slots.get(slot).set(DataComponents.CUSTOM_NAME, Component.literal("Keep crystal"));
                test.assertTrue(test.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,
                        CraftingInput.of(3, 2, slots), test.getLevel()).isEmpty(), "reserved crystal consumed by " + gold);
            }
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
