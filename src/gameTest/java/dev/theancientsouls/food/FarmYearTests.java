package dev.theancientsouls.food;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.world.Climate;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Four full calendar seasons of the normal wheat random-tick, harvest and seed-use paths. */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FarmYearTests {
    private static final String BATCH = "farm_year";
    private static final CropBlock WHEAT = (CropBlock)Blocks.WHEAT;
    private static final int DAYS = 28;
    private static final int RANDOM_TICKS_PER_DAY = 3;

    private record SeasonRun(Climate.Season season, int firstDay, int wheat, int seeds,
                             int harvests, int replants, int stock) {}

    private static List<BlockPos> plots(GameTestHelper test) {
        var world = test.getLevel();
        var result = new ArrayList<BlockPos>();
        for (int z = 0; z < 5; z++) for (int x = 0; x < 5; x++) {
            var relative = new BlockPos(8 + x * 2, 7, 8 + z * 2);
            var pos = test.absolutePos(relative);
            world.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7),
                Block.UPDATE_CLIENTS);
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            result.add(relative);
        }
        return result;
    }

    private static void plant(GameTestHelper test, Player farmer, BlockPos relative) {
        var world = test.getLevel();
        var soil = test.absolutePos(relative.below());
        farmer.setPos(soil.above(2).getBottomCenter());
        var seed = new ItemStack(Items.WHEAT_SEEDS);
        farmer.setItemInHand(InteractionHand.MAIN_HAND, seed);
        test.useBlock(relative.below(), farmer,
            new BlockHitResult(soil.getCenter(), Direction.UP, soil, false));
        test.assertTrue(seed.isEmpty() && world.getBlockState(soil.above()).is(Blocks.WHEAT)
            && WHEAT.getAge(world.getBlockState(soil.above())) == 0,
            "real seed placement failed at " + relative);
    }

    private static SeasonRun run(GameTestHelper test, Player farmer, Climate.Season season, int firstDay) {
        ServerLevel world = test.getLevel();
        var plots = plots(test);
        int stock = plots.size(), produced = 0, seeds = 0, harvests = 0, replants = 0;
        for (var plot : plots) {
            plant(test, farmer, plot);
            stock--;
        }
        var random = RandomSource.create(77113L);
        // Vanilla uses the supplied source for randomTick, but the seasonal
        // modifier uses the level RNG. Give each plot the same opportunities.
        var seasonal = RandomSource.create(21317L);
        for (int day = 0; day < DAYS; day++) {
            // Advance the actual Overworld calendar but run only a bounded, equal number
            // of vanilla random-tick opportunities on these 25 planted stalks.
            world.setDayTime((long)(firstDay + day - 1) * 24000L + 6000L);
            for (var plot : plots) {
                var pos = test.absolutePos(plot);
                test.assertTrue(Climate.season(world, pos) == season,
                    "test plot left the temperate " + season + " interval");
                for (int tick = 0; tick < RANDOM_TICKS_PER_DAY; tick++) {
                    var state = world.getBlockState(pos);
                    world.random.setSeed(seasonal.nextLong());
                    if (!WHEAT.isMaxAge(state)) state.randomTick(world, pos, random);
                }
                if (!WHEAT.isMaxAge(world.getBlockState(pos))) continue;
                test.assertTrue(world.destroyBlock(pos, true), "ripe wheat did not break");
                int wheat = 0, returned = 0;
                for (var drop : world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.4))) {
                    if (drop.getItem().is(Items.WHEAT)) wheat += drop.getItem().getCount();
                    if (drop.getItem().is(Items.WHEAT_SEEDS)) returned += drop.getItem().getCount();
                    drop.discard();
                }
                test.assertTrue(wheat > 0, "natural harvest produced no wheat");
                produced += wheat;
                seeds += returned;
                harvests++;
                stock += returned;
                if (stock > 0) {
                    plant(test, farmer, plot);
                    stock--;
                    replants++;
                }
            }
        }
        // A seed shortage is allowed to leave a few plots open, but the farm must
        // retain enough stock to establish another crop after this season.
        test.assertTrue(harvests > 0 && replants > 0 && stock > 0,
            "season did not sustain wheat replanting: " + season);
        System.out.println("TAS_FARM_YEAR season=" + season + " wheat=" + produced + " seeds=" + seeds
            + " harvests=" + harvests + " replants=" + replants + " stock=" + stock);
        return new SeasonRun(season, firstDay, produced, seeds, harvests, replants, stock);
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void temperateWholeYear(GameTestHelper test) {
        var world = test.getLevel();
        long previous = world.getDayTime();
        var farmer = test.makeMockPlayer(GameType.SURVIVAL);
        try {
            var spring = run(test, farmer, Climate.Season.SPRING, 1);
            var summer = run(test, farmer, Climate.Season.SUMMER, 29);
            var autumn = run(test, farmer, Climate.Season.AUTUMN, 57);
            var winter = run(test, farmer, Climate.Season.WINTER, 85);
            test.assertTrue(spring.wheat > autumn.wheat && summer.wheat > autumn.wheat
                && autumn.wheat > winter.wheat && winter.replants > 0,
                "whole-season wheat output lost seasonal ordering: " + spring.wheat + "/" + summer.wheat
                    + "/" + autumn.wheat + "/" + winter.wheat);
            System.out.println("TAS_FARM_YEAR total spring=" + spring.wheat + " summer=" + summer.wheat
                + " autumn=" + autumn.wheat + " winter=" + winter.wheat + " plants=25 days=28");
        } finally {
            world.setDayTime(previous);
        }
        test.succeed();
    }
}
