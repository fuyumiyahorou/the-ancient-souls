package dev.theancientsouls.infernal.fortress;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.world.level.block.Blocks;

public final class FortressViews {
    private FortressViews() {}
    public static void collect() {
        Gallery55.add("marshal_fort",(level,c)->{
            Gallery55.pad(level,c.below(11),45,3,Blocks.NETHERRACK);
            Gallery55.pad(level,c.south(44),5,5,Blocks.BLACKSTONE);
            var site=new FortressSite(c.above(),3,55);
            new FortressPlan(site).draw(site.bounds(),new FortressPiece.Writer(level,site));
        }, 23,65,46, 0,6,10, 0,4,51, 0,6,34, 0,4,14, 0,9,-16, 27,3,30, 24,3,23);
    }
}
