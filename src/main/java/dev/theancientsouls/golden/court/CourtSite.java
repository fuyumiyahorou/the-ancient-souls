package dev.theancientsouls.golden.court;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Local +v points from the throne towards land. The origin and shore are feet positions. */
record CourtSite(BlockPos seat, Direction outward, int span, int rise, long seed) {
    static final int HALF_WIDTH=31, BACK=-18, GATE=44, MIN_SPAN=62, MAX_SPAN=110;
    CourtSite {
        seat=seat.immutable();
        if (outward.getAxis().isVertical() || span<MIN_SPAN || span>MAX_SPAN || rise < -4 || rise > 6)
            throw new IllegalArgumentException("Invalid Golden Court bridge");
    }

    BlockPos at(int u,int h,int v) {
        return seat.offset(outward.getStepZ()*u+outward.getStepX()*v,h,
                -outward.getStepX()*u+outward.getStepZ()*v);
    }

    int u(int x,int z) {
        return (x-seat.getX())*outward.getStepZ() - (z-seat.getZ())*outward.getStepX();
    }

    int v(int x,int z) {
        return (x-seat.getX())*outward.getStepX() + (z-seat.getZ())*outward.getStepZ();
    }

    int ramp(int v) {
        int steps = Math.max(0,Math.min(Math.abs(rise),Math.abs(rise)-(span-v)/2));
        return Integer.signum(rise)*steps;
    }

    BoundingBox bounds() {
        return BoundingBox.fromCorners(at(-HALF_WIDTH,-11,BACK),at(HALF_WIDTH,22,span));
    }

    CompoundTag write(CompoundTag tag) {
        tag.putLong("Seat",seat.asLong());
        tag.putInt("Direction",outward.get2DDataValue());
        tag.putInt("Span",span);
        tag.putInt("Rise",rise);
        tag.putLong("Layout",seed);
        return tag;
    }

    @Nullable static CourtSite read(CompoundTag tag) {
        if (!tag.contains("Seat",Tag.TAG_LONG) || !tag.contains("Direction",Tag.TAG_INT)
                || !tag.contains("Span",Tag.TAG_INT) || !tag.contains("Rise",Tag.TAG_INT)
                || !tag.contains("Layout",Tag.TAG_LONG)) return null;
        int direction=tag.getInt("Direction"),span=tag.getInt("Span"),rise=tag.getInt("Rise");
        if (direction<0 || direction>3 || span<MIN_SPAN || span>MAX_SPAN || rise < -4 || rise > 6) return null;
        return new CourtSite(BlockPos.of(tag.getLong("Seat")),Direction.from2DDataValue(direction),
                span,rise,tag.getLong("Layout"));
    }
}
