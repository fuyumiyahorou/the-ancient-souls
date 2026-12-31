package dev.theancientsouls.adventure.frontier;

import static java.lang.Math.abs;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.Blocks.*;

final class BelfryPlan extends FrontierPlan {
    @Override void draw() {
        // The two galleries can be approached through the cemetery or the west stair.
        for (int z=-12;z<=12;z++) for (int x=-11;x<=11;x++)
            if (abs(x)<=2 || abs(z+4)<=2 || abs(x)+abs(z+4)<=9)
                put(x,0,z,worn(x,z,DEEPSLATE_BRICKS,CRACKED_DEEPSLATE_BRICKS));
        for (int side:new int[]{-1,1}) {
            for (int z:new int[]{-11,-7,-3,3,7,11}) {
                int x=side*(alternate((z+11)/4)?11:12);
                pier(x,z,1,2,POLISHED_BLACKSTONE_BRICKS);
                put(x,3,z,CHISELED_POLISHED_BLACKSTONE);
                if (side<0 || z!=-7) put(x-side,1,z,MOSSY_COBBLESTONE);
                if (z==-11 || z==11) put(x,4,z,SOUL_LANTERN);
            }
            for (int z:new int[]{-9,-4,1,4}) {
                pier(side*4,z,1,5,DEEPSLATE_TILES);
                put(side*4,3,z,CHISELED_DEEPSLATE);
            }
            pier(3*side,11,1,4,DEEPSLATE_BRICKS);
            put(3*side,5,11,SOUL_LANTERN);
            put(3*side,2,11,PURPLE_TERRACOTTA);
            fill(7*side,1,6,7*side,2,8,STONE_BRICKS);
            put(7*side,2,7,CHISELED_STONE_BRICKS);
        }
        // Vaulted nave beneath the bell. Never place stairs on the crypt's head space.
        for (int z=-8;z<=3;z++) for (int s:new int[]{-1,1})
            put(s*3,4,z,DEEPSLATE_BRICKS);
        stairs(0,0,10,NORTH,5,DEEPSLATE_BRICK_STAIRS,DEEPSLATE_BRICKS);
        stairs(-8,0,3,NORTH,5,STONE_BRICK_STAIRS,MOSSY_STONE_BRICKS);
        for (int z=-9;z<=5;z++) for (int x=-5;x<=5;x++)
            if (abs(x)+abs(z+2)<=10) put(x,5,z,POLISHED_DEEPSLATE);
        fill(-10,5,-7,-3,5,-2,STONE_BRICKS);
        fill(4,5,-7,7,5,4,DEEPSLATE_BRICKS);
        for (int x:new int[]{-10,-6}) for (int z:new int[]{-7,-2}) pier(x,z,1,6,MOSSY_STONE_BRICKS);
        for (int z:new int[]{-8,-4,0,4}) pier(7,z,1,5,DEEPSLATE_BRICKS);
        for (int x=-9;x<=-6;x++) put(x,6,-7,POLISHED_DEEPSLATE);
        put(-7,6,-6,CHISELED_DEEPSLATE);
        put(-7,7,-6,SOUL_LANTERN);

        stairs(6,5,2,NORTH,5,DEEPSLATE_TILE_STAIRS,DEEPSLATE_TILES);
        fill(3,10,-7,7,10,-3,DEEPSLATE_TILES);
        for (int z=-8;z<=0;z++) for (int x=-4;x<=4;x++)
            if (abs(x)+abs(z+4)<=7) put(x,10,z,POLISHED_DEEPSLATE);
        for (int s:new int[]{-1,1}) for (int z:new int[]{-8,0}) {
            int x=3*s;
            pier(x,z,6,15,DEEPSLATE_BRICKS);
            for (int y:new int[]{6,10,14}) put(x,y,z,CHISELED_DEEPSLATE);
            pier(x,z,16,17,POLISHED_BLACKSTONE);
            put(x,18,z,SOUL_LANTERN);
        }
        for (int z=-7;z<0;z++) {
            put(-4,11,z,DEEPSLATE_BRICKS);
            if (abs(z+4)>1) put(4,11,z,DEEPSLATE_BRICKS);
        }
        // Bell with a single clapper over a clear three-block fighting floor.
        for (int x:new int[]{-3,3}) fill(x,15,-7,x,15,-1,STRIPPED_DARK_OAK_WOOD);
        fill(-3,15,-4,3,15,-4,DARK_OAK_WOOD);
        pier(0,-4,16,18,STRIPPED_DARK_OAK_LOG);
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            if (x==0 && z==0) put(0,14,-4,CHISELED_POLISHED_BLACKSTONE);
            else put(x,14,z-4,YELLOW_TERRACOTTA);
            if (abs(x)+abs(z)<=1) put(x,15,z-4,ORANGE_TERRACOTTA);
        }
        for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
            int d=Math.max(abs(x),abs(z));
            if (abs(x)+abs(z)>8) continue;
            int y=16+(5-d)*3/5;
            put(x,y,z-4,d==5?POLISHED_BLACKSTONE:d==2?PURPLE_TERRACOTTA:DEEPSLATE_TILES);
        }
        put(0,20,-4,SOUL_LANTERN);
        guard(0,5,1,9);
        guard(1,0,6,2);
        guard(2,-8,6,-4);
        guard(3,9,1,-6);
        guard(4,0,1,-4);
        guard(5,0,11,-4);
        loot(0,9,1,7);
        loot(1,-9,6,-6);
        loot(2,0,11,-7);
    }
}
