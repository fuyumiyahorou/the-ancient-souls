package dev.theancientsouls.delve;

import net.minecraft.core.BlockPos;

/** Frozen at structure start. Floor centers are feet positions, nodes are floor blocks. */
public record DelveSite(BlockPos center, int stage, long seed) {
    public DelveSite {
        center = center.immutable();
        if (stage < 1 || stage > 3) throw new IllegalArgumentException("Invalid delve stage " + stage);
    }

    public BlockPos floor(int rank) {
        if (rank < 1 || rank > stage) throw new IllegalArgumentException("No delve floor " + rank);
        return center.below(8 * (rank - 1));
    }

    public BlockPos node(int rank, int wing) {
        var at = floor(rank).below();
        return switch (wing) {
            case 0 -> at.offset(24, 0, -24);
            case 1 -> at.offset(24, 0, 24);
            case 2 -> at.offset(-24, 0, 24);
            case 3 -> at;
            default -> throw new IllegalArgumentException("Invalid delve wing " + wing);
        };
    }
}
