package dev.theancientsouls.landmarks;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;

public final class LandmarkGallery {
    private LandmarkGallery() {}

    public static void collect() {
        for (var site:Landmarks.Site.values()) {
            var stone=switch(site) {
                case TOMB -> Blocks.SNOW_BLOCK;
                case FOUNDRY -> Blocks.NETHERRACK;
                case HOLLOW -> Blocks.END_STONE;
            };
            Gallery55.add("relic_"+site.id,(level,c)->{
                Gallery55.pad(level,c.below(),6,6,stone);
                new Landmarks(site).build(level,c,RandomSource.create(55));
            }, 6,4,9,0,1,0, 0,2,5,0,1,-2,
                    0,site==Landmarks.Site.HOLLOW?-2.4:1.5, site==Landmarks.Site.FOUNDRY?1:0,
                    site==Landmarks.Site.FOUNDRY?1:0,site==Landmarks.Site.HOLLOW?-3.5:1,-3);
            Gallery55.add("vault_"+site.id,(level,c)->{
                Gallery55.pad(level,c.below(),site==Landmarks.Site.HOLLOW?15:10,2,stone);
                new Dungeon(site).build(level,c,RandomSource.create(55));
            }, 10,9,15,0,1,0, 0,2,10,0,0,0, 0,site==Landmarks.Site.TOMB?-4:-3.6,
                    site==Landmarks.Site.TOMB?0:3,0,site==Landmarks.Site.TOMB?-5:site==Landmarks.Site.HOLLOW?-7:-4,-5);
        }
        for (var id:new String[]{FrontierRuin.CITY,FrontierRuin.CROSSING}) {
            boolean city=id.equals(FrontierRuin.CITY);
            Gallery55.add("ruin_"+id,(level,c)->{
                if (city) {
                    Gallery55.pad(level,c.below(2),15,4,Blocks.GRAVEL);
                    for (var p:BlockPos.betweenClosed(c.offset(-15,-1,-15),c.offset(15,12,15))) {
                        boolean edge=Math.abs(p.getX()-c.getX())==15 || Math.abs(p.getZ()-c.getZ())==15;
                        level.setBlock(p,(edge?Blocks.BARRIER:Blocks.WATER).defaultBlockState(),18);
                    }
                }
                if (!new FrontierRuin(id).build(level,c,RandomSource.create(55))) throw new IllegalStateException(id);
            }, 9,city?9:12,city?12:14,0,city?3:2,0, 0,2,6,0,2,-3,
                    city?-.8:-4,city?2.6:2,city?0:-4,city?0:4,city?1.7:2,-4);
        }
        for (boolean deep:new boolean[]{false,true}) {
            Gallery55.add(deep?"drake_vault":"drake_shelf",(level,c)->{
                Gallery55.pad(level,c.below(),deep?13:8,3,Blocks.STONE);
                if (deep) {
                    Gallery55.pad(level,c.above(6),7,7,Blocks.DEEPSLATE);
                    for (int x=-7;x<=7;x++) for (int z=6;z<=11;z++) {
                        int width=Math.abs(x);
                        int opening=z==6?3:z==7?4:5;
                        for (int y=0;y<=6;y++) {
                            if (width<=opening && y<opening-width/2)
                                level.setBlock(c.offset(x,y,z),Blocks.CAVE_AIR.defaultBlockState(),2);
                            else if (z>7 && z<=8+width/2-y/2)
                                level.setBlock(c.offset(x,y,z),(y<2?Blocks.DEEPSLATE:Blocks.TUFF).defaultBlockState(),2);
                        }
                    }
                }
                if (!DrakeDen.build(level,c,deep,false)) throw new IllegalStateException("drake");
            }, deep?1:6,deep?2:6,12,0,1,0, 0,1.7,6,0,1,-3, 0,2,2,0,1,-4);
        }
    }
}
