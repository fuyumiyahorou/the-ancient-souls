package dev.theancientsouls.landmarks;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class WayfarerViews {
    private WayfarerViews() {}
    public static void collect() {
        Gallery55.add("wayfarer",(level,c)->{
            Gallery55.pad(level,c,11,4,Blocks.GRASS_BLOCK);
            for(int z=-4;z<=-1;z++)for(int x=-4;x<=0;x++)
                level.setBlock(c.offset(x,1,z),Blocks.GRASS_BLOCK.defaultBlockState(),2);
            if(!WayfarerRuin.tryPlace(level,c,WayfarerRuin.Climate.TEMPERATE))
                throw new IllegalStateException("wayfarer slope rejected");
        }, 6.8,8.6,11.6, .5,4.4,.5,  .3,2.8,9.6, .5,3.5,.5,  .45,2.45,-1.35, -2.5,2.1,-2.4);
        Gallery55.add("trail_stops",(level,c)->{
            Gallery55.pad(level,c,9,3,Blocks.DIRT);
            int x=-4;
            for(var kind:WayfarerStop.Kind.values()) {
                if(!WayfarerStop.build(level,c.offset(x,0,0),kind))
                    throw new IllegalStateException("missing stop "+kind);
                x+=4;
            }
        }, 3,7,11, .5,1.8,0,  .2,2.6,4.7, .5,1.9,-.5,  5.4,3.8,3.2, 4.3,1.3,0);
    }
}
