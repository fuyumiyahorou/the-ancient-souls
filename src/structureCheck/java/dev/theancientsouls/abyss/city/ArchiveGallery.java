package dev.theancientsouls.abyss.city;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class ArchiveGallery {
    private ArchiveGallery() {}

    public static void build(ServerLevel level,BlockPos c) {
        // Model rock below the plaza; the production writer cuts the vaults and stairs.
        Gallery55.pad(level,c.above(7),24,9,Blocks.DEEPSLATE);
        Gallery55.pad(level,c.south(28).above(7),12,2,Blocks.DEEPSLATE);
        var site=new ArchiveSite(c,c.south(48).above(22),Direction.NORTH,5,5*65557L);
        var plan=new ArchivePlan(site);
        // Omit just the remote gate's extra foothold in this isolated fixture.
        var clip=net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(
                c.offset(-21,-1,-21),c.offset(21,13,23));
        plan.draw(clip,new ArchivePiece.Writer(level,site));
    }
}
