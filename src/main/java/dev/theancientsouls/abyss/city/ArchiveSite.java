package dev.theancientsouls.abyss.city;

import dev.theancientsouls.abyss.gate.AbyssGates.Door;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

record ArchiveSite(BlockPos center,BlockPos anchor,Direction front,int hero,long seed) {
    ArchiveSite {
        center=center.immutable();
        anchor=anchor.immutable();
        if (hero<0 || hero>7 || front.getAxis()==Direction.Axis.Y)
            throw new IllegalArgumentException("Invalid archive");
    }

    Door door() { return new Door(anchor,front,hero); }
    BlockPos at(int x,int y,int z) {
        return center.relative(front.getCounterClockWise(),x).relative(front.getOpposite(),z).above(y);
    }
    BlockPos anvil() { return at(-15,0,0); }
    BlockPos rune(int index) { return at((index-1)*3,0,-17); }
    BlockPos entrance() { return at(0,8,22); }

    BoundingBox rooms() { return BoundingBox.fromCorners(at(-21,-1,-21),at(21,4,21)); }
    BoundingBox shaft() { return BoundingBox.fromCorners(at(-3,4,14),at(3,13,23)); }
    BoundingBox bounds() {
        return BoundingBox.encapsulatingBoxes(java.util.List.of(rooms(),shaft(),
                BoundingBox.fromCorners(anchor.offset(-3,-1,-3),anchor.offset(3,1,3)))).orElseThrow();
    }

    CompoundTag write(CompoundTag tag) {
        tag.putLong("Room",center.asLong());
        tag.putLong("Gate",anchor.asLong());
        tag.putInt("Facing",front.get2DDataValue());
        tag.putInt("Hero",hero);
        tag.putLong("History",seed);
        tag.putInt("Layout",1);
        return tag;
    }

    static ArchiveSite read(CompoundTag tag) {
        if (tag==null || tag.getInt("Layout")!=1 || !tag.contains("Room",Tag.TAG_LONG)
                || !tag.contains("Gate",Tag.TAG_LONG) || !tag.contains("History",Tag.TAG_LONG)
                || !tag.contains("Hero",Tag.TAG_INT) || !tag.contains("Facing",Tag.TAG_INT)) return null;
        int hero=tag.getInt("Hero"),side=tag.getInt("Facing");
        if (hero<0 || hero>7 || side<0 || side>3) return null;
        return new ArchiveSite(BlockPos.of(tag.getLong("Room")),BlockPos.of(tag.getLong("Gate")),
                Direction.from2DDataValue(side),hero,tag.getLong("History"));
    }
}
