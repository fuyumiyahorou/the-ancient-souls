package dev.theancientsouls.infernal.wild;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class LairViews {
    private LairViews() {}
    public static void collect() {
        for (var kind:InfernalWilds.Kind.values()) Gallery55.add(kind.id+"_nest",(level,c)->{
            Gallery55.pad(level,c,9,3,switch (kind) {
                case BONE -> Blocks.SOUL_SOIL;
                case LAVA -> Blocks.NETHERRACK;
                case BASIN -> Blocks.BASALT;
            });
            if (kind==InfernalWilds.Kind.LAVA)
                for (int x=-6;x<=6;x++) for (int z=5;z<=8;z++)
                    level.setBlock(c.offset(x,0,z),Blocks.LAVA.defaultBlockState(),2);
            if (!WildFeature.build(level,c,kind)) throw new IllegalStateException("Lair fixture "+kind);
        }, 10,9,12, 0,2,0, 0,2,9, 0,2,-2, 1,1.8,2, -2,2,-3);
    }
}
