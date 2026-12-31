package dev.theancientsouls.world;

import static net.minecraft.world.level.block.Blocks.*;

import dev.theancientsouls.TheAncientSouls;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrailCaveTests {
    private static ProtoChunk fixture(GameTestHelper test, Block cap) {
        var level = test.getLevel();
        var center = new ChunkPos(-3072, 6144);
        int count = 0;
        for (int x = -3072; x < -3068; ++x) for (int z = 6144; z < 6148; ++z) {
            var pos = new ChunkPos(x, z);
            if (TrailCave.candidate(level.getSeed(), pos, false)) {
                center = pos;
                ++count;
            }
        }
        test.assertTrue(count == 1, "candidate jitter");
        var chunk = new ProtoChunk(center, UpgradeData.EMPTY, level,
                level.registryAccess().registryOrThrow(Registries.BIOME), null);
        for (int x = 0; x < 16; ++x) for (int z = 0; z < 16; ++z) {
            for (int y = 48; y <= 70; ++y)
                chunk.setBlockState(center.getBlockAt(x, y, z), (y > 65 ? cap : STONE).defaultBlockState(), false);
            if (cap == SNOW_BLOCK) chunk.setBlockState(center.getBlockAt(x, 71, z), SNOW.defaultBlockState(), false);
            if (cap == GRASS_BLOCK) chunk.setBlockState(center.getBlockAt(x, 76, z), OAK_LEAVES.defaultBlockState(), false);
        }
        chunk.setPersistedStatus(ChunkStatus.CARVERS);
        return chunk;
    }

    @GameTest(template = "den_site", batch = "trail_cave")
    public static void woodedAndSnowyCandidates(GameTestHelper test) {
        var biomes = test.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        test.assertTrue(TrailCave.sheltered(biomes.getHolderOrThrow(Biomes.FOREST))
                && TrailCave.sheltered(biomes.getHolderOrThrow(Biomes.SNOWY_PLAINS))
                && TrailCave.sheltered(biomes.getHolderOrThrow(Biomes.SNOWY_TAIGA))
                && !TrailCave.sheltered(biomes.getHolderOrThrow(Biomes.DESERT)), "biome selection");
        for (int grid = -20; grid <= 20; ++grid) {
            int original = 0;
            int[] quadrants = new int[4];
            for (int x = 0; x < 4; ++x) for (int z = 0; z < 4; ++z) {
                var pos = new ChunkPos(grid * 4 + x, -grid * 4 + z);
                boolean extra = TrailCave.candidate(test.getLevel().getSeed(), pos, true);
                if (TrailCave.candidate(test.getLevel().getSeed(), pos, false)) {
                    ++original;
                    test.assertTrue(extra, "lost base site");
                }
                if (extra) ++quadrants[x / 2 + 2 * (z / 2)];
            }
            test.assertTrue(original == 1, "base frequency");
            for (int n : quadrants) test.assertTrue(n == 1, "quadrant frequency");
        }
        test.succeed();
    }

    // No adjacent chunks exist in this cache. An out-of-region lookup fails the test.
    private static WorldGenRegion region(GameTestHelper test, ProtoChunk chunk) {
        var center = chunk.getPos();
        var holder = new GenerationChunkHolder(center) {
            @Override public int getTicketLevel() { return 33; }
            @Override public int getQueueLevel() { return 0; }
            @Override public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) { return chunk; }
        };
        var cache = StaticCache2D.<GenerationChunkHolder>create(center.x, center.z, 0, (x, z) -> holder);
        return new WorldGenRegion(test.getLevel(), cache,
                ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES), chunk);
    }

    @GameTest(template = "den_site", batch = "trail_cave")
    public static void walkBothWays(GameTestHelper test) {
        for (var cap : new Block[]{GRASS_BLOCK, SAND, SNOW_BLOCK}) {
            var chunk = fixture(test, cap);
            var pos = chunk.getPos();
            var plan = TrailCave.survey(chunk, net.minecraft.world.level.levelgen.RandomSupport
                    .mixStafford13(test.getLevel().getSeed() ^ pos.toLong()),
                    test.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS));
            test.assertTrue(plan != null && !plan.connected, "dry fallback " + cap);
            var site = plan.site;
            test.assertTrue(TrailCave.place(region(test, chunk), chunk), "decoration " + cap);
            var marker = site.at(3, 3, 0);
            test.assertTrue(chunk.getBlockState(marker.above()).is(COBBLESTONE)
                    && chunk.getBlockState(marker.above(2)).is(COBBLESTONE)
                    && chunk.getBlockState(marker.above(3)).is(ANDESITE), "cairn");
            var path = new ArrayList<BlockPos>();
            for (int x = 2; x <= 11; ++x) path.add(site.at(x, 5, Math.max(0, x - 3)));
            for (int z = 6; z <= 10; ++z) path.add(site.at(11, z, Math.min(z + 3, 12)));
            for (int x = 10; x >= 3; --x) path.add(site.at(x, 10, 23 - x));
            path.add(site.at(2, 10, 20));
            for (int i = 0; i < path.size(); ++i) {
                var p = path.get(i);
                if (i > 0) {
                    var last = path.get(i - 1);
                    test.assertTrue(Math.abs(last.getY() - p.getY()) <= 1
                            && last.atY(p.getY()).distManhattan(p) == 1, "broken step " + p);
                }
                test.assertTrue(chunk.getBlockState(p).isCollisionShapeFullBlock(chunk, p)
                        && chunk.getBlockState(p.above()).isAir() && chunk.getBlockState(p.above(2)).isAir()
                        && chunk.getBlockState(p.above(3)).isAir(), "blocked " + p);
            }
            chunk.setPersistedStatus(ChunkStatus.FEATURES);
            test.assertTrue(!TrailCave.place(region(test, chunk), chunk), "redecorated old terrain");
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "trail_cave")
    public static void prefersExistingGallery(GameTestHelper test) {
        var chunk = fixture(test, GRASS_BLOCK);
        var site = new TrailCave.Site(chunk.getPos(), 70, 1, 0);
        for (int z = 12; z <= 14; ++z)
            for (int h = 1; h <= 3; ++h) chunk.setBlockState(site.at(8, z, 15).above(h), CAVE_AIR.defaultBlockState(), false);
        var plan = TrailCave.survey(chunk, 0,
                test.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.FOREST));
        test.assertTrue(plan != null && plan.connected && plan.site.turn() == 1, "missed dry side cave");
        test.assertTrue(!plan.changes.containsKey(site.at(3, 10, 19)), "dug past connection");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "trail_cave")
    public static void mirrorOnlyInWarmWoods(GameTestHelper test) {
        var biomes = test.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var forest = biomes.getHolderOrThrow(Biomes.FOREST);
        var chunk = fixture(test, GRASS_BLOCK);
        var plain = TrailCave.survey(chunk, 0, forest);
        test.assertTrue(plain != null && plain.site.turn() == 0
                && plain.changes.containsKey(plain.site.at(13, 10, 11)), "keep and widen bend");
        for (int turn = 0; turn < 4; ++turn) for (int offset = -1; offset <= 1; ++offset) {
            var site = new TrailCave.Site(chunk.getPos(), 70, turn, offset);
            chunk.setBlockState(site.at(7, 10, 16), IRON_ORE.defaultBlockState(), false);
        }
        for (var key : java.util.List.of(Biomes.DESERT, Biomes.SNOWY_TAIGA, Biomes.SNOWY_PLAINS))
            test.assertTrue(TrailCave.survey(chunk, 0, biomes.getHolderOrThrow(key)) == null, "extra turn " + key);
        var mirrored = TrailCave.survey(chunk, 0, forest);
        test.assertTrue(mirrored != null && mirrored.site.turn() >= 4, "no mirror fallback");
        for (var p : mirrored.changes.keySet())
            test.assertTrue(new ChunkPos(p).equals(chunk.getPos()) && !chunk.getBlockState(p).is(IRON_ORE),
                    "escaped chunk or erased ore");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "trail_cave")
    public static void vetoBeforeExcavation(GameTestHelper test) {
        var chunk = fixture(test, GRASS_BLOCK);
        var site = new TrailCave.Site(chunk.getPos(), 70, 0, 0);
        for (var hazard : new Block[]{WATER, LAVA, CHEST, OAK_PLANKS, IRON_ORE}) {
            var p = site.at(4, 11, 18);
            chunk.setBlockState(p, hazard.defaultBlockState(), false);
            test.assertTrue(!new TrailCave(chunk, site).trace() && chunk.getBlockState(p).is(hazard)
                    && chunk.getBlockState(site.at(6, 4, 1)).is(GRASS_BLOCK)
                    && chunk.getBlockState(site.at(3, 3, -1)).isAir(), "unsafe cut " + hazard);
        }
        chunk.setBlockState(site.at(4, 11, 18), STONE.defaultBlockState(), false);
        chunk.setBlockState(site.at(3, 2, -1), WATER.defaultBlockState(), false);
        test.assertTrue(!new TrailCave(chunk, site).trace(), "water next to marker");
        var structure = test.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE).iterator().next();
        chunk.addReferenceForStructure(structure, chunk.getPos().toLong());
        test.assertTrue(!TrailCave.fresh(chunk), "structure reference ignored");
        test.succeed();
    }
}
