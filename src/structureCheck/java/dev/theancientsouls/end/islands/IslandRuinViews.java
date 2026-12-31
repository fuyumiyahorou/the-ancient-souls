package dev.theancientsouls.end.islands;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

public final class IslandRuinViews {
    private IslandRuinViews() {}

    public static void collect() {
        for (boolean lens:new boolean[]{true,false}) {
            Gallery55.add(lens?"end_lens":"end_skiff",(level,c)->{
                Gallery55.pad(level,c,8,4,Blocks.END_STONE);
                if (!new IslandRuin(level,c,Direction.SOUTH).build(lens)) throw new IllegalStateException("island cache");
            }, lens?9:6,8,lens?15:12,0,5,0, 2,3,9,0,4,0, lens?1:0,4,lens?4:4.8,lens?-2:1,lens?2:3,1);
        }
    }
}
