package dev.theancientsouls.delve;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public final class DelveGallery {
    private DelveGallery() {}

    public static void build(ServerLevel level,BlockPos entry) {
        Gallery55.pad(level,entry.below(),15,3,Blocks.GRASS_BLOCK);
        var site=new DelveSite(entry.offset(24,-23,24),3,7213);
        var piece=new DelvePiece(site,entry);
        // Include the galleries reached through the eastern arch, keeping the
        // underground sight line inside the maze all the way to its outer wall.
        var clip=BoundingBox.fromCorners(entry.offset(-8,-40,-8),entry.offset(56,5,38));
        DelveLayout.build(level,clip,site);
        piece.shaft(level,clip);
    }
}
