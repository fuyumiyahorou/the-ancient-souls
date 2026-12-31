package dev.theancientsouls.adventure.frontier;

import static java.lang.Math.abs;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.Blocks.*;

final class SignalPlan extends FrontierPlan {
    @Override void draw() {
        // A pair of canvas tents and an open supply yard sit below two successive terraces.
        for (int z=1;z<=13;z++) for (int x=-10;x<=10;x++) {
            if (abs(x)+z<=20) put(x,0,z,abs(x)<=1?COARSE_DIRT:worn(x,z,DIRT,PODZOL));
        }
        tent(-8,6);
        tent(9,7);
        for (int s:new int[]{-1,1}) {
            for (int i=3;i<=10;i++) {
                int z=13-(i>7?i-7:0);
                int h=i%3==0?4:2;
                pier(s*i,z,1,h,SPRUCE_LOG);
                put(s*i,h+1,z,i%3==0?LANTERN:STRIPPED_SPRUCE_LOG);
            }
            for (int z=-10;z<=-2;z++) {
                int x=s*(abs(z+6)>3?11:12);
                int h=alternate(z+10)?4:5;
                pier(x,z,1,h,STRIPPED_SPRUCE_LOG);
                put(x,h+1,z,SPRUCE_PLANKS);
            }
        }
        fill(-4,1,6,-3,2,7,HAY_BLOCK);
        put(-3,2,6,TARGET);
        fill(3,1,8,4,1,9,OAK_PLANKS);
        put(3,2,9,FLETCHING_TABLE);
        put(4,2,9,CRAFTING_TABLE);
        // The parade deck and stairs are solid earthworks with a timber retaining wall.
        for (int z=-12;z<=1;z++) for (int x=-10;x<=10;x++) {
            if (abs(x)+abs(z+5)>15 || x<-2 && z>-3 || x>8 && z>-2) continue;
            boolean rib=x%4==0 || z%4==0;
            pier(x,z,1,3,rib?SPRUCE_LOG:PACKED_MUD);
            put(x,4,z,abs(x)<=1?STRIPPED_SPRUCE_WOOD:SPRUCE_PLANKS);
        }
        stairs(-5,0,1,NORTH,4,MUD_BRICK_STAIRS,MUD_BRICKS);
        stairs(5,0,5,NORTH,4,MUD_BRICK_STAIRS,MUD_BRICKS);
        for (int s:new int[]{-1,1}) {
            for (int z:new int[]{-11,-4}) {
                lamp(s*9,4,z,SPRUCE_LOG);
                put(s*8,5,z,TARGET);
            }
            int x=7*s;
            fill(x,5,-10,x,6,-8,STRIPPED_SPRUCE_LOG);
            put(x,6,-9,s>0?SMITHING_TABLE:CRAFTING_TABLE);
        }
        // Timber watch platform, with a wind-blown beacon well above the fighting floor.
        for (int x=-3;x<=3;x++) for (int z=-12;z<=-6;z++) {
            if (abs(x)+abs(z+9)>5) continue;
            pier(x,z,5,7,COBBLESTONE);
            put(x,8,z,abs(x)==2?STRIPPED_DARK_OAK_WOOD:STONE_BRICKS);
        }
        stairs(0,4,-2,NORTH,4,STONE_BRICK_STAIRS,COBBLESTONE);
        for (int s:new int[]{-1,1}) for (int z:new int[]{-11,-7}) {
            pier(2*s,z,9,13,STRIPPED_DARK_OAK_LOG);
            put(2*s,11,z,ORANGE_WOOL);
            put(2*s,14,z,STONE_BRICKS);
            put(2*s,15,z,LANTERN);
        }
        for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++) {
            if (abs(x)+abs(z)>4) continue;
            put(x,13,z-9,POLISHED_ANDESITE);
            if (abs(x)+abs(z)<=2) put(x,14,z-9,CHISELED_STONE_BRICKS);
        }
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            int h=abs(x)+abs(z)==0?18:15+(alternate(x+z+4)?1:0);
            pier(x,z-9,15,h,SHROOMLIGHT);
            put(x,h+1,z-9,ORANGE_STAINED_GLASS);
        }
        put(alternate(0)?-1:1,19,-9,YELLOW_STAINED_GLASS);
        guard(0,0,1,9);
        guard(1,-5,5,-5);
        guard(2,-8,1,6);
        guard(3,5,5,-7);
        guard(4,9,1,7);
        guard(5,0,9,-9);
        loot(0,-5,1,10);
        loot(1,-8,1,4);
        loot(2,0,9,-11);
    }

    private void tent(int x,int z) {
        for (int dx=-3;dx<=3;dx++) {
            int height=6-abs(dx);
            for (int dz=-3;dz<=3;dz++)
                put(x+dx,height,z+dz,dz%3==0?ORANGE_WOOL:WHITE_WOOL);
            if (abs(dx)==3) fill(x+dx,1,z-2,x+dx,2,z+2,SPRUCE_PLANKS);
            if (abs(dx)==2) for (int end:new int[]{-3,3}) pier(x+dx,z+end,1,3,SPRUCE_LOG);
        }
        for (int end:new int[]{-3,3}) {
            fill(x-1,4,z+end,x+1,4,z+end,SPRUCE_WOOD);
            put(x,5,z+end,STRIPPED_SPRUCE_LOG);
        }
        fill(x,6,z-4,x,6,z+4,SPRUCE_WOOD);
        put(x,7,z+4,LANTERN);
    }
}
