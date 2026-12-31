package dev.theancientsouls.end.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Saved only at structure start. The ground stair is outside all vanilla template boxes. */
record PalaceSite(BlockPos center,int kind,int stage,long seed,int side,int base) {
    static final int CITY=0,PALACE=1,PORT=2,RUIN=3;
    static final int TOWER=34;

    PalaceSite {
        center=center.immutable();
        if (kind<CITY || kind>RUIN || stage<0 || stage>5 || side<0 || side>3
                || kind==PALACE && (stage<2 || base>center.getY()-8 || center.getY()-base>240))
            throw new IllegalArgumentException("Invalid End district");
    }

    int radius() { return kind==PALACE?42:kind==CITY?11:21; }
    Direction approach() { return Direction.from2DDataValue(side); }
    BlockPos stair() { return center.relative(approach(),TOWER).atY(base); }

    BoundingBox bounds() {
        int r=radius();
        return BoundingBox.fromCorners(center.atY(base-6).offset(-r,0,-r),
                center.offset(r,kind==PALACE?22:15,r));
    }

    CompoundTag write(CompoundTag tag) {
        tag.putInt("Plan",1);
        tag.putLong("Center",center.asLong());
        tag.putLong("Seed",seed);
        tag.putInt("Stage",stage);
        tag.putInt("District",kind);
        tag.putInt("Side",side);
        tag.putInt("Base",base);
        return tag;
    }

    static PalaceSite read(CompoundTag tag) {
        if (tag==null || tag.getInt("Plan")!=1 || !tag.contains("Center",Tag.TAG_LONG)
                || !tag.contains("Seed",Tag.TAG_LONG) || !tag.contains("Stage",Tag.TAG_INT)
                || !tag.contains("District",Tag.TAG_INT) || !tag.contains("Side",Tag.TAG_INT)
                || !tag.contains("Base",Tag.TAG_INT)) return null;
        try {
            return new PalaceSite(BlockPos.of(tag.getLong("Center")),tag.getInt("District"),tag.getInt("Stage"),
                    tag.getLong("Seed"),tag.getInt("Side"),tag.getInt("Base"));
        } catch (IllegalArgumentException malformed) { return null; }
    }
}
