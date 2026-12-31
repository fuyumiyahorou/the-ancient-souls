package dev.theancientsouls.travel;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Pick an open village courtyard without loading or touching a neighbouring chunk. */
final class VillagePlot {
    record Site(BlockPos stone, BlockPos landing) {}

    private VillagePlot() {}

    private static boolean inside(LevelChunk chunk, BlockPos pos) {
        return pos.getX() >> 4 == chunk.getPos().x && pos.getZ() >> 4 == chunk.getPos().z;
    }

    private static boolean clearFoot(BlockState state) {
        return state.isAir() || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)
            || state.is(Blocks.SNOW) && state.getValue(SnowLayerBlock.LAYERS) == 1;
    }

    private static boolean earth(BlockState state) {
        return state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.GRASS_BLOCK)
            || state.is(Blocks.PODZOL) || state.is(Blocks.ROOTED_DIRT)
            || state.is(Blocks.SAND) || state.is(Blocks.RED_SAND) || state.is(Blocks.GRAVEL)
            || state.is(Blocks.STONE) || state.is(Blocks.ANDESITE) || state.is(Blocks.DIORITE)
            || state.is(Blocks.GRANITE) || state.is(Blocks.SNOW_BLOCK);
    }

    private static boolean floor(BlockState state, BlockState below) {
        if (!earth(below)) return false;
        if (state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE))
            return below.is(Blocks.SAND) || below.is(Blocks.RED_SAND);
        return earth(state) || state.is(Blocks.DIRT_PATH);
    }

    static boolean space(ServerLevel level, LevelChunk chunk, BlockPos feet, int overhead) {
        if (!inside(chunk, feet) || feet.getY() < level.getMinBuildHeight() + 2
                || feet.getY() + overhead >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(feet)) return false;
        var ground = feet.below();
        BlockState top = chunk.getBlockState(ground), base = chunk.getBlockState(ground.below());
        if (top.hasBlockEntity() || !top.getFluidState().isEmpty() || !floor(top, base)
                || !top.is(Blocks.DIRT_PATH) && !top.isFaceSturdy(chunk, ground, Direction.UP)) return false;
        if (!clearFoot(chunk.getBlockState(feet))) return false;
        for (int i = 1; i <= overhead; i++) if (!chunk.getBlockState(feet.above(i)).isAir()) return false;
        // A roof or a canopy above the apparent path is never an outdoor landing.
        int localX = feet.getX() & 15, localZ = feet.getZ() & 15;
        return chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ) <= feet.getY();
    }

    private static boolean dangerous(BlockState state) {
        return !state.getFluidState().isEmpty() || state.hasBlockEntity()
            || state.is(Blocks.FARMLAND) || state.is(BlockTags.CROPS)
            || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.MAGMA_BLOCK)
            || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
            || state.is(Blocks.CACTUS) || state.is(Blocks.TNT)
            || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.FIRE)
            || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.WITHER_ROSE)
            || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
            || state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS)
            || state.is(BlockTags.BEDS);
    }

    private static int courtyardPenalty(LevelChunk chunk, BlockPos feet) {
        int penalty = 0;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            var column = feet.offset(dx, 0, dz);
            if (!inside(chunk, column)) continue;
            int distance = Math.max(Math.abs(dx), Math.abs(dz));
            for (int dy = -1; dy <= 3; dy++) {
                BlockState state = chunk.getBlockState(column.above(dy));
                if (dangerous(state)) {
                    if (distance <= 1 || distance <= 2 && state.is(BlockTags.DOORS)) return -1;
                    penalty += distance == 2 ? 5 : 2;
                } else if (distance == 1 && dy == 0 && !clearFoot(state)) {
                    // A tight, open street can still work, but an empty plaza wins ties.
                    penalty += 4;
                }
            }
        }
        return penalty;
    }

    private static boolean outward(LevelChunk chunk, BlockPos pos) {
        if (!inside(chunk, pos) || !clearFoot(chunk.getBlockState(pos))
                || !chunk.getBlockState(pos.above()).isAir()) return false;
        var ground = pos.below();
        var state = chunk.getBlockState(ground);
        if (!dangerous(state) && (state.is(Blocks.DIRT_PATH)
                || state.isFaceSturdy(chunk, ground, Direction.UP))) return true;
        // A one-block descent is still a usable approach from the landing square.
        var lower = ground.below();
        return state.isAir() && !dangerous(chunk.getBlockState(lower))
            && chunk.getBlockState(lower).isFaceSturdy(chunk, lower, Direction.UP);
    }

    private static int roadScore(LevelChunk chunk, BlockPos feet) {
        int score = 0;
        var ground = chunk.getBlockState(feet.below());
        if (ground.is(Blocks.DIRT_PATH) || ground.is(Blocks.GRAVEL)) score += 4;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            var near = chunk.getBlockState(feet.relative(direction).below());
            if (near.is(Blocks.DIRT_PATH) || near.is(Blocks.GRAVEL)
                    || near.is(Blocks.SANDSTONE) || near.is(Blocks.SMOOTH_SANDSTONE)) score++;
        }
        return score;
    }

    @Nullable
    static Site find(ServerLevel level, LevelChunk chunk, BlockPos center) {
        Site chosen = null;
        long best = Long.MAX_VALUE;
        var origin = chunk.getPos();
        for (int localX = 2; localX <= 13; localX++) for (int localZ = 2; localZ <= 13; localZ++) {
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ);
            var surface = origin.getBlockAt(localX, top, localZ);
            int y = clearFoot(chunk.getBlockState(surface)) ? top : top + 1;
            // The first jigsaw piece may be far above or below the actual village street.
            // Outside the normal elevation band require an adjacent village path.
            var stone = origin.getBlockAt(localX, y, localZ);
            if (Math.abs(y-center.getY()) > 24) continue;
            if (!space(level, chunk, stone, 3)) continue;
            // Keep the stone itself off paths, use a single paved step on a path if necessary.
            if (chunk.getBlockState(stone.below()).is(Blocks.DIRT_PATH)) continue;
            int penalty = courtyardPenalty(chunk, stone);
            if (penalty < 0) continue;
            BlockPos landing = null;
            int bestLanding = Integer.MIN_VALUE;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                var at = stone.relative(direction);
                if (!space(level, chunk, at, 2)) continue;
                if ((y > center.getY()+4 || y < center.getY()-8)
                        && !chunk.getBlockState(at.below()).is(Blocks.DIRT_PATH)) continue;
                if (!outward(chunk, at.relative(direction))
                        && !outward(chunk, at.relative(direction.getClockWise()))
                        && !outward(chunk, at.relative(direction.getCounterClockWise()))) continue;
                int value = roadScore(chunk, at);
                if (chunk.getBlockState(at.below()).is(Blocks.DIRT_PATH)) value -= 6;
                if (value > bestLanding) { bestLanding = value; landing = at; }
            }
            if (landing == null) continue;
            long dx = (long)stone.getX() - center.getX(), dz = (long)stone.getZ() - center.getZ();
            long distance = dx * dx + dz * dz;
            long rank = distance * 4 + Math.abs((long)y - center.getY()) * 10L
                - roadScore(chunk, stone) * 12L - bestLanding * 5L + penalty * 8L;
            if (rank < best) { best = rank; chosen = new Site(stone, landing); }
        }
        return chosen;
    }
}
