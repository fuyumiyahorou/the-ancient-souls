package dev.theancientsouls.guide;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import java.util.Arrays;
import java.util.List;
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
        for (var input : recipe.getIngredients()) {
            test.assertTrue(Arrays.stream(input.getItems()).anyMatch(stack -> !stack.isEmpty()
                    && stack.isItemEnabled(level.enabledFeatures()) && input.test(stack)), "empty guide cell " + path);
        }
        return result.copy();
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
            var blend = page(test, metal + "_blend", metal + "_blend", metal.endsWith("_gold") ? 3 : 2);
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
