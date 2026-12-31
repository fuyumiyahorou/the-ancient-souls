package dev.theancientsouls.myth.west.sites;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

record WesternSite(BlockPos center,String id,int stage,long seed) {
    WesternSite {
        center=center.immutable();
        if (!WesternSites.guardian(id) || !WesternSites.open(id,stage)) throw new IllegalArgumentException("Invalid western site");
    }

    boolean buried() { return id.equals("minotaur") || id.equals("cyclops"); }
    boolean water() { return id.equals("kraken"); }
    int rise() { return buried()?16:0; }
    BoundingBox bounds() { return BoundingBox.fromCorners(center.offset(-29,-7,-29),center.offset(29,rise()+14,37)); }

    CompoundTag write(CompoundTag tag) {
        tag.putLong("Center",center.asLong());
        tag.putString("Guardian",id);
        tag.putInt("Stage",stage);
        tag.putLong("Seed",seed);
        tag.putInt("Layout",1);
        return tag;
    }

    static WesternSite read(CompoundTag tag) {
        if (tag==null || tag.getInt("Layout")!=1 || !tag.contains("Center",Tag.TAG_LONG)
                || !tag.contains("Seed",Tag.TAG_LONG)) return null;
        int stage=tag.getInt("Stage");
        var id=tag.getString("Guardian");
        if (!WesternSites.guardian(id) || !WesternSites.open(id,stage)) return null;
        return new WesternSite(BlockPos.of(tag.getLong("Center")),id,stage,tag.getLong("Seed"));
    }
}
