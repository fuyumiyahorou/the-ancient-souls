package dev.theancientsouls.abyss;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/** Shared address of an Abyss city. Matches the grid persisted by 0.45.0. */
public final class AbyssSite {
    public static final int SPACING = 512;

    private AbyssSite() {}

    private static int cell(int coordinate) {
        return Math.floorDiv(coordinate + SPACING / 2, SPACING);
    }

    public static long region(BlockPos pos) {
        return ChunkPos.asLong(cell(pos.getX()), cell(pos.getZ()));
    }

    public static BlockPos center(BlockPos pos) {
        return new BlockPos(cell(pos.getX()) * SPACING + 8, 80, cell(pos.getZ()) * SPACING + 8);
    }

    public static boolean same(BlockPos a, BlockPos b) {
        return region(a) == region(b);
    }
}
