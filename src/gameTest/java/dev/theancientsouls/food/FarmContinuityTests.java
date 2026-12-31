package dev.theancientsouls.food;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.world.Climate;
import java.util.ArrayList;
import java.util.HashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FarmContinuityTests {
    private static final CropBlock WHEAT = (CropBlock) Blocks.WHEAT;
    private static final long DAY = 24_000L;
    private static final String CROPS = TheAncientSouls.MOD_ID + ":crop_seasons";

    private static CompoundTag records(LevelChunk chunk) {
        var root = chunk.writeAttachmentsToNBT(chunk.getLevel().registryAccess());
        return root == null ? new CompoundTag() : root.getCompound(CROPS);
    }

    private static String key(BlockPos pos) {
        return Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
    }

    private static void nextRoll(ServerLevel level, boolean hit) {
        for (int seed = 0; seed < 1000; seed++) {
            level.random.setSeed(seed);
            if ((level.random.nextInt(100) < 20) == hit) {
                level.random.setSeed(seed);
                return;
            }
        }
        throw new IllegalStateException("seasonal bonus test seed");
    }

    @GameTest(template = "empty", batch = "farm_replay")
    public static void singleBonusPerStage(GameTestHelper test) {
        var level = test.getLevel();
        long time = level.getDayTime();
        try {
            level.setDayTime(40 * DAY);
            var pos = test.absolutePos(new BlockPos(2, 1, 2));
            level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos, WHEAT.getStateForAge(1), Block.UPDATE_CLIENTS);
            nextRoll(level, false);
            CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(0));
            nextRoll(level, true);
            CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(0));
            test.assertTrue(WHEAT.getAge(level.getBlockState(pos)) == 1, "replaying a miss rerolled the bonus");
            // A real second growth transition in this same tick is still entitled to a bonus.
            level.setBlock(pos, WHEAT.getStateForAge(2), Block.UPDATE_CLIENTS);
            nextRoll(level, true);
            CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(1));
            test.assertTrue(WHEAT.getAge(level.getBlockState(pos)) == 3, "legitimate bonus skipped");
            nextRoll(level, true);
            CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(1));
            test.assertTrue(WHEAT.getAge(level.getBlockState(pos)) == 3, "bonus chained into a second bonus");
        } finally {
            level.setDayTime(time);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "farm_replay")
    public static void unloadedEventsStayCold(GameTestHelper test) {
        var level = test.getLevel();
        var pos = new BlockPos(1_800_000, 64, -1_600_000);
        var young = WHEAT.getStateForAge(6);
        var ripe = WHEAT.getStateForAge(7);
        test.assertTrue(Food.loaded(level, pos) == null, "fixture already loaded");
        Food.grow(new CropGrowEvent.Pre(level, pos, young));
        Food.mature(new CropGrowEvent.Post(level, pos, young, ripe));
        var meal = new ItemStack(Items.BONE_MEAL);
        var event = new BonemealEvent(null, level, pos, young, meal);
        Food.fertilize(event);
        Food.fruitMatured(level, pos, Blocks.MELON.defaultBlockState());
        Food.harvest(new BlockDropsEvent(level, pos, ripe, null, new ArrayList<>(), null, ItemStack.EMPTY));
        test.assertTrue(event.isCanceled() && !event.isSuccessful() && meal.getCount() == 1
                && Food.loaded(level, pos) == null, "late farm event loaded a chunk or spent meal");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "farm_paused")
    public static void frozenCalendarPistonAndWater(GameTestHelper test) {
        var level = test.getLevel();
        var clock = level.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
        boolean enabled = clock.get();
        long day = level.getDayTime(), start = level.getGameTime();
        var piston = new BlockPos(9, 5, 10);
        var water = new BlockPos(20, 5, 10);
        var left = test.absolutePos(piston);
        var right = test.absolutePos(water);
        test.setBlock(piston.west(), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        int expected = 0;
        try {
            level.setDayTime(40 * DAY);
            for (var pos : new BlockPos[]{left, right}) {
                level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(pos, WHEAT.getStateForAge(7), Block.UPDATE_CLIENTS);
                CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(6));
                var entry = records(level.getChunkAt(pos)).getCompound(key(pos));
                test.assertTrue(entry.getInt("percent") == 120, "fixture did not ripen in summer");
                expected += entry.getInt("roll") < 20 ? 2 : 1;
            }
            level.setDayTime(96 * DAY);
            test.setBlock(piston.west(2), Blocks.REDSTONE_BLOCK);
            // Give this water column only a downward outlet.
            for (var d : Direction.Plane.HORIZONTAL)
                level.setBlock(right.relative(d), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(right.above(), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.getFluidState(right.above()).tick(level, right.above());
        } finally {
            level.setDayTime(day);
        }
        int total = expected;
        clock.set(false, level.getServer());
        level.setDayTime(96 * DAY);
        test.runAfterDelay(6, () -> {
            try {
                test.assertTrue(level.getGameTime() > start && level.getDayTime() == 96 * DAY,
                        "daylight freeze affected the wrong clock");
                int wheat = 0, seeds = 0;
                for (var pos : new BlockPos[]{left, right}) {
                    test.assertTrue(!level.getBlockState(pos).is(Blocks.WHEAT)
                            && !records(level.getChunkAt(pos)).contains(key(pos)), "mechanical harvest left a record");
                    for (var drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) {
                        if (drop.getItem().is(Items.WHEAT)) wheat += drop.getItem().getCount();
                        if (drop.getItem().is(Items.WHEAT_SEEDS)) seeds += drop.getItem().getCount();
                    }
                }
                test.assertTrue(wheat == total && seeds >= 2, "piston/water yield " + wheat + "/" + total);
            } finally {
                level.setDayTime(day);
                clock.set(enabled, level.getServer());
            }
            test.succeed();
        });
    }

    // Drive the final growth and drop callbacks for the same 324 plots over eight
    // seasons. Ten units of base loot make every seasonal rate an exact integer.
    @GameTest(template = "den_site", batch = "farm_multi_year")
    public static void eightSeasonHarvestLedger(GameTestHelper test) {
        var level = test.getLevel();
        long day = level.getDayTime();
        var plots = new ArrayList<BlockPos>();
        var chunks = new HashMap<LevelChunk, ArrayList<BlockPos>>();
        for (int x = 6; x < 24; x++) for (int z = 6; z < 24; z++) {
            var pos = test.absolutePos(new BlockPos(x, 5, z));
            level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            plots.add(pos);
            chunks.computeIfAbsent(level.getChunkAt(pos), chunk -> new ArrayList<>()).add(pos);
        }
        test.assertTrue(chunks.size() >= 4, "fixture did not span chunk boundaries");
        int expected = 0, actual = 0;
        try {
            for (int season = 0; season < 8; season++) {
                level.setDayTime((28L * season + 12) * DAY);
                for (var pos : plots) {
                    level.setBlock(pos, WHEAT.getStateForAge(6), Block.UPDATE_CLIENTS);
                    level.setBlock(pos, WHEAT.getStateForAge(7), Block.UPDATE_CLIENTS);
                    CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(6));
                    expected += Food.yieldPercent(Climate.season(level, pos)) / 10;
                }
                level.setDayTime((28L * season + 40) * DAY);
                for (var chunk : chunks.keySet()) Food.reload(new ChunkEvent.Load(chunk, false));
                for (var pos : plots) {
                    CommonHooks.fireCropGrowPost(level, pos, WHEAT.getStateForAge(6));
                    var drops = new ArrayList<ItemEntity>();
                    drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(Items.WHEAT, 7)));
                    drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(Items.WHEAT, 3)));
                    var event = new BlockDropsEvent(level, pos, WHEAT.getStateForAge(7), null, drops, null, ItemStack.EMPTY);
                    Food.harvest(event);
                    Food.harvest(event);
                    for (var drop : drops) actual += drop.getItem().getCount();
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                test.assertTrue(actual == expected, "season " + season + " yield " + actual + "/" + expected);
                chunks.forEach((chunk, positions) -> {
                    var saved = records(chunk);
                    for (var pos : positions)
                        test.assertTrue(!saved.contains(key(pos)), "old harvest leaked into next season");
                });
            }
            System.out.println("TAS_FARM_CONTINUITY seasons=8 plants=" + plots.size() + " chunks=" + chunks.size()
                    + " actual=" + actual + " expected=" + expected);
        } finally {
            level.setDayTime(day);
        }
        test.succeed();
    }
}
