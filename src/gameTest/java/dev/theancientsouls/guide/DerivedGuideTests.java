package dev.theancientsouls.guide;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DerivedGuideTests {
    private static final List<String> METALS = List.of("violet_steel", "dark_steel",
            "white_gold", "red_gold", "violet_gold", "dark_gold");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    // A valid crafting recipe alone is not enough. The guide needs a displayable choice
    // for every ingredient, including strict component ingredients and material tags.
    private static ItemStack page(GameTestHelper test, String path, String output, int columns) {
        var level = test.getLevel();
        var recipe = level.getRecipeManager().byKey(id(path)).orElseThrow().value();
        var result = recipe.getResultItem(level.registryAccess());
        test.assertTrue(!recipe.isSpecial() && !recipe.isIncomplete() && !result.isEmpty()
                && result.isItemEnabled(level.enabledFeatures())
                && BuiltInRegistries.ITEM.getKey(result.getItem()).equals(id(output)), "hidden guide result " + path);
        if (columns == 1) {
            test.assertTrue(recipe.getType() == RecipeType.SMELTING, "missing furnace page " + path);
        } else {
            test.assertTrue(recipe instanceof ShapelessRecipe && recipe.canCraftInDimensions(3, 3)
                    && recipe.canCraftInDimensions(2, 2) == (columns == 2), "wrong crafting station " + path);
        }
        var cells = GuideProgression.cells(recipe.getIngredients(), level.enabledFeatures(), columns, columns);
        test.assertTrue(cells.size() == columns * columns, "hidden guide grid " + path);
        for (int i = 0; i < recipe.getIngredients().size(); i++) {
            var input = recipe.getIngredients().get(i);
            test.assertTrue(!cells.get(i).isEmpty() && cells.get(i).stream().allMatch(input::test),
                    "wrong guide cell " + path + " at " + i);
        }
        return result.copy();
    }

    private static ItemStack blend(GameTestHelper test, String metal, int amount, Map<String,Integer> required) {
        var path = metal + "_blend";
        var result = page(test, path, path, 3);
        var level = test.getLevel();
        var ingredients = level.getRecipeManager().byKey(id(path)).orElseThrow().value().getIngredients();
        var cells = GuideProgression.cells(ingredients, level.enabledFeatures(), 3, 3);
        var actual = new HashMap<String,Integer>();
        int slots = amount == 4 ? 7 : 6;
        for (int i = 0; i < cells.size(); i++) {
            var stack = cells.get(i).stream().filter(s -> s.is(Items.IRON_INGOT)).findFirst().orElse(cells.get(i).getFirst());
            test.assertTrue(i < slots ? stack.getCount() == 1 : stack.isEmpty(), "misplaced slot " + path + " " + i);
            if (!stack.isEmpty()) actual.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), 1, Integer::sum);
        }
        test.assertTrue(actual.equals(required) && result.getCount() == amount, "incorrect batch " + path + " " + actual);
        return result;
    }

    @GameTest(template = "empty", batch = "survival_guide")
    public static void fluxAndAlloyDiagrams(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-alloys"));
        player.setGameMode(GameType.SURVIVAL);
        var grid = new SimpleContainer(9);
        var flux = page(test, "frost_iron_ingot_from_smelting_raw_frost_iron", "frost_flux", 1);
        GuideDiscovery.smelt(new PlayerEvent.ItemSmeltedEvent(player, flux));
        String mod = MOD_ID + ":";
        var base = blend(test, "steel", 4, Map.of("minecraft:iron_ingot", 4, "minecraft:charcoal", 2, mod+"rock_shell", 1));
        GuideDiscovery.craft(new PlayerEvent.ItemCraftedEvent(player, base, grid));
        String[] steels = {"frost_iron", "ember_steel", "violet_steel", "dark_steel"};
        String[] golds = {"white_gold", "red_gold", "violet_gold", "dark_gold"};
        String[] drops = {"frost_marrow", "flame_gland", "storm_sac", "umbral_marrow"};
        String[] extras = {"minecraft:snowball", mod+"ember_core", "minecraft:amethyst_shard", "minecraft:blackstone"};
        for (int i = 0; i < steels.length; i++) {
            var steel = blend(test, steels[i], 4, Map.of(mod+"steel_ingot", 4, mod+"frost_flux", 1,
                    mod+drops[i], 1, extras[i], 1));
            var gold = blend(test, golds[i], 2, Map.of(mod+steels[i]+"_ingot", 2, "minecraft:gold_ingot", 2,
                    mod+"aether_crystal", 1, mod+"chime_gem", 1));
            GuideDiscovery.craft(new PlayerEvent.ItemCraftedEvent(player, steel, grid));
            GuideDiscovery.craft(new PlayerEvent.ItemCraftedEvent(player, gold, grid));
        }
        test.assertTrue(bits(player) == 0 && extraBits(player) == 0 && phase2Bits(player) == 0,
                "a flux or blend credited an ingot, crystal, ore or visit");
        for (String metal : List.of("frost_iron", "ember_steel")) {
            var ingot = page(test, metal + "_ingot_from_smelting_" + metal + "_blend", metal + "_ingot", 1);
            GuideDiscovery.smelt(new PlayerEvent.ItemSmeltedEvent(player, ingot));
            test.assertTrue((metal.equals("frost_iron") ? FROST : EMBERSTEEL).done(player), "missing " + metal);
        }
        test.assertTrue(bits(player) == (FROST.bit() | EMBERSTEEL.bit()), "smelting credited an ingredient");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "survival_guide")
    public static void bandageAlternatives(GameTestHelper test) {
        var level = test.getLevel();
        var yarrow = BuiltInRegistries.ITEM.get(id("yarrow"));
        for (String path : List.of("advanced_bandage", "emergency_bandage")) {
            page(test, path, path, 3);
            var recipe = level.getRecipeManager().byKey(id(path)).orElseThrow().value();
            var cells = GuideProgression.cells(recipe.getIngredients(), level.enabledFeatures(), 3, 3);
            boolean emergency = path.equals("emergency_bandage");
            int bandages = emergency ? 3 : 2;
            test.assertTrue(cells.stream().filter(c -> !c.getFirst().isEmpty()).count() == (emergency ? 9 : 6)
                    && cells.stream().filter(c -> c.getFirst().is(BuiltInRegistries.ITEM.get(id("bandage")))).count() == bandages
                    && cells.stream().filter(c -> c.getFirst().is(Items.HONEYCOMB)).count() == (emergency ? 2 : 1),
                    "clipped or merged supplies on " + path);
            var flowers = cells.stream().filter(c -> c.size() == 3).findFirst().orElseThrow();
            var sweeteners = cells.stream().filter(c -> c.size() == 2).findFirst().orElseThrow();
            var seen = new HashSet<List<net.minecraft.world.item.Item>>();
            for (int i=0; i<6; i++) seen.add(List.of(GuideProgression.displayed(flowers, 1600L*i).getItem(),
                    GuideProgression.displayed(sweeteners, 1600L*i).getItem()));
            for (var flower : List.of(Items.DANDELION, Items.POPPY, yarrow))
                for (var sweetener : List.of(Items.SUGAR, yarrow))
                    test.assertTrue(seen.contains(List.of(flower, sweetener)), "missing " + path + " supply pair");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "survival_guide")
    public static void materialPagesDoNotAwardSources(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-reader"));
        player.setGameMode(GameType.SURVIVAL);
        // Previous saves used bits 23 and 41 for SOUL and GUARDIAN. Preserve an unknown bit too.
        long prior = (1L << 23) | (1L << 41) | (1L << 59);
        PlayerState.permanent(player).putLong("guide", prior);
        test.assertTrue(SOUL.done(player) && GUARDIAN.done(player), "legacy achievements moved");
        var grid = new SimpleContainer(9);
        var inv = player.getInventory();
        int slot = 0;
        for (var name : List.of("hardwood", "ebony")) {
            var wood = page(test, name, name, 2);
            GuideDiscovery.craft(new PlayerEvent.ItemCraftedEvent(player, wood, grid));
            inv.setItem(slot++, wood);
        }
        for (var metal : METALS) {
            var blend = page(test, metal + "_blend", metal + "_blend", 3);
            var ingot = page(test, metal + "_ingot_from_smelting_" + metal + "_blend", metal + "_ingot", 1);
            GuideDiscovery.craft(new PlayerEvent.ItemCraftedEvent(player, blend, grid));
            GuideDiscovery.smelt(new PlayerEvent.ItemSmeltedEvent(player, ingot));
            inv.setItem(slot++, blend);
            inv.setItem(slot++, ingot);
        }
        GuideDiscovery.scan(player);
        test.assertTrue(bits(player) == prior && PlayerState.souls(player) == 0 && player.totalExperience == 0,
                "derivatives awarded source materials, journeys or rewards");
        inv.setItem(0, Materials.AETHER_CRYSTAL.toStack());
        GuideDiscovery.scan(player);
        test.assertTrue(bits(player) == (prior | CRYSTAL.bit()), "crystal required prior progression or granted the End");
        inv.setItem(0, Materials.STEEL_INGOT.toStack());
        inv.setItem(1, new ItemStack(Items.OAK_LOG));
        GuideDiscovery.scan(player);
        test.assertTrue(bits(player) == (prior | CRYSTAL.bit() | STEEL.bit() | WOOD.bit()),
                "new recipe links changed source milestones");
        test.succeed();
    }
}
