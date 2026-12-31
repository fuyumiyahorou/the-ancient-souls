package dev.theancientsouls.end.nest;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class NestViews {
    private NestViews() {}

    public static void collect() {
        Gallery55.add("void_nest",(level,c)->build(level,c,false),
                10,19,12,0,3.4,0, 0,4.6,16,0,5.4,2, 0,4,3,4,5.5,-6);
        Gallery55.add("ancient_void_nest",(level,c)->build(level,c,true),
                15,29,17,0,5,0, 0,6.5,26,0,7,5, 0,5,6,7,7,-8);
    }

    private static void build(ServerLevel level,BlockPos c,boolean ancient) {
        int radius=ancient?16:10;
        Gallery55.pad(level,c,radius+3,5,Blocks.END_STONE);
        var piece=new NestPiece(c.above(),ancient);
        piece.carve(level,c.getX()-radius,c.getX()+radius,c.getZ()-radius,c.getZ()+radius);
    }
}
