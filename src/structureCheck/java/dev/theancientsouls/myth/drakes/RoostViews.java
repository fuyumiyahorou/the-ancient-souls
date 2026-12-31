package dev.theancientsouls.myth.drakes;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class RoostViews {
    private RoostViews() {}
    public static void collect() {
        for (int i=0;i<3;i++) {
            int element=i;
            Gallery55.add(ElementalDrakes.ELDERS.get(i)+"_roost",(level,c)->{
                Gallery55.pad(level,c.below(),10,4,element==1?Blocks.SNOW_BLOCK:element==0?Blocks.DEEPSLATE:Blocks.STONE);
                ElementalRoost.draw(level,c,element,true);
            }, 12,10,15,0,2,0, 0,2,8,0,2,0, 2,2,0,4,1,-3);
        }
    }
}
