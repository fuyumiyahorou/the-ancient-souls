package dev.theancientsouls.illager.city;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

public final class CityViews {
    private CityViews() {}
    public static void collect() {
        Gallery55.add("illager_city",(level,c)->build(level,c,CitySite.CITY),
                14,82,54, 0,3,13, 0,4,56, 0,6,40, 0,4,13, 0,8,-16, 31,3,4, 34,3,-4);
        Gallery55.add("illager_camp",(level,c)->build(level,c,CitySite.CAMP),
                31,29,33, 0,4,0, 0,4,30, 0,5,12, 10,3,14, 7,3,5);
        Gallery55.add("illager_post",(level,c)->build(level,c,CitySite.POST),
                16,17,19, 0,4,0, 0,3,19, 0,4,6, 0,3,4, 4,2,-4);
    }
    private static void build(ServerLevel level,BlockPos c,int kind) {
        var site=new CitySite(c.above(),kind,3,149L,0);
        Gallery55.pad(level,c,site.radius()+4,2,Blocks.GRASS_BLOCK);
        new CityPlan(site).draw(site.bounds(),new CityPiece.Writer(level,site));
    }
}
