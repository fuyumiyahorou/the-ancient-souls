package dev.theancientsouls.food;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FoodBonemealTests {
    private FoodBonemealTests() {}

    @GameTest(batch = "food_bonemeal", template = "empty")
    public static void farmingSkillAddsOnlyOnePlayerStage(GameTestHelper test) {
        var level = test.getLevel();
        var low = test.makeMockPlayer(GameType.SURVIVAL);
        var high = test.makeMockPlayer(GameType.SURVIVAL);
        PlayerState.setSkill(low, "farming", 1);
        PlayerState.setPerk(low, "farming", 7);
        PlayerState.setSkill(high, "farming", 18);
        PlayerState.setPerk(high, "farming", 0);
        test.assertTrue(Food.bonemealBonusPercent(null) == 0
                && Food.bonemealBonusPercent(low) == 0
                && Food.bonemealBonusPercent(high) == 34,
                "farming skill chance or perk independence changed");
        PlayerState.setSkill(high, "farming", 100);
        test.assertTrue(Food.bonemealBonusPercent(high) == 38, "farming chance exceeded its cap");
        PlayerState.setSkill(high, "farming", 18);

        CropBlock wheat = (CropBlock) Blocks.WHEAT;
        BlockPos pos = test.absolutePos(new BlockPos(2, 1, 2));
        level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        int bonuses = 0;
        for (int seed = 0; seed < 96; seed++) {
            level.setBlock(pos, wheat.getStateForAge(0), Block.UPDATE_CLIENTS);
            level.random.setSeed(seed);
            ItemStack dispenserMeal = new ItemStack(Items.BONE_MEAL, 2);
            test.assertTrue(BoneMealItem.applyBonemeal(dispenserMeal, level, pos, null)
                    && dispenserMeal.getCount() == 1, "dispenser did not apply one bone meal");
            int baseAge = wheat.getAge(level.getBlockState(pos));
            test.assertTrue(baseAge >= 2 && baseAge <= 5, "unexpected vanilla wheat growth");

            level.setBlock(pos, wheat.getStateForAge(0), Block.UPDATE_CLIENTS);
            level.random.setSeed(seed);
            ItemStack lowMeal = new ItemStack(Items.BONE_MEAL, 2);
            test.assertTrue(BoneMealItem.applyBonemeal(lowMeal, level, pos, low)
                    && lowMeal.getCount() == 1 && wheat.getAge(level.getBlockState(pos)) == baseAge,
                    "level one or farming perk altered growth");

            level.setBlock(pos, wheat.getStateForAge(0), Block.UPDATE_CLIENTS);
            level.random.setSeed(seed);
            ItemStack highMeal = new ItemStack(Items.BONE_MEAL, 2);
            test.assertTrue(BoneMealItem.applyBonemeal(highMeal, level, pos, high)
                    && highMeal.getCount() == 1, "high-skill player did not use one bone meal");
            int highAge = wheat.getAge(level.getBlockState(pos));
            test.assertTrue(highAge == baseAge || highAge == baseAge + 1,
                    "farming bonus changed vanilla growth by more than one stage");
            bonuses += highAge - baseAge;
        }
        test.assertTrue(bonuses > 0 && bonuses < 96, "player farming chance never fired or always fired");

        level.setBlock(pos, wheat.getStateForAge(wheat.getMaxAge()), Block.UPDATE_CLIENTS);
        ItemStack matureMeal = new ItemStack(Items.BONE_MEAL, 2);
        test.assertTrue(!BoneMealItem.applyBonemeal(matureMeal, level, pos, high)
                && matureMeal.getCount() == 2 && wheat.isMaxAge(level.getBlockState(pos)),
                "mature crop consumed meal or grew again");
        test.succeed();
    }
}
