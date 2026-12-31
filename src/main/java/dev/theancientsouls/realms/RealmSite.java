package dev.theancientsouls.realms;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Geometry and unlock stage are frozen with the structure start. Center and entrance are feet positions. */
public record RealmSite(BlockPos center, int kind, int stage, long seed, BlockPos entrance) {
    public RealmSite {
        if (kind < 1 || kind > 3 || stage < kind || stage > 3)
            throw new IllegalArgumentException("Invalid realm " + kind + " for stage " + stage);
        center = center.immutable();
        entrance = entrance.immutable();
    }

    public ResourceKey<Level> dimension() {
        return switch (kind) {
            case 1 -> Level.OVERWORLD;
            case 2 -> Level.NETHER;
            default -> Level.END;
        };
    }

    public int variant() { return (int)(seed & 1L); }

    /** Lodestones are level with the floor, below the fighting space. */
    public BlockPos node(int wing) {
        return switch (wing) {
            case 0 -> center.offset(16, -1, -16);
            case 1 -> center.offset(16, -1, 16);
            case 2 -> center.offset(-16, -1, 16);
            case 3 -> center.below();
            default -> throw new IllegalArgumentException("Unknown realm wing " + wing);
        };
    }
}
