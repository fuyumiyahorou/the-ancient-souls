package dev.theancientsouls.adventure.frontier;

import static java.lang.Math.abs;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.Blocks.*;

final class TideCourtPlan extends FrontierPlan {
    @Override void draw() {
        // Four shallow reflecting pools have a solid bed and a continuous dry rim.
        // No moving water drains into the outer terrain.
        for (int x=-11;x<=11;x++) for (int z=-11;z<=11;z++) {
            int a=abs(x),b=abs(z);
            if (a+b>19) continue;
            boolean pool=(a>=3 && a<=6 && b>=6 && b<=8)
                    || (x>=7 && x<=9 && b<=2) || (x<=-7 && x>=-9 && z<=-3 && z>=-5);
            if (pool) {
                put(x,0,z,(a+b)%5==0?SEA_LANTERN:PRISMARINE);
                put(x,1,z,WATER);
            } else put(x,1,z,a==2 || b==3?DARK_PRISMARINE:worn(x,z,PRISMARINE_BRICKS,PRISMARINE));
        }
        stairs(0,0,12,NORTH,1,PRISMARINE_BRICK_STAIRS,PRISMARINE_BRICKS);
        stairs(-12,0,0,EAST,1,PRISMARINE_STAIRS,PRISMARINE);
        // A raised dais approached on two axes leaves a dry ring to flank it.
        for (int x=-5;x<=4;x++) for (int z=-5;z<=3;z++) {
            if (abs(x)+abs(z+1)>7) continue;
            pier(x,z,2,3,PRISMARINE);
            put(x,4,z,abs(x)==3 || z==-4?DARK_PRISMARINE:PRISMARINE_BRICKS);
        }
        stairs(0,1,6,NORTH,3,PRISMARINE_BRICK_STAIRS,PRISMARINE_BRICKS);
        stairs(-8,1,0,EAST,3,DARK_PRISMARINE_STAIRS,DARK_PRISMARINE);
        for (int s:new int[]{-1,1}) {
            // Eroded colonnades and the surviving half of a transverse arch.
            for (int z:new int[]{-7,-2,2,7}) {
                int h=alternate((z+7)/4+(s>0?4:0))?5:8;
                pier(10*s,z,2,h,PRISMARINE_BRICKS);
                put(10*s,h+1,z,DARK_PRISMARINE);
                put(10*s,h+2,z,SEA_LANTERN);
            }
            for (int z:new int[]{-4,2}) {
                pier(3*s,z,5,10,DARK_PRISMARINE);
                put(3*s,6,z,SEA_LANTERN);
                put(3*s,10,z,PRISMARINE_BRICKS);
                put(2*s,10,z,PRISMARINE_BRICKS);
                put(2*s,11,z,PRISMARINE);
            }
            pier(4*s,10,2,4,DARK_PRISMARINE);
            put(4*s,5,10,SEA_LANTERN);
            put(4*s,2,9,PRISMARINE);
            fill(3*s,11,-5,3*s,11,3,DARK_PRISMARINE);
            fill(3*s,12,-3,3*s,12,1,PRISMARINE_BRICKS);
            put(3*s,13,-1,SEA_LANTERN);
            // Three prongs rise behind the altar.
            pier(3*s,-10,2,13,PRISMARINE_BRICKS);
            pier(3*s,-10,14,15,DARK_PRISMARINE);
            put(3*s,16,-10,SEA_LANTERN);
            put(2*s,9,-10,PRISMARINE_BRICKS);
            put(s,8,-10,PRISMARINE_BRICKS);
        }
        for (int z:new int[]{-4,2}) {
            fill(-1,11,z,1,11,z,PRISMARINE_BRICKS);
            put(0,10,z,SEA_LANTERN);
        }
        pier(0,-10,2,17,DARK_PRISMARINE);
        put(0,18,-10,SEA_LANTERN);
        fill(-3,10,-10,3,10,-10,DARK_PRISMARINE);
        guard(0,0,2,10);
        guard(1,6,2,4);
        guard(2,-8,2,3);
        guard(3,-6,2,-10);
        guard(4,6,2,-10);
        guard(5,0,5,-2);
        loot(0,-6,2,10);
        loot(1,9,2,-6);
        loot(2,0,5,-5);
    }
}
