package dev.theancientsouls.world;

import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BasaltBridgeTests {
    private static final String BATCH = "basalt_bridges";
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "basalt_bridge");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyNewDeltaChunks(GameTestHelper test) {
        var level = test.getLevel();
        var access = level.registryAccess();
        var feature = access.registryOrThrow(Registries.PLACED_FEATURE).get(ID);
        var raw = access.registryOrThrow(Registries.CONFIGURED_FEATURE).get(ID);
        test.assertTrue(feature != null && raw != null && raw.feature() instanceof BasaltBridge,
                "basalt bridge registration");
        int step = GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
        for (var key : List.of(Biomes.BASALT_DELTAS, Biomes.NETHER_WASTES, Biomes.SOUL_SAND_VALLEY,
                Biomes.CRIMSON_FOREST, Biomes.WARPED_FOREST, Biomes.THE_END, Biomes.PLAINS)) {
            var steps = access.registryOrThrow(Registries.BIOME).getOrThrow(key).getGenerationSettings().features();
            boolean listed = step < steps.size() && steps.get(step).stream().anyMatch(h -> h.value() == feature);
            test.assertTrue(listed == key.equals(Biomes.BASALT_DELTAS), "wrong bridge biome " + key);
        }
        test.assertTrue(!raw.place(level, level.getChunkSource().getGenerator(), RandomSource.create(91),
                test.absolutePos(BlockPos.ZERO)), "retrofitted a live chunk");
        test.succeed();
    }

    private record Channel(ServerLevel level, LevelChunk chunk, BlockPos first, Direction axis, int length) {
        BlockPos at(int index, int side, int height) {
            return first.relative(axis,index).relative(axis.getClockWise(),side).above(height);
        }

        void put(int index, int side, int height, Block block) {
            level.setBlock(at(index,side,height), block.defaultBlockState(), FLAGS);
        }

        boolean build() {
            return BasaltBridge.build(level, chunk);
        }
    }

    private static Channel channel(GameTestHelper test, Direction axis, int length, int rise) {
        var level = test.getLevel();
        var middle = test.absolutePos(new BlockPos(16, 7, 16));
        var chunk = level.getChunkAt(middle);
        var first = chunk.getPos().getBlockAt(8, middle.getY(), 8).relative(axis, -length / 2);
        var site = new Channel(level, chunk, first, axis, length);
        for (int x = -2; x < length + 2; x++) for (int z = -1; z <= 1; z++) {
            boolean shore = x < 0 || x >= length;
            for (int dy = -1; dy <= 6; dy++) {
                Block block = Blocks.AIR;
                if (shore && z == 0 && dy <= rise) block = x < 0 ? Blocks.BLACKSTONE : Blocks.BASALT;
                if (!shore && dy == 0) block = Blocks.LAVA;
                if (!shore && dy == -1) block = Blocks.NETHERRACK;
                site.put(x,z,dy,block);
            }
        }
        return site;
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void raisedArchAndWalkableBanks(GameTestHelper test) {
        var site = channel(test, Direction.EAST, 8, 3);
        var old = site.level.getBiome(site.first).unwrapKey().orElseThrow();
        try {
            test.setBiome(Biomes.NETHER_WASTES);
            test.assertTrue(!site.build(), "crossed a channel outside the deltas");
            test.setBiome(Biomes.BASALT_DELTAS);
            site.put(-1,0,3,Blocks.AIR);
            site.put(-2,0,3,Blocks.AIR);
            test.assertTrue(site.build(), "valid asymmetric banks refused");
            for (int i = -1; i <= site.length; i++) {
                var deck = site.at(i,0,3);
                var state = site.level.getBlockState(deck);
                test.assertTrue(state.is(Blocks.BASALT), "missing crossing at " + deck);
                if (i > 0 && i < site.length - 1)
                    test.assertTrue(state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.X, "wrong rib direction");
                for (int dy = 1; dy <= 3; dy++) test.assertTrue(site.level.isEmptyBlock(deck.above(dy)), "blocked crossing");
            }
            for (int i = 0; i < site.length; i++) for (int z = -1; z <= 1; z++) {
                var pos = site.at(i,z,0);
                test.assertTrue(site.level.getBlockState(pos).is(Blocks.LAVA)
                        && site.level.getFluidState(pos).isSource(), "altered the lava");
            }
            test.assertTrue(site.level.getBlockState(site.at(0,0,1)).is(Blocks.BASALT)
                    && site.level.isEmptyBlock(site.at(3,0,1)) && site.level.isEmptyBlock(site.at(3,0,2))
                    && !site.build(), "lost the arch or decorated it twice");
        } finally {
            test.setBiome(old);
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void refusalsBeforeFirstWrite(GameTestHelper test) {
        var site = channel(test, Direction.SOUTH, 5, 1);
        var old = site.level.getBiome(site.first).unwrapKey().orElseThrow();
        try {
            test.setBiome(Biomes.BASALT_DELTAS);
            for (var blocked : List.of(site.at(4,0,1), site.at(4,0,3), site.at(6,0,4))) {
                for (var block : List.of(Blocks.CHEST, Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS,
                        Blocks.NETHER_BRICKS, Blocks.GLOWSTONE, Blocks.LAVA)) {
                    site.level.setBlock(blocked, block.defaultBlockState(), FLAGS);
                    test.assertTrue(!site.build() && site.level.getBlockState(blocked).is(block)
                            && site.level.isEmptyBlock(site.at(0,0,1)), "wrote through " + block + " at " + blocked);
                    site.level.setBlock(blocked, Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
            for (int index : new int[]{-2, -1, 5, 6}) {
                site.put(index,0,-1,Blocks.AIR);
                test.assertTrue(!site.build() && site.level.isEmptyBlock(site.at(0,0,1)), "floating bank " + index);
                site.put(index,0,-1,Blocks.BASALT);
            }
            site.level.setBlock(site.at(2,0,0), Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL,1), FLAGS);
            test.assertTrue(!site.build(), "bridged flowing lava");
            site.put(2,0,0,Blocks.LAVA);
            test.assertTrue(site.build() && site.level.getBlockState(site.at(2,0,1))
                    .getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Z, "north-south crossing missing after repair");
        } finally {
            test.setBiome(old);
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void edgeAndSpanLimits(GameTestHelper test) {
        var site = channel(test, Direction.EAST, 9, 1);
        var old = site.level.getBiome(site.first).unwrapKey().orElseThrow();
        try {
            test.setBiome(Biomes.BASALT_DELTAS);
            test.assertTrue(!site.build(), "spanned a wide lake");
            for (int i = 2; i <= 3; i++) for (int dy = -1; dy <= 1; dy++) site.put(i,0,dy,Blocks.BASALT);
            site.put(5,0,0,Blocks.AIR);
            test.assertTrue(!site.build(), "used a two-block puddle or a broken lava run");
            // The last source touches the chunk boundary. Never wrap its far landing to local x=0.
            for (int i = 4; i <= 11; i++) {
                site.put(i,0,0,Blocks.LAVA);
                site.put(i,0,1,Blocks.AIR);
            }
            int loaded = site.level.getChunkSource().getLoadedChunksCount();
            test.assertTrue(!site.build() && loaded == site.level.getChunkSource().getLoadedChunksCount(),
                    "edge crossing escaped into another chunk");
        } finally {
            test.setBiome(old);
        }
        test.succeed();
    }
}
