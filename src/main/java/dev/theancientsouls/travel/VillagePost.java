package dev.theancientsouls.travel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** A village waystone and optional local-material lamp post, confined to its ready start chunk. */
final class VillagePost {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record Palette(Block foundation, Block post) {}

    private VillagePost() {}

    private static boolean inside(LevelChunk chunk, BlockPos pos) {
        int x = pos.getX() & 15, z = pos.getZ() & 15;
        return chunk.getPos().x == (pos.getX() >> 4) && chunk.getPos().z == (pos.getZ() >> 4)
            && x >= 1 && x <= 14 && z >= 1 && z <= 14;
    }

    private static boolean ready(LevelChunk chunk, ServerLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
            && inside(chunk, pos);
    }

    private static boolean naturalGround(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT)
            || state.is(Blocks.PODZOL) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.SAND)
            || state.is(Blocks.RED_SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.SNOW_BLOCK);
    }

    private static boolean safeSite(ServerLevel level, LevelChunk chunk, BlockPos feet, int overhead) {
        return ready(chunk, level, feet) && VillagePlot.space(level, chunk, feet, overhead);
    }

    private static Palette palette(LevelChunk chunk, BlockPos pos) {
        String biome = chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()),
            QuartPos.fromBlock(pos.getZ())).unwrapKey().map(key -> key.location().getPath()).orElse("");
        if (biome.contains("desert")) return new Palette(Blocks.SANDSTONE, Blocks.SANDSTONE_WALL);
        if (biome.contains("savanna")) return new Palette(Blocks.COBBLESTONE, Blocks.ACACIA_FENCE);
        if (biome.contains("taiga") || biome.contains("snow") || biome.contains("frozen") || biome.equals("frostwood"))
            return new Palette(Blocks.COBBLESTONE, Blocks.SPRUCE_FENCE);
        return new Palette(Blocks.COBBLESTONE, Blocks.OAK_FENCE);
    }

    private static Direction toward(BlockPos stone, BlockPos landing) {
        int dx = landing.getX() - stone.getX();
        int dz = landing.getZ() - stone.getZ();
        if (dx == 1 && dz == 0) return Direction.EAST;
        if (dx == -1 && dz == 0) return Direction.WEST;
        if (dx == 0 && dz == 1) return Direction.SOUTH;
        if (dx == 0 && dz == -1) return Direction.NORTH;
        return null;
    }

    /** Returns false only when the stone and its landing can no longer be placed safely. */
    static boolean place(ServerLevel level, LevelChunk chunk, VillagePlot.Site site) {
        if (site == null) return false;
        BlockPos stone = site.stone(), landing = site.landing();
        Direction toLanding = toward(stone, landing);
        if (toLanding == null || stone.getY() != landing.getY()) return false;
        if (!ready(chunk, level, stone) || chunk.getBlockState(stone).is(Travel.WAYSTONE.get())
                || chunk.getBlockState(stone.below()).is(Blocks.DIRT_PATH)
                || !safeSite(level, chunk, stone, 3) || !safeSite(level, chunk, landing, 2)) return false;
        if (!chunk.getBlockState(landing).isAir()
                && !level.setBlock(landing, Blocks.AIR.defaultBlockState(), QUIET)) return false;
        if (!chunk.getBlockState(landing).isAir()) return false;
        if (!level.setBlock(stone, Travel.WAYSTONE.get().defaultBlockState(), QUIET)) return false;

        Palette materials = palette(chunk, stone);
        // Dirt paths are 15/16 blocks high. Give the chosen arrival cell a level surface.
        if (chunk.getBlockState(landing.below()).is(Blocks.DIRT_PATH))
            level.setBlock(landing.below(), materials.foundation.defaultBlockState(), QUIET);
        BlockPos base = stone.below();
        if (naturalGround(chunk.getBlockState(base)))
            level.setBlock(base, materials.foundation.defaultBlockState(), QUIET);

        Direction behind = toLanding.getOpposite();
        if (lamp(level, chunk, stone.relative(behind), materials))
            shelter(level, chunk, stone, behind, materials);
        else if (!lamp(level, chunk, stone.relative(behind.getClockWise()), materials))
            lamp(level, chunk, stone.relative(behind.getCounterClockWise()), materials);
        return true;
    }

    // A three-bay backrest echoes the cyan beacon at wayfarer courts. Keep the
    // sides, village street, arrival square and air above the stone entirely free.
    private static void shelter(ServerLevel level,LevelChunk chunk,BlockPos stone,Direction behind,Palette p) {
        var center=stone.relative(behind);
        var side=behind.getClockWise();
        var left=center.relative(side);
        var right=center.relative(side.getOpposite());
        if (!ready(chunk,level,center.above(4)) || !chunk.getBlockState(center.above(3)).isAir()
                || !chunk.getBlockState(center.above(4)).isAir())return;
        for(var end:new BlockPos[]{left,right}) {
            if(!ready(chunk,level,end.above(4)) || !naturalGround(chunk.getBlockState(end.below()))
                    || !safeSite(level,chunk,end,4))return;
        }
        var slab=p.post==Blocks.SANDSTONE_WALL?Blocks.SANDSTONE_SLAB:
                p.post==Blocks.SPRUCE_FENCE?Blocks.SPRUCE_SLAB:
                p.post==Blocks.ACACIA_FENCE?Blocks.ACACIA_SLAB:Blocks.OAK_SLAB;
        for(var end:new BlockPos[]{left,right}) {
            level.setBlock(end.below(),p.foundation.defaultBlockState(),QUIET);
            level.setBlock(end,p.foundation.defaultBlockState(),QUIET);
            level.setBlock(end.above(),p.post.defaultBlockState(),QUIET);
            level.setBlock(end.above(2),p.post.defaultBlockState(),QUIET);
            level.setBlock(end.above(3),slab.defaultBlockState(),QUIET);
        }
        level.setBlock(center.above(3),Blocks.CYAN_GLAZED_TERRACOTTA.defaultBlockState(),QUIET);
        level.setBlock(center.above(4),slab.defaultBlockState(),QUIET);
    }

    private static boolean lamp(ServerLevel level, LevelChunk chunk, BlockPos foot, Palette materials) {
        BlockPos base = foot.below(), middle = foot.above(), top = foot.above(2);
        if (!ready(chunk, level, base) || !ready(chunk, level, top)
                || !naturalGround(chunk.getBlockState(base))
                || !VillagePlot.space(level, chunk, foot, 2)) return false;
        // Space rejects roofs and unstable floors; no lantern is fitted inside a house.
        level.setBlock(base, materials.foundation.defaultBlockState(), QUIET);
        level.setBlock(foot, materials.post.defaultBlockState(), QUIET);
        level.setBlock(middle, materials.post.defaultBlockState(), QUIET);
        level.setBlock(top, Blocks.LANTERN.defaultBlockState(), QUIET);
        return true;
    }
}
