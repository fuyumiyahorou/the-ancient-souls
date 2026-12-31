package dev.theancientsouls.golden.tribe;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class TribalViews {
    private TribalViews() {}
    public static void collect() {
        Gallery55.add("tribal_capital",(level,c)->{
            Gallery55.pad(level,c.south(12),23,3,Blocks.NETHERRACK);
            var piece=new TribalPiece(c.above(),Tribe.ASH,false);
            piece.build(level,piece.getBoundingBox());
        }, 25,22,42, 0,3,11, 0,3,39, 0,4,28, 0,3,9, 0,3,-4, 1,3,20, 7,3,25);
        Gallery55.add("tribal_post",(level,c)->{
            Gallery55.pad(level,c,11,3,Blocks.BASALT);
            var piece=new TribalPiece(c.above(),Tribe.FURNACE,true);
            piece.build(level,piece.getBoundingBox());
        }, 12,12,15, 0,2,0, 0,3,12, 0,3,1, 4.5,3,3, 4,2.3,-4);
    }
}
