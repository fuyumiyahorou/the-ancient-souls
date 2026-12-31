package dev.theancientsouls.adventure.frontier;

import static java.lang.Math.abs;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.Blocks.*;

final class BrokenSpanPlan extends FrontierPlan {
    @Override void draw() {
        // The gate road passes under the failed span. Both end ramps still reach the north keep.
        for (int i=-12;i<=14;i++) for (int a=-2;a<=2;a++) {
            put(a,0,i,abs(a)==2?POLISHED_ANDESITE:worn(a,i,COBBLESTONE,COARSE_DIRT));
            if (i<=12) put(i,0,a,worn(i,a,COBBLESTONE,MOSSY_COBBLESTONE));
        }
        for (int s:new int[]{-1,1}) {
            for (int z:new int[]{9,12}) {
                pier(4*s,z,1,6,DARK_OAK_LOG);
                pier(5*s,z,1,3,STONE_BRICKS);
                put(4*s,7,z,LANTERN);
            }
            for (int z=4;z<=11;z++) {
                int h=(z+(alternate(1)?0:1))%3==0?4:3;
                pier(11*s,z,1,h,DARK_OAK_LOG);
                put(11*s,h+1,z,STRIPPED_SPRUCE_LOG);
            }
            fill(6*s,1,8,6*s,2,9,SPRUCE_PLANKS);
            put(6*s,1,10,TARGET);
            put(6*s,1,11,s==1?FLETCHING_TABLE:CRAFTING_TABLE);
        }
        fill(-4,5,9,4,5,12,DARK_OAK_PLANKS);
        for (int x=-3;x<=3;x++) if (x%2==0) put(x,6,12,STONE_BRICKS);
        fill(-2,4,12,2,4,12,RED_WOOL);
        fill(-1,3,12,1,3,12,DARK_OAK_WOOD);
        fill(-9,5,-11,9,5,-6,STONE_BRICKS);
        for (int x=-9;x<=9;x++) {
            put(x,5,-8,worn(x,-8,RED_TERRACOTTA,BROWN_TERRACOTTA));
            if (abs(x)>4 && x%2==0) put(x,6,-11,CHISELED_STONE_BRICKS);
        }
        for (int s:new int[]{-1,1}) {
            int mid=s<0?-7:8;
            stairs(mid,0,7,NORTH,5,STONE_BRICK_STAIRS,COBBLESTONE);
            fill(mid-2,5,-10,mid+2,5,2,SPRUCE_PLANKS);
            for (int z:new int[]{-10,-5,2}) for (int edge:new int[]{-2,2}) {
                int x=mid+edge;
                pier(x,z,1,4,STONE_BRICKS);
                pier(x,z,5,6,DARK_OAK_LOG);
                if (z==2) put(x,7,z,LANTERN);
            }
            for (int z=-9;z<=2;z++) put(mid+2*s,6,z,z%2==0?STONE_BRICKS:DARK_OAK_PLANKS);
            pier(3*s,-10,1,10,POLISHED_ANDESITE);
            pier(3*s,-6,1,10,DARK_OAK_LOG);
            for (int y=6;y<=9;y++) put(3*s,y,-7,y==7?RED_WOOL:DARK_OAK_PLANKS);
            put(2*s,4,-6,STONE_BRICKS);
            put(2*s,4,-10,STONE_BRICKS);
            lamp(12*s,0,-6,COBBLESTONE);
        }
        int breach=alternate(0)?1:-2;
        for (int z=-2;z<=0;z++) {
            fill(-5,5,z,breach-1-(z==-2?1:0),5,z,SPRUCE_PLANKS);
            fill(breach+2+(z==0?1:0),5,z,6,5,z,SPRUCE_PLANKS);
        }
        // A stepped gable on the watch platform, with a torn split standard.
        for (int x=-4;x<=4;x++) {
            int h=14-abs(x);
            fill(x,h,-12,x,h,-5,abs(x)%2==0?DARK_OAK_PLANKS:RED_TERRACOTTA);
            if (abs(x)<=3) {
                pier(x,-6,10,h-1,x==0?RED_WOOL:STRIPPED_DARK_OAK_LOG);
                pier(x,-11,10,h-1,STRIPPED_DARK_OAK_LOG);
            }
        }
        pier(0,-8,14,18,DARK_OAK_LOG);
        fill(1,17,-8,3,18,-8,RED_WOOL);
        put(4,18,-8,RED_WOOL);
        put(2,16,-8,BLACK_WOOL);
        guard(0,0,1,10);
        guard(1,-7,6,-1);
        guard(2,8,6,-2);
        guard(3,-5,1,-7);
        guard(4,5,1,-7);
        guard(5,0,6,-8);
        loot(0,7,1,10);
        loot(1,9,6,-4);
        loot(2,0,6,-11);
    }
}
