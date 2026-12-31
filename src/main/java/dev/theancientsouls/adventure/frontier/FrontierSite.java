package dev.theancientsouls.adventure.frontier;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** The floor, layout and challenge tier are fixed when the start is created. */
public record FrontierSite(BlockPos center, int kind, int stage, long seed) {
    public static final int RADIUS = 14, HEIGHT = 20;
    static final int RAMP = 5, EDGE = RADIUS + RAMP, DEPTH = 12;

    public FrontierSite {
        center = center.immutable();
        if (kind < 0 || kind > 5 || stage < 0 || stage > 5) throw new IllegalArgumentException("Invalid frontier site");
    }

    public BoundingBox bounds() {
        return BoundingBox.fromCorners(center.offset(-EDGE, -DEPTH, -EDGE), center.offset(EDGE, HEIGHT, EDGE));
    }

    CompoundTag write(CompoundTag tag) {
        tag.putInt("Layout", 1);
        tag.putLong("Center", center.asLong());
        tag.putInt("Kind", kind);
        tag.putInt("Stage", stage);
        tag.putLong("Seed", seed);
        return tag;
    }

    @Nullable static FrontierSite read(@Nullable CompoundTag tag) {
        if (tag == null || tag.getInt("Layout") != 1 || !tag.contains("Center", Tag.TAG_LONG)
                || !tag.contains("Kind", Tag.TAG_INT) || !tag.contains("Stage", Tag.TAG_INT)
                || !tag.contains("Seed", Tag.TAG_LONG)) return null;
        int kind = tag.getInt("Kind"), stage = tag.getInt("Stage");
        if (kind < 0 || kind > 5 || stage < 0 || stage > 5) return null;
        return new FrontierSite(BlockPos.of(tag.getLong("Center")), kind, stage, tag.getLong("Seed"));
    }
}
