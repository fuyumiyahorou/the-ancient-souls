package dev.theancientsouls.adventure.frontier;

import static java.lang.Math.abs;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.Blocks.*;

final class WeavingPlan extends FrontierPlan {
    @Override void draw() {
        // Loom shed to the west, drying platforms to the east. The nave below
        // the silk bridge stays open even if every optional guard is present.
        for (int i=-12;i<=12;i++) for (int x=-2;x<=2;x++) {
            put(x,0,i,abs(x)==2?STRIPPED_DARK_OAK_LOG:worn(x,i,PODZOL,COARSE_DIRT));
            put(i,0,x,abs(x)==2?STRIPPED_DARK_OAK_LOG:SPRUCE_PLANKS);
        }
        for (int x:new int[]{-11,-5}) for (int z:new int[]{-4,4}) {
            pier(x,z,1,5,MANGROVE_LOG);
            put(x,3,z,STRIPPED_MANGROVE_LOG);
        }
        fill(-11,1,3,-6,1,3,DARK_OAK_PLANKS);
        put(-8,1,3,LOOM);
        for (int x=-12;x<=-4;x++) {
            int h=5+(4-abs(x+8))/2;
            fill(x,h,-5,x,h,5,x%3==0?MOSS_BLOCK:DARK_OAK_PLANKS);
            if (x%2==0) put(x,h+1,-3,COBWEB);
        }
        for (int z:new int[]{-4,4}) {
            fill(-10,5,z,-6,5,z,DARK_OAK_WOOD);
            put(-8,6,z,STRIPPED_DARK_OAK_LOG);
        }
        fill(-11,3,-3,-11,3,3,STRIPPED_MANGROVE_WOOD);
        for (int i=-2;i<=2;i++) {
            put(-11,3,i,i%2==0?WHITE_WOOL:LIGHT_GRAY_WOOL);
            if (i%2!=0) put(-11,2,i,COBWEB);
        }
        // Two flights climb to the great loom. Its crossbeams carry the web above the fight.
        stairs(6,0,8,NORTH,3,SPRUCE_STAIRS,SPRUCE_PLANKS);
        fill(4,3,-5,8,3,5,SPRUCE_PLANKS);
        stairs(6,3,-3,NORTH,3,DARK_OAK_STAIRS,DARK_OAK_PLANKS);
        fill(-7,6,-11,8,6,-6,DARK_OAK_PLANKS);
        for (int s:new int[]{-1,1}) {
            for (int z:new int[]{-10,-6}) pier(6*s,z,1,6,DARK_OAK_LOG);
            for (int x:new int[]{4,8}) pier(x,4*s,1,4,SPRUCE_LOG);
            for (int z:new int[]{-11,-6}) {
                pier(3*s,z,7,12,STRIPPED_MANGROVE_LOG);
                put(3*s,12,z,LANTERN);
            }
            pier(4*s,11,1,3,DARK_OAK_LOG);
            put(4*s,4,11,COBWEB);
            put(4*s,1,9,LOOM);
            put(3*s,1,9,WHITE_WOOL);
            roots(10*s,-10);
            roots(10*s,7);
        }
        for (int x=-6;x<=7;x++) {
            put(x,11,-11,MANGROVE_LOG);
            if (abs(x)<3) {
                put(x,10,-11,x%2==0?WHITE_WOOL:COBWEB);
                put(x,9,-11,x==0?RED_WOOL:LIGHT_GRAY_WOOL);
                put(x,8,-11,COBWEB);
            }
        }
        for (int j=0;j<3;j++) {
            // Slack spans dip toward the middle. One of the strands is torn.
            int z=-10+j*8;
            for (int x=-9;x<=9;x++) {
                int y=(j==0?12:8)+abs(x)/3;
                if (j==2 && (alternate(0)?x==-3:x==3)) continue;
                put(x,y,z,abs(x)%3==0?COBWEB:WHITE_WOOL);
                if (abs(x)>3 && (x+j)%4==0) {
                    put(x,y-1,z,COBWEB);
                    put(x,y-2,z,LIGHT_GRAY_WOOL);
                    put(x,y-3,z,COBWEB);
                }
            }
        }
        // Supply racks give cover on either side of the central lane.
        for (int z:new int[]{-4,4}) {
            int x=alternate(z<0?1:2)?-3:3;
            pier(x,z,1,2,WHITE_WOOL);
            put(x,3,z,COBWEB);
            put(x,1,z+1,MANGROVE_PLANKS);
        }
        guard(0,0,1,9);
        guard(1,6,4,2);
        guard(2,-8,1,0);
        guard(3,-4,1,-7);
        guard(4,4,1,-7);
        guard(5,0,7,-8);
        loot(0,-6,1,10);
        loot(1,-8,1,-3);
        loot(2,-5,7,-10);
    }

    private void roots(int x,int z) {
        int inward=x>0?-1:1;
        int top=z<0?15:12;
        for (int y=1;y<=top;y++) {
            int bend=y>9?inward:0;
            put(x+bend,y,z,DARK_OAK_WOOD);
            put(x+bend,y,z+1,STRIPPED_DARK_OAK_WOOD);
            if (y<4) put(x-inward,y,z,DARK_OAK_WOOD);
            if (y>=top-2) put(x+bend+inward,y,z,MANGROVE_WOOD);
            if (y==9 || y==10) put(x+inward,y,z,DARK_OAK_WOOD);
        }
        fill(x-2,top,z-1,x+2,top,z+1,MOSS_BLOCK);
        fill(x-1,top+1,z-1,x+1,top+1,z+1,MOSS_BLOCK);
        put(x,top+2,z,COBWEB);
        // Longitudinal cords hang between each pair of trunks.
        if (z<0) for (int at=-9;at<7;at++) {
            int lift=at<0?(-at)/2:at/3;
            put(x+inward,9+lift,at,at%3==0?COBWEB:LIGHT_GRAY_WOOL);
        }
    }
}
