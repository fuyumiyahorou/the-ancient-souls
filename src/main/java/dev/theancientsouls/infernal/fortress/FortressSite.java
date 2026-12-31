package dev.theancientsouls.infernal.fortress;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** The centre is the marshal's landing pad at feet height. No live difficulty reads in decoration. */
record FortressSite(BlockPos center,int stage,long seed) {
    static final int SPAN=40;

    FortressSite {
        center=center.immutable();
        if (stage<2 || stage>5) throw new IllegalArgumentException("Bad fortress stage");
    }

    BoundingBox bounds() {
        return BoundingBox.fromCorners(center.offset(-SPAN,-12,-SPAN),center.offset(SPAN,21,SPAN));
    }

    CompoundTag write(CompoundTag tag) {
        tag.putLong("Court",center.asLong());
        tag.putInt("Stage",stage);
        tag.putInt("Plan",1);
        tag.putLong("LayoutSeed",seed);
        return tag;
    }

    static FortressSite read(CompoundTag tag) {
        if (tag==null || tag.getInt("Plan")!=1 || !tag.contains("Court",Tag.TAG_LONG)
                || !tag.contains("LayoutSeed",Tag.TAG_LONG)) return null;
        int stage=tag.getInt("Stage");
        return stage<2 || stage>5?null:new FortressSite(BlockPos.of(tag.getLong("Court")),stage,tag.getLong("LayoutSeed"));
    }
}
