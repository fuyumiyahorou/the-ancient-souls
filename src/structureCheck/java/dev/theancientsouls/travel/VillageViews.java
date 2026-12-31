package dev.theancientsouls.travel;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class VillageViews {
    private VillageViews() {}
    public static void collect() {
        Gallery55.add("village_post",(level,c)->{
            Gallery55.pad(level,c,9,4,Blocks.GRASS_BLOCK);
            for(int x=-7;x<=6;x++)for(int z=1;z<=2;z++)
                level.setBlock(c.offset(x,0,z),Blocks.DIRT_PATH.defaultBlockState(),2);
            var site=new VillagePlot.Site(c.above(),c.south().above());
            if(!VillagePost.place(level,level.getChunkAt(c),site) || !Travel.clear(level,site.landing()))
                throw new IllegalStateException("village landing rejected");
        }, 4.8,5,7, .5,2.8,0,  .5,2.5,5.5, .5,3,0,  -3,2.7,2, .5,2.2,0);
    }
}
