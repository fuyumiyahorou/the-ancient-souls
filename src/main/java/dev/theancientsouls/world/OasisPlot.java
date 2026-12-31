package dev.theancientsouls.world;

import dev.theancientsouls.materials.Materials;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** An eleven-wide, dry and supported shelf for a sealed pool, read from one existing chunk. */
final class OasisPlot {
    private static final int RADIUS = 5, WIDTH = 11;

    record Site(BlockPos spring, int[] heights) {
        Site { heights = heights.clone(); }
        @Override public int[] heights() { return heights.clone(); }
        int ground(int dx, int dz) {
            if (Math.abs(dx) > RADIUS || Math.abs(dz) > RADIUS)
                throw new IllegalArgumentException("outside oasis footprint");
            return heights[(dz + RADIUS) * WIDTH + dx + RADIUS];
        }
    }

    private OasisPlot() {}

    private static boolean surface(BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty()
            && (state.is(Blocks.SAND) || state.is(Blocks.RED_SAND)
                || state.is(Blocks.GRAVEL) || state.is(Blocks.STONE)
                || state.is(BlockTags.BADLANDS_TERRACOTTA));
    }

    private static boolean support(BlockState state) {
        return surface(state) || !state.hasBlockEntity() && state.getFluidState().isEmpty()
            && (state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE));
    }

    private static boolean smallCover(BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty()
            && (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.DEAD_BUSH) || state.is(Materials.DRY_BRANCHES.get()));
    }

    private static int surfaceY(ChunkAccess chunk, int x, int z) {
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        var at = chunk.getPos().getBlockAt(x, y, z);
        if (smallCover(chunk.getBlockState(at))) {
            y--;
            at = at.below();
        }
        return surface(chunk.getBlockState(at)) ? y : Integer.MIN_VALUE;
    }

    private static int fit(ChunkAccess chunk, int x, int z, int springY, int[] heights, int[] surfaceHeights) {
        if (springY - 3 < chunk.getMinBuildHeight()
                || springY + 8 >= chunk.getMaxBuildHeight()) return -1;
        int cost = 0;
        var cursor = new BlockPos.MutableBlockPos();
        for (int dz = -RADIUS; dz <= RADIUS; dz++) for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            int localX = x + dx, localZ = z + dz;
            int y = surfaceHeights[localX + (localZ << 4)];
            int ring = Math.max(Math.abs(dx), Math.abs(dz));
            int low = ring <= 3 ? 0 : -1, high = ring <= 3 ? 2 : 3;
            if (y == Integer.MIN_VALUE || y - springY < low || y - springY > high) return -1;
            heights[(dz + RADIUS) * WIDTH + dx + RADIUS] = y;
            int worldX = chunk.getPos().getMinBlockX() + localX;
            int worldZ = chunk.getPos().getMinBlockZ() + localZ;
            // The banks can move sand by a block, but a pool must have a solid,
            // natural basin down through the two layers below its water source.
            int bottom = ring <= 3 ? springY - 3 : ring == 4 ? Math.min(y - 2, springY - 1) : y - 2;
            for (int below = y; below >= bottom; below--)
                if (!support(chunk.getBlockState(cursor.set(worldX, below, worldZ)))) return -1;
            // WORLD_SURFACE already excluded overhead blocks other than the one permitted plant.
            cost += Math.abs(y - (springY + 1)) * (ring <= 3 ? 3 : 1);
        }
        return cost;
    }

    @Nullable
    static Site find(ChunkAccess chunk) {
        if (chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(start -> start.isValid())) return null;
        int[] surfaceHeights = new int[256];
        for (int z = 1; z <= 14; z++) for (int x = 1; x <= 14; x++)
            surfaceHeights[x + (z << 4)] = surfaceY(chunk, x, z);
        Site best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) {
            int ground = surfaceHeights[x + (z << 4)];
            if (ground == Integer.MIN_VALUE) continue;
            // A flat patch has its original surface one block above the pool water.
            for (int springY : new int[]{ground - 1, ground, ground - 2}) {
                int[] heights = new int[WIDTH * WIDTH];
                int cost = fit(chunk, x, z, springY, heights, surfaceHeights);
                if (cost < 0) continue;
                int rank = cost * 4 + Math.abs(x - 8) + Math.abs(z - 8)
                    + Math.abs(ground - 1 - springY) * 5;
                if (rank < bestCost) {
                    bestCost = rank;
                    best = new Site(chunk.getPos().getBlockAt(x, springY, z), heights);
                }
            }
        }
        return best;
    }
}
