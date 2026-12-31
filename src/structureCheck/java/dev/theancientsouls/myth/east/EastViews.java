package dev.theancientsouls.myth.east;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.myth.east.EasternMyths.Kind.*;

public final class EastViews {
    private EastViews() {}
    public static void collect() {
        Gallery55.add("phoenix_tree",(level,c)->build(level,c,PHOENIX),
                -8,10,12,0,6,0, 1.3,1.9,5,0,1.5,0, -3,14,-4,0,10,0);
        Gallery55.add("xuanwu_shrine",(level,c)->build(level,c,XUANWU),
                6,7,7,0,2,0, 0,2,6,0,2,0, 1,2,1,-2,2,-3);
        Gallery55.add("zhulong_shrine",(level,c)->build(level,c,ZHU),
                -10,9,11,0,2,0, 0,2,7,0,3,0, 1,4,2,-1,0,-2);
    }
    private static void build(ServerLevel level,BlockPos c,EasternMyths.Kind kind) {
        Gallery55.pad(level,c.below(),14,2,kind==PHOENIX?Blocks.GRASS_BLOCK:Blocks.STONE);
        if (kind==XUANWU) for (int x=-14;x<=14;x++) for(int z=-14;z<=14;z++)
            for (int y=0;y<=10;y++) level.setBlock(c.offset(x,y,z),
                    (Math.abs(x)==14 || Math.abs(z)==14?Blocks.BLUE_STAINED_GLASS:Blocks.WATER).defaultBlockState(),18);
        if (!EasternFeature.install(level,c,kind)) throw new IllegalStateException("Cannot create "+kind);
    }
}
