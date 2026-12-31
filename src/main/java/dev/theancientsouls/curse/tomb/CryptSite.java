package dev.theancientsouls.curse.tomb;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

record CryptSite(BlockPos center,int kind,int stage,long seed) {
    static final int BLOOD=0,HAUNTED=1,MOON=2,ROYAL=3;
    private static final String[] NAMES={"blood_crypt","haunted_crypt","moon_crypt","royal_crypt"};
    private static final String[] LORDS={"vampire_lord","hollow_knight","moon_wolf","undead_king"};
    private static final String[] GUARDS={"blood_thrall","bound_armor","feral_wolf"};

    CryptSite {
        center=center.immutable();
        if (kind<0 || kind>ROYAL || stage<0 || stage>5) throw new IllegalArgumentException("Bad crypt site");
    }

    String name() { return NAMES[kind]; }
    String lord() { return LORDS[kind]; }
    boolean royal() { return kind==ROYAL; }
    String guard() { return royal()?"skeleton":GUARDS[kind]; }
    int room() { return royal()?15:12; }
    int rise() { return royal()?8:17; }
    BlockPos entrance() { return center.offset(0,rise(),34); }
    BoundingBox bounds() { return BoundingBox.fromCorners(center.offset(-34,-3,-34),center.offset(34,rise()+8,39)); }

    CompoundTag write(CompoundTag tag) {
        tag.putLong("Center",center.asLong());
        tag.putInt("Order",kind);
        tag.putInt("Stage",stage);
        tag.putLong("Seed",seed);
        tag.putInt("Plan",1);
        return tag;
    }

    static CryptSite read(CompoundTag tag) {
        if (tag==null || tag.getInt("Plan")!=1 || !tag.contains("Center",Tag.TAG_LONG)
                || !tag.contains("Seed",Tag.TAG_LONG) || !tag.contains("Order",Tag.TAG_INT)
                || !tag.contains("Stage",Tag.TAG_INT)) return null;
        int kind=tag.getInt("Order"),stage=tag.getInt("Stage");
        if (kind<0 || kind>ROYAL || stage<0 || stage>5) return null;
        return new CryptSite(BlockPos.of(tag.getLong("Center")),kind,stage,tag.getLong("Seed"));
    }
}
