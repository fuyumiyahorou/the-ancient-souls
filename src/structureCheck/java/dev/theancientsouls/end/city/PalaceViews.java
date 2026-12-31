package dev.theancientsouls.end.city;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class PalaceViews {
    private PalaceViews() {}

    public static void collect() {
        Gallery55.add("palace",(level,c)->build(level,c,PalaceSite.PALACE),
                30,72,37,0,22,0, 8,5,48,0,7,34, 12,24,11,0,28,-5,
                0,23,39,0,23,30);
        Gallery55.add("end_harbor",(level,c)->build(level,c,PalaceSite.PORT),
                16,17,28,0,5,4, 5,4,20,0,6,-6, 0,3,3,0,7,-7);
        Gallery55.add("lost_settlement",(level,c)->build(level,c,PalaceSite.RUIN),
                17,17,17,0,4,0, 1,4.5,19,0,4,2, 4.4,3.6,4.1,9,2.4,6.7);
    }

    private static void build(ServerLevel level,BlockPos c,int kind) {
        boolean royal=kind==PalaceSite.PALACE;
        Gallery55.pad(level,c,royal?40:13,4,Blocks.END_STONE);
        var site=new PalaceSite(c.above(royal?21:1),kind,3,52L,Direction.SOUTH.get2DDataValue(),c.getY()+1);
        new PalacePlan(site).draw(site.bounds(),new PalacePiece.Writer(level,site));
    }
}
