package dev.theancientsouls.golden.court;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

public final class CourtViews {
    private CourtViews() {}
    public static void collect() {
        Gallery55.add("court",(level,c)->{
            Gallery55.pad(level,c.below(9).south(16),41,2,Blocks.MAGMA_BLOCK);
            Gallery55.pad(level,c.south(69).above(2),7,4,Blocks.NETHERRACK);
            var site=new CourtSite(c.above(),Direction.SOUTH,62,2,78L);
            new CourtLayout(site,site.bounds()).build(level);
        }, 48,55,44, 0,4,15, 0,4,57, 0,8,42, 0,3,10, 0,6,-9, 18,3,-4, 24,3,-4);
    }
}
