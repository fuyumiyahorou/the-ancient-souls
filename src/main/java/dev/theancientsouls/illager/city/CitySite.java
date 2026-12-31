package dev.theancientsouls.illager.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Gate grades, garrison tier and floor plan belong to the start, never to its decoration slices. */
record CitySite(BlockPos center,int kind,int stage,long seed,int grades) {
    static final int POST=0,CAMP=1,CITY=2;

    CitySite {
        center=center.immutable();
        if (kind<POST || kind>CITY || stage<kind || stage>5) throw new IllegalArgumentException("Invalid illager site");
    }

    static int radius(int kind) { return kind==CITY?50:kind==CAMP?26:16; }
    int radius() { return radius(kind); }
    int grade(Direction direction) { return (byte)(grades>>>(direction.get2DDataValue()*8)); }

    BoundingBox bounds() {
        int r=radius();
        return BoundingBox.fromCorners(center.offset(-r,-12,-r),center.offset(r,kind==CITY?19:13,r));
    }

    CompoundTag write(CompoundTag tag) {
        tag.putLong("Center",center.asLong());
        tag.putInt("Kind",kind);
        tag.putInt("Stage",stage);
        tag.putInt("Layout",1);
        tag.putLong("Seed",seed);
        tag.putInt("Grades",grades);
        return tag;
    }

    static CitySite read(CompoundTag tag) {
        if (tag==null || tag.getInt("Layout")!=1 || !tag.contains("Center",Tag.TAG_LONG)
                || !tag.contains("Kind",Tag.TAG_INT) || !tag.contains("Stage",Tag.TAG_INT)
                || !tag.contains("Seed",Tag.TAG_LONG) || !tag.contains("Grades",Tag.TAG_INT)) return null;
        int kind=tag.getInt("Kind"),stage=tag.getInt("Stage");
        if (kind<POST || kind>CITY || stage<kind || stage>5) return null;
        var site=new CitySite(BlockPos.of(tag.getLong("Center")),kind,stage,tag.getLong("Seed"),tag.getInt("Grades"));
        for (var d:Direction.Plane.HORIZONTAL) if (Math.abs(site.grade(d))>5) return null;
        return site;
    }
}
