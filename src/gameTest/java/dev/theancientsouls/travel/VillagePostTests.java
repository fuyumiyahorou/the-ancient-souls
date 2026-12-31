package dev.theancientsouls.travel;

import dev.theancientsouls.TheAncientSouls;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VillagePostTests {
    private static final String BATCH = "village_posts";
    private static final int WRITE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record Plot(ServerLevel level, LevelChunk chunk, BlockPos center) {}

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void steepVillageStreet(GameTestHelper test) {
        var plot = shelf(test);
        var center = plot.center();
        var chunk = plot.chunk();
        var world = plot.level();
        for (int x = 0; x < 16; ++x) {
            world.setBlock(chunk.getPos().getBlockAt(x, center.getY() - 1, 8),
                    Blocks.DIRT_PATH.defaultBlockState(), WRITE);
        }
        var site = VillagePlot.find(world, chunk, center.below(13));
        test.assertTrue(site != null && !chunk.getBlockState(site.stone().below()).is(Blocks.DIRT_PATH)
                && chunk.getBlockState(site.landing().below()).is(Blocks.DIRT_PATH), "missed elevated street");
        test.assertTrue(VillagePost.place(world, chunk, site) && Travel.clear(world, site.landing()),
                "unpaved arrival at a path");
        int paths = 0;
        for (int x = 0; x < 16; ++x)
            if (chunk.getBlockState(chunk.getPos().getBlockAt(x, center.getY() - 1, 8)).is(Blocks.DIRT_PATH)) paths++;
        test.assertTrue(paths == 15, "changed more than one road block");
        System.out.println("TAS_VILLAGE_SLOPE vertical=13 paths=15 landing=ok");
        test.succeed();
    }

    // The 32-wide den_site template contains the whole chosen chunk. Every read below
    // stays in that one chunk; skyAccess avoids a GameTest barrier being mistaken for a roof.
    private static Plot shelf(GameTestHelper test) {
        var level = test.getLevel();
        var sample = test.absolutePos(new BlockPos(16, 7, 16));
        var chunk = level.getChunkAt(sample);
        var center = chunk.getPos().getBlockAt(8, sample.getY(), 8);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            level.setBlock(chunk.getPos().getBlockAt(x, center.getY() - 2, z),
                    Blocks.DIRT.defaultBlockState(), WRITE);
            level.setBlock(chunk.getPos().getBlockAt(x, center.getY() - 1, z),
                    Blocks.GRASS_BLOCK.defaultBlockState(), WRITE);
        }
        return new Plot(level, chunk, center);
    }

    private static VillagePlot.Site find(GameTestHelper test, Plot plot) {
        var site = VillagePlot.find(plot.level(), plot.chunk(), plot.center());
        test.assertTrue(site != null, "flat village courtyard had no candidate");
        test.assertTrue((site.stone().getX() & 15) >= 2 && (site.stone().getX() & 15) <= 13
                && (site.stone().getZ() & 15) >= 2 && (site.stone().getZ() & 15) <= 13
                && site.stone().getY() == plot.center().getY()
                && site.stone().distManhattan(site.landing()) == 1,
                "candidate escaped the start chunk, moved to a roof, or lost its landing");
        return site;
    }

    private static Direction toward(VillagePlot.Site site) {
        return Direction.getNearest(site.landing().getX() - site.stone().getX(), 0,
                site.landing().getZ() - site.stone().getZ());
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void openCourtyardGetsLocalLampAndKeepsLanding(GameTestHelper test) {
        var plot = shelf(test);
        var site = find(test, plot);
        var level = plot.level();
        var lamp = site.stone().relative(toward(site).getOpposite());
        var neighbor = level.getChunkSource().getChunkNow(plot.chunk().getPos().x + 1,
                plot.chunk().getPos().z);
        test.assertTrue(VillagePost.place(level, plot.chunk(), site), "open village courtyard refused a post");
        test.assertTrue(level.getBlockState(site.stone()).is(Travel.WAYSTONE.get())
                && level.getBlockState(site.landing()).isAir()
                && level.getBlockState(site.landing().above()).isAir()
                && level.getBlockState(site.stone().above()).isAir()
                && level.getBlockState(site.landing().below()).isFaceSturdy(level, site.landing().below(), Direction.UP),
                "waystone or safe adjacent landing missing");
        test.assertTrue(level.getBlockState(site.stone().below()).is(Blocks.COBBLESTONE)
                || level.getBlockState(site.stone().below()).is(Blocks.SANDSTONE),
                "natural ground did not receive a local stone foundation");
        var base = level.getBlockState(lamp);
        test.assertTrue((base.is(BlockTags.FENCES) || base.is(BlockTags.WALLS))
                && level.getBlockState(lamp.above()).is(base.getBlock())
                && level.getBlockState(lamp.above(2)).is(Blocks.LANTERN),
                "open plot did not get its two-part lamp post");
        var before = List.of(level.getBlockState(site.stone().below()), base,
                level.getBlockState(lamp.above()), level.getBlockState(lamp.above(2)));
        test.assertTrue(!VillagePost.place(level, plot.chunk(), site)
                && before.equals(List.of(level.getBlockState(site.stone().below()),
                        level.getBlockState(lamp), level.getBlockState(lamp.above()),
                        level.getBlockState(lamp.above(2)))),
                "repeating place rebuilt or damaged the existing post");
        test.assertTrue(level.getChunkSource().getChunkNow(plot.chunk().getPos().x + 1,
                plot.chunk().getPos().z) == neighbor,
                "village post loaded a neighboring chunk");
        var outside = new VillagePlot.Site(site.stone().east(16), site.landing().east(16));
        test.assertTrue(!VillagePost.place(level, plot.chunk(), outside)
                && level.getChunkSource().getChunkNow(plot.chunk().getPos().x + 1,
                        plot.chunk().getPos().z) == neighbor,
                "a candidate from another chunk was accepted or loaded");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void crampedPlotDegradesWithoutReplacingOldBlocks(GameTestHelper test) {
        var plot = shelf(test);
        var site = find(test, plot);
        var level = plot.level();
        var forbidden = new ArrayList<BlockPos>();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            var at = site.stone().relative(direction);
            if (at.equals(site.landing())) continue;
            level.setBlock(at, Blocks.OAK_PLANKS.defaultBlockState(), WRITE);
            forbidden.add(at);
        }
        test.assertTrue(VillagePost.place(level, plot.chunk(), site)
                && level.getBlockState(site.stone()).is(Travel.WAYSTONE.get())
                && level.getBlockState(site.landing()).isAir(),
                "small village court did not retain a usable plain waystone");
        for (var old : forbidden)
            test.assertTrue(level.getBlockState(old).is(Blocks.OAK_PLANKS)
                    && !level.getBlockState(old.above()).is(Blocks.LANTERN)
                    && !level.getBlockState(old.above(2)).is(Blocks.LANTERN),
                    "degraded post replaced an existing building block");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void avoidRoofCropAndExistingVillageWork(GameTestHelper test) {
        var plot = shelf(test);
        var level = plot.level();
        var center = plot.center();
        var farm = center.west(3);
        var roof = center.above(3);
        level.setBlock(farm.below(), Blocks.FARMLAND.defaultBlockState(), WRITE);
        level.setBlock(farm, Blocks.WHEAT.defaultBlockState(), WRITE);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            level.setBlock(roof.offset(dx, 0, dz), Blocks.OAK_PLANKS.defaultBlockState(), WRITE);
        var oldChest = center.offset(4, 0, 4);
        level.setBlock(oldChest, Blocks.CHEST.defaultBlockState(), WRITE);
        test.assertTrue(!VillagePlot.space(level, plot.chunk(), farm, 3)
                && !VillagePlot.space(level, plot.chunk(), center, 3),
                "farmland or roof was accepted as an outdoor stone site");
        var site = VillagePlot.find(level, plot.chunk(), center);
        test.assertTrue(site != null && !site.stone().equals(farm)
                && site.stone().getY() == center.getY()
                && !level.getBlockState(site.stone().below()).is(Blocks.FARMLAND)
                && VillagePost.place(level, plot.chunk(), site),
                "plot chose a roof or farmland instead of the open courtyard");
        test.assertTrue(level.getBlockState(farm.below()).is(Blocks.FARMLAND)
                && level.getBlockState(farm).is(Blocks.WHEAT)
                && level.getBlockState(roof).is(Blocks.OAK_PLANKS)
                && level.getBlockState(oldChest).is(Blocks.CHEST),
                "village post damaged an old farm, roof, or chest");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void allFarmlandRejectsPlacement(GameTestHelper test) {
        var plot = shelf(test);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
            plot.level().setBlock(plot.chunk().getPos().getBlockAt(x, plot.center().getY() - 1, z),
                    Blocks.FARMLAND.defaultBlockState(), WRITE);
        var forced = new VillagePlot.Site(plot.center(), plot.center().east());
        test.assertTrue(VillagePlot.find(plot.level(), plot.chunk(), plot.center()) == null
                && !VillagePost.place(plot.level(), plot.chunk(), forced)
                && plot.level().getBlockState(plot.center().below()).is(Blocks.FARMLAND)
                && plot.level().getBlockState(plot.center()).isAir(),
                "all-farmland village plot was replaced by a waystone");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void newStartOnlyQueueOnceAndNeverRespawns(GameTestHelper test) {
        var plot = shelf(test);
        var chunk = plot.chunk();
        var level = plot.level();
        var candidate = find(test, plot);
        test.assertTrue(!chunk.hasData(VillageWaystones.POST),
                "integration fixture already has a saved village post; refusing to touch it");
        try {
            test.assertTrue(!VillageWaystones.discover(chunk, false, plot.center())
                    && !VillageWaystones.populate(level, chunk)
                    && VillageWaystones.locate(chunk) == null
                    && !chunk.hasData(VillageWaystones.POST),
                    "old chunk or unprepared job created a village post");
            test.assertTrue(VillageWaystones.discover(chunk, true, plot.center())
                    && !VillageWaystones.discover(chunk, true, plot.center()),
                    "new village start was not recorded exactly once");
            var pending = chunk.getExistingDataOrNull(VillageWaystones.POST).copy();
            test.assertTrue(pending.contains("Center", Tag.TAG_LONG), "pending center was not saved");
            chunk.removeData(VillageWaystones.POST);
            chunk.setData(VillageWaystones.POST, pending);
            VillageWaystones.enqueue(level, chunk);
            VillageWaystones.enqueue(level, chunk);
            VillageWaystones.drain(level);
            BlockPos stone = VillageWaystones.locate(chunk);
            test.assertTrue(candidate.stone().equals(stone)
                    && level.getBlockState(stone).is(Travel.WAYSTONE.get())
                    && !chunk.getExistingDataOrNull(VillageWaystones.POST).contains("Center")
                    && !VillageWaystones.populate(level, chunk)
                    && !VillageWaystones.discover(chunk, true, plot.center()),
                    "queued attempt duplicated, lost, or moved the village post");
            level.removeBlock(stone, false);
            VillageWaystones.enqueue(level, chunk);
            VillageWaystones.drain(level);
            test.assertTrue(VillageWaystones.locate(chunk) == null
                    && level.getBlockState(stone).isAir()
                    && !VillageWaystones.populate(level, chunk),
                    "mined village stone respawned from an old record");
        } finally {
            chunk.removeData(VillageWaystones.POST);
        }
        test.succeed();
    }
}
