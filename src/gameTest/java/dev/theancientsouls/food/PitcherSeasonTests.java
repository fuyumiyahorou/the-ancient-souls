package dev.theancientsouls.food;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PitcherSeasonTests {
    private static CompoundTag record(GameTestHelper test, BlockPos pos) {
        var level = test.getLevel();
        var tag = level.getChunkAt(pos).writeAttachmentsToNBT(level.registryAccess());
        String key = Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
        return tag == null ? new CompoundTag() : tag.getCompound(MOD_ID + ":crop_seasons").getCompound(key).copy();
    }

    @GameTest(template = "site", skyAccess = true, batch = "pitcher_seasons")
    public static void harvestEitherHalfOnce(GameTestHelper test) {
        var level = test.getLevel();
        long prior = level.getDayTime();
        var random = RandomSource.create(9327);
        try {
            for (boolean upper : new boolean[]{false, true}) {
                var pos = test.absolutePos(new BlockPos(upper ? 6 : 12, 5, 10));
                level.setDayTime((upper ? 40L : 98L) * 24000);
                level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(pos, Blocks.PITCHER_CROP.defaultBlockState().setValue(PitcherCropBlock.AGE, 2), Block.UPDATE_CLIENTS);
                level.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                var meal = new ItemStack(Items.BONE_MEAL, 2);
                test.assertTrue(!BoneMealItem.applyBonemeal(meal, level, pos, null) && meal.getCount() == 2
                        && record(test, pos).isEmpty(), "blocked stalk grew");
                level.removeBlock(pos.above(), false);
                if (upper) {
                    test.assertTrue(BoneMealItem.applyBonemeal(meal, level, pos, null) && meal.getCount() == 1
                            && record(test, pos).isEmpty(), "first paired stage counted as mature");
                    test.assertTrue(BoneMealItem.applyBonemeal(meal, level, pos.above(), null) && meal.isEmpty(),
                            "failed to fertilize upper half");
                } else {
                    for (int i = 0; i < 1024 && !CropType.PITCHER.ripe(level.getBlockState(pos)); i++)
                        level.getBlockState(pos).randomTick(level, pos, random);
                }
                var entry = record(test, pos);
                test.assertTrue(CropType.PITCHER.ripe(level.getBlockState(pos))
                        && CropType.pitcherTop(level.getBlockState(pos.above()))
                        && CropType.PITCHER.ripe(level.getBlockState(pos.above()))
                        && entry.getInt("percent") == (upper ? 120 : 80)
                        && record(test, pos.above()).isEmpty(), "two halves did not share one mature root");
                level.setDayTime((upper ? 98L : 40L) * 24000);
                test.assertTrue(level.destroyBlock(upper ? pos.above() : pos, true), "harvest failed");
                int expected = upper && entry.getInt("roll") < 20 ? 2 : 1;
                int count = 0;
                for (var drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5))) {
                    test.assertTrue(drop.getItem().is(Items.PITCHER_PLANT), "reissued an ancient seed");
                    count += drop.getItem().getCount();
                    drop.discard();
                }
                test.assertTrue(count == expected && record(test, pos).isEmpty() && level.isEmptyBlock(pos)
                        && level.isEmptyBlock(pos.above()), "pitcher yielded " + count + "/" + expected);
            }
        } finally {
            level.setDayTime(prior);
        }
        test.succeed();
    }
}
