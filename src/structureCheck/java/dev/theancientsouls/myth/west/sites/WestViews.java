package dev.theancientsouls.myth.west.sites;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class WestViews {
    private WestViews() {}

    public static void collect() {
        Gallery55.add("medusa_temple",(level,c)->build(level,c,"medusa"),
                33,21,46,0,5,1, 0,3,29,0,7,19, 20,3,7,24,1,2);
        Gallery55.add("cerberus_ruins",(level,c)->build(level,c,"cerberus"),
                -32,18,44,0,5,5, 1,3,30,0,6,18, 6,3,10,0,4,-14);
        Gallery55.add("minotaur_labyrinth",(level,c)->build(level,c,"minotaur"),
                9,25,49,0,21,36, 0,18.8,37.5,0,11,29, 24,3,6,23,2,-3);
        Gallery55.add("cyclops_cavern",(level,c)->build(level,c,"cyclops"),
                -9,25,49,0,21,36, 0,17,36,0,11,27, 21,3,6,16,2,1);
        Gallery55.add("kraken_wrecks",(level,c)->build(level,c,"kraken"),
                2,29,15,0,0,0, 13,4,5,22,3,-3, 22,-1,4,22,-2,-1);
    }

    private static void build(ServerLevel level,BlockPos c,String id) {
        var site=new WesternSite(c,id,4,42);
        if (site.water()) {
            Gallery55.pad(level,c.below(7),32,1,Blocks.GRAVEL);
            for (int x=-31;x<=31;x++) for (int z=-24;z<=24;z++) {
                var block=Math.abs(x)==31 || Math.abs(z)==24?Blocks.BLUE_STAINED_GLASS:Blocks.WATER;
                for (int y=-6;y<=9;y++) level.setBlock(c.offset(x,y,z),block.defaultBlockState(),18);
            }
        } else if (site.buried()) {
            Gallery55.pad(level,c.below(3),30,1,Blocks.STONE);
            Gallery55.pad(level,c.above(15),30,2,Blocks.GRASS_BLOCK);
            for (int z=31;z<=57;z++) for (int x=-30;x<=30;x++)
                level.setBlock(c.offset(x,15,z),Blocks.GRASS_BLOCK.defaultBlockState(),18);
        } else Gallery55.pad(level,c.below(),32,3,id.equals("medusa")?Blocks.SANDSTONE:Blocks.NETHERRACK);
        new WesternPlan(site).draw(site.bounds(),new WesternPiece.Writer(level,site));
    }
}
