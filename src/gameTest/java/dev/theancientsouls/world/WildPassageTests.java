package dev.theancientsouls.world;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.world.WildPassage.Kind.*;
import static net.minecraft.world.level.block.Blocks.*;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WildPassageTests {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static WildPassage.Site hill(GameTestHelper test, Block material, int rotation) {
        ServerLevel level = test.getLevel();
        var middle = test.absolutePos(new BlockPos(16, 6, 16));
        var site = new WildPassage.Site(level.getChunkAt(middle).getPos(), middle.getY(), rotation);
        for (int x = 1; x <= 14; x++) for (int z = 4; z <= 14; z++) {
            int height = x >= 5 && x <= 10 ? 6 : 4;
            for (int dy = -1; dy <= 8; dy++)
                level.setBlock(site.at(x, z, dy), (dy <= height ? material : AIR).defaultBlockState(), QUIET);
        }
        return site;
    }

    private static boolean carve(GameTestHelper test, WildPassage.Site site, WildPassage.Kind kind) {
        var level = test.getLevel();
        return WildPassage.build(level, level.getChunkAt(site.at(7, 7, 0)), site, kind);
    }

    private static void walk(GameTestHelper test, WildPassage.Site site, int z) {
        var level = test.getLevel();
        int last = 4;
        for (int x = 1; x <= 14; x++) {
            int y = WildPassage.tread(x);
            var floor = site.at(x, z, y);
            test.assertTrue(Math.abs(y - last) <= 1 && level.getBlockState(floor).isCollisionShapeFullBlock(level, floor)
                    && level.isEmptyBlock(floor.above()) && level.isEmptyBlock(floor.above(2))
                    && level.isEmptyBlock(floor.above(3)), "blocked step at " + floor);
            last = y;
        }
        test.assertTrue(last == 4, "far exit below the outer bank");
    }

    @GameTest(template = "den_site", batch = "wild_rivers")
    public static void twoSpringsArchAndCamp(GameTestHelper test) {
        var level = test.getLevel();
        for (var kind : List.of(RIVER, GLACIER)) {
            var site = hill(test, STONE, kind == RIVER ? 0 : 3);
            test.assertTrue(carve(test, site, kind), "natural valley refused " + kind);
            walk(test, site, 7);
            for (int x = 2; x <= 13; x++) {
                var water = site.at(x, 5, 0);
                test.assertTrue(level.getBlockState(water).is(WATER) && level.getFluidState(water).isSource()
                        && level.getBlockState(water.below()).is(kind == RIVER ? CLAY : PACKED_ICE)
                        && level.isEmptyBlock(water.above(2)), "disconnected spring " + x);
                if (x == 2 || x == 13) test.assertTrue(level.isEmptyBlock(water.above(7)), "closed river mouth");
                if (x >= 5 && x <= 10) test.assertTrue(level.getBlockState(water.above(4)).is(STONE), "missing arch");
            }
            for (int x = 5; x <= 10; x++) for (int z = 9; z <= 14; z++) {
                var floor = site.at(x, z, 4);
                test.assertTrue(level.getBlockState(floor).is(kind == RIVER ? GRASS_BLOCK : SNOW_BLOCK)
                        && level.isEmptyBlock(floor.above()) && level.isEmptyBlock(floor.above(3)), "uneven camp");
            }
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "wild_rifts")
    public static void riftShoreAndShelter(GameTestHelper test) {
        var level = test.getLevel();
        var site = hill(test, NETHERRACK, 1);
        var chunk = level.getChunkAt(site.at(7, 7, 0));
        test.assertTrue(carve(test, site, RIFT), "rift refused");
        walk(test, site, 7);
        walk(test, site, 9);
        var hot = site.at(7, 7, 1);
        var cool = site.at(7, 9, 1);
        test.assertTrue(level.getBlockState(site.at(7, 6, 0)).is(LAVA)
                && level.getBlockState(site.at(7, 8, 1)).is(NETHERRACK)
                && Climate.shelteredBasalt(chunk, cool) && !Climate.shelteredBasalt(chunk, hot),
                "lava shore or insulated tunnel missing");
        level.setBlock(cool.above(3), AIR.defaultBlockState(), QUIET);
        test.assertTrue(!Climate.shelteredBasalt(chunk, cool), "cooling persisted without the roof");
        // A small lateral offset must keep even the outer mine lane in the same chunk.
        var bench = hill(test, NETHERRACK, 1);
        var shifted = new WildPassage.Site(bench.chunk(), bench.y() - 1, 1, 3);
        for (int x = 1; x <= 14; x++) for (int z = 7; z <= 13; z++)
            level.setBlock(bench.at(x, z, -2), NETHERRACK.defaultBlockState(), QUIET);
        test.assertTrue(!carve(test, new WildPassage.Site(bench.chunk(), shifted.y(), 1, 4), RIFT)
                && carve(test, shifted, RIFT), "offset ledge bounds");
        walk(test, shifted, 7);
        walk(test, shifted, 9);
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "wild_islands")
    public static void islandShellAndRefusals(GameTestHelper test) {
        var level = test.getLevel();
        var site = hill(test, END_STONE, 2);
        var outside = site.at(15, 7, 4);
        level.setBlock(outside, OBSIDIAN.defaultBlockState(), QUIET);
        var untouched = site.at(1, 7, 4);
        for (var block : List.of(CHEST, DIAMOND_ORE, WATER, AIR)) {
            var gap = site.at(12, 8, -1);
            level.setBlock(gap, block.defaultBlockState(), QUIET);
            test.assertTrue(!carve(test, site, ISLAND) && level.getBlockState(gap).is(block)
                    && level.getBlockState(site.at(6, 7, 1)).is(END_STONE), "partial excavation near " + block);
            level.setBlock(gap, END_STONE.defaultBlockState(), QUIET);
        }
        var wrong = new WildPassage.Site(new net.minecraft.world.level.ChunkPos(site.chunk().x + 1, site.chunk().z),
                site.y(), site.turn());
        test.assertTrue(!WildPassage.build(level, level.getChunkAt(untouched), wrong, ISLAND), "cross-chunk excavation");
        test.assertTrue(carve(test, site, ISLAND) && !carve(test, site, ISLAND), "island traversal or replay");
        walk(test, site, 7);
        test.assertTrue(level.getBlockState(site.at(6, 7, 4)).is(END_STONE)
                && level.getBlockState(site.at(6, 7, -1)).is(END_STONE)
                && level.getBlockState(outside).is(OBSIDIAN), "island roof, shell or edge breached");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "wild_gate")
    public static void onlyDecorateNewHabitat(GameTestHelper test) {
        var level = test.getLevel();
        var access = level.registryAccess();
        var id = ResourceLocation.fromNamespaceAndPath(MOD_ID, "wild_passage");
        var raw = access.registryOrThrow(Registries.CONFIGURED_FEATURE).get(id);
        var placed = access.registryOrThrow(Registries.PLACED_FEATURE).get(id);
        test.assertTrue(raw != null && raw.feature() instanceof WildPassage && placed != null
                && !raw.place(level, level.getChunkSource().getGenerator(), RandomSource.create(33),
                        test.absolutePos(BlockPos.ZERO)), "missing feature or modified live terrain");
        int step = GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
        for (var key : List.of(Biomes.JAGGED_PEAKS, Biomes.BASALT_DELTAS, Biomes.END_HIGHLANDS,
                Biomes.PLAINS, Biomes.THE_END, Biomes.DEEP_OCEAN)) {
            var features = access.registryOrThrow(Registries.BIOME).getOrThrow(key).getGenerationSettings().features();
            boolean present = step < features.size() && features.get(step).stream().anyMatch(h -> h.value() == placed);
            test.assertTrue(present == (key == Biomes.JAGGED_PEAKS || key == Biomes.BASALT_DELTAS
                    || key == Biomes.END_HIGHLANDS), "wrong passage habitat " + key);
        }
        test.succeed();
    }
}
