package dev.theancientsouls.delve;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public final class DelveGallery {
    private DelveGallery() {}

    public static void build(ServerLevel level,BlockPos entry) {
        Gallery55.pad(level,entry.offset(18,-1,18),40,4,Blocks.GRASS_BLOCK);
        var approach=new DelveApproach(10,10);
        var site=new DelveSite(entry.offset(24,-approach.depth(),24),3,7213);
        var piece=new DelvePiece(site,entry,3,approach);
        // Include the galleries reached through the eastern arch, keeping the
        // underground sight line inside the maze all the way to its outer wall.
        var clip=BoundingBox.fromCorners(entry.offset(-8,-27,-8),entry.offset(56,10,38));
        DelveLayout.build(level,clip,site);
        approach.lantern(level,clip,site);
        piece.shaft(level,clip);
    }
}
