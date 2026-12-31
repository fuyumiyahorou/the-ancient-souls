package dev.theancientsouls.food;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.world.Climate;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class GourdHarvestTests {
    private static final long SUMMER = 40L * 24000;
    private static final long WINTER = 96L * 24000;

    private static String key(BlockPos pos) {
        return Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
    }

    private static CompoundTag record(GameTestHelper test, BlockPos pos) {
        var world = test.getLevel();
        var root = world.getChunkAt(pos).writeAttachmentsToNBT(world.registryAccess());
        return root == null ? new CompoundTag()
            : root.getCompound(TheAncientSouls.MOD_ID + ":crop_seasons").getCompound(key(pos)).copy();
    }

    private static void prepare(GameTestHelper test, BlockPos stem, Block block) {
        var world = test.getLevel();
        world.setBlock(stem.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(stem.east().below(), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (var side : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST))
            world.setBlock(stem.relative(side), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(stem, block.defaultBlockState().setValue(StemBlock.AGE, 7), Block.UPDATE_CLIENTS);
        world.setBlock(stem.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(stem.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    @GameTest(template = "site", batch = "gourd_seasons")
    public static void actualFruitBirthLocksSeason(GameTestHelper test) {
        var world = test.getLevel();
        long prior = world.getDayTime();
        try {
            world.setDayTime(SUMMER);
            for (var stemBlock : List.of(Blocks.MELON_STEM, Blocks.PUMPKIN_STEM)) {
                BlockPos stem = test.absolutePos(new BlockPos(stemBlock == Blocks.MELON_STEM ? 6 : 12, 5, 8));
                prepare(test, stem, stemBlock);
                test.assertTrue(world.getRawBrightness(stem, 0) >= 9, "test stem has no growth light");
                var random = RandomSource.create(stemBlock == Blocks.MELON_STEM ? 13271 : 19381);
                for (int i = 0; i < 1024 && world.getBlockState(stem).is(stemBlock); i++)
                    world.getBlockState(stem).randomTick(world, stem, random);
                BlockPos fruit = stem.east();
                Block expected = stemBlock == Blocks.MELON_STEM ? Blocks.MELON : Blocks.PUMPKIN;
                test.assertTrue(world.getBlockState(fruit).is(expected), "mature stem never made its fruit");
                var locked = record(test, fruit);
                test.assertTrue(locked.getInt("percent") == Food.yieldPercent(Climate.season(world, fruit))
                    && locked.getInt("roll") >= 0 && locked.getInt("roll") < 100,
                    "fruit did not lock its birth season");
                world.setDayTime(WINTER);
                test.assertTrue(record(test, fruit).equals(locked), "season change rerolled fruit yield");
                world.destroyBlock(fruit, true);
                test.assertTrue(record(test, fruit).isEmpty(), "fruit harvest kept a stale yield record");
                world.setDayTime(SUMMER);
            }
        } finally {
            world.setDayTime(prior);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "gourd_seasons")
    public static void handPlacementAndSeasonGate(GameTestHelper test) {
        var world = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        for (Item fruitItem : List.of(Items.MELON, Items.PUMPKIN)) {
            BlockPos fruit = test.absolutePos(new BlockPos(fruitItem == Items.MELON ? 6 : 12, 5, 12));
            world.setBlock(fruit.below(), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(fruit, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(fruitItem));
            var hit = new BlockHitResult(fruit.below().getCenter().add(0, .5, 0), Direction.UP, fruit.below(), false);
            var result = fruitItem.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
            test.assertTrue(result.consumesAction() && world.getBlockState(fruit).is(
                fruitItem == Items.MELON ? Blocks.MELON : Blocks.PUMPKIN), "hand placement failed");
            test.assertTrue(record(test, fruit).isEmpty(), "placed fruit gained a maturity bonus");
        }
        test.assertTrue(GourdHarvest.growthPercent(Climate.Season.WINTER) == 75
                && GourdHarvest.growthPercent(Climate.Season.DRY) == 90
                && GourdHarvest.growthPercent(Climate.Season.SUMMER) == 120,
            "stem growth uses the wrong calendar rates");
        test.succeed();
    }
}
