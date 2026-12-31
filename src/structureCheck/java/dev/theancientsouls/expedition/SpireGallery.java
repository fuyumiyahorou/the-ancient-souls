package dev.theancientsouls.expedition;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class SpireGallery {
    private SpireGallery() {}

    public static void build(ServerLevel level,BlockPos c) {
        Gallery55.pad(level,c,19,2,Blocks.DIRT);
        for (int z=-19;z<=19;z++) for (int x=-19;x<=19;x++) {
            int top=Math.clamp((8-z)/4,0,5);
            for (int y=0;y<top;y++) level.setBlock(c.offset(x,y,z),Blocks.DIRT.defaultBlockState(),2);
            level.setBlock(c.offset(x,top,z),Blocks.GRASS_BLOCK.defaultBlockState(),2);
        }
        if (!TrialSpire.build(level,c.above(2),2)) throw new IllegalStateException("Blocked spire scene "+c);
    }
}
