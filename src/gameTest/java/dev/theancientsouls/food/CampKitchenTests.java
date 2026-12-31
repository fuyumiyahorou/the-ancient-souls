package dev.theancientsouls.food;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CampKitchenTests {
    private CampKitchenTests() {}

    private static final class Eater extends FakePlayer {
        Eater(ServerLevel level) {
            super(level, new GameProfile(UUID.randomUUID(), "camp-kitchen-test"));
            setGameMode(GameType.SURVIVAL);
        }

        void finishMeal() {
            completeUsingItem();
        }
    }

    @GameTest(template = "empty", batch = "camp_kitchen")
    public static void craftAndEatVegetableSoup(GameTestHelper test) {
        var level = test.getLevel();
        var input = CraftingInput.of(2, 2, List.of(
                new ItemStack(Items.PUMPKIN), new ItemStack(Items.BAKED_POTATO),
                new ItemStack(Items.CARROT), new ItemStack(Items.BOWL)));
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow().value();
        ItemStack soup = recipe.assemble(input, level.registryAccess());
        test.assertTrue(soup.is(CampKitchen.SOUP.get()) && soup.getCount() == 1,
                "four vegetable ingredients did not craft pumpkin soup");
        var withMeat = CraftingInput.of(2, 2, List.of(
                new ItemStack(Items.PUMPKIN), new ItemStack(Items.BAKED_POTATO),
                new ItemStack(Items.COOKED_BEEF), new ItemStack(Items.BOWL)));
        ItemStack meatResult = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, withMeat, level)
                .map(found -> found.value().assemble(withMeat, level.registryAccess()))
                .orElse(ItemStack.EMPTY);
        test.assertTrue(!recipe.matches(withMeat, level) && !meatResult.is(CampKitchen.SOUP.get()),
                "meat replaced the vegetable ingredient");

        var eater = new Eater(level);
        eater.getFoodData().setFoodLevel(6);
        Survival.drink(eater, -5f);
        PlayerState.vitals(eater).putFloat("hp_chest", 4f);
        eater.setHealth(8f);
        eater.setItemInHand(InteractionHand.MAIN_HAND, soup);
        test.assertTrue(soup.use(level, eater, InteractionHand.MAIN_HAND).getResult().consumesAction()
                && eater.isUsingItem(), "pumpkin soup did not enter the eating action");
        eater.finishMeal();
        test.assertTrue(eater.getMainHandItem().is(Items.BOWL)
                && eater.getFoodData().getFoodLevel() == 12,
                "eating did not restore hunger or return the bowl");
        test.assertTrue(Survival.water(eater) == 17f, "pumpkin soup did not restore two water");
        test.assertTrue(Trauma.hp(eater, 1) == 4f && eater.getHealth() == 8f,
                "pumpkin soup healed a severe injury");
        test.succeed();
    }
}
