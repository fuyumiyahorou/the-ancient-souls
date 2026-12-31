package dev.theancientsouls.ecology;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;

public final class RockGallery {
    private RockGallery() {}

    public static void collect() {
        Gallery55.add("copper_tor",(level,c)->{
            Gallery55.pad(level,c.below(),8,2,Blocks.STONE);
            Gallery55.pad(level,c,8,1,Blocks.GRASS_BLOCK);
            if (!CopperTor.build(level,c,Direction.SOUTH,RandomSource.create(55))) throw new IllegalStateException("tor");
        }, 7,5,10,0,2,0, 0,2.5,7,0,2,0, 1,2.35,2,-2,1.5,0);
        Gallery55.add("rock_den",(level,c)->{
            Gallery55.pad(level,c,10,2,Blocks.DEEPSLATE);
            Gallery55.pad(level,c.above(6),7,1,Blocks.STONE);
            for (int x=-7;x<=7;x++) for (int z=-7;z<=7;z++) {
                int edge=Math.max(Math.abs(x),-z);
                for (int y=1;y<=5;y++) {
                    if (edge+(y==5?1:0)+(y==1?1:0)<6-Math.floorMod(x+2*z,2)) continue;
                    var block=y<=2?Blocks.DEEPSLATE:y==4?Blocks.TUFF:Blocks.STONE;
                    level.setBlock(c.offset(x,y,z),block.defaultBlockState(),2);
                }
            }
            if (!DenFeature.inset(level,c,RandomSource.create(55))) throw new IllegalStateException("den");
        }, 2,3,8,0,1,0, 0,2.5,4,0,0,0, -2,3,-1,0,.5,0);
    }
}
