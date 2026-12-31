package dev.theancientsouls.adventure.frontier;

import net.minecraft.util.RandomSource;
import static java.lang.Math.abs;
import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.Blocks.*;

/** A ground-level dungeon. A random spanning tree keeps all twenty outer rooms
 * connected. A few cross passages and the high altar give alternative paths. */
final class StoneLabyrinthPlan extends FrontierPlan {
    private static final int SPACING=5;

    @Override void draw() {
        var random=RandomSource.create(seed);
        int[] groups=new int[25],edges=new int[50];
        int count=0;
        for (int i=0;i<25;i++) {
            if (!room(i)) continue;
            groups[i]=i;
            int x=(i%5-2)*SPACING,z=(i/5-2)*SPACING;
            chamber(x,z,random.nextInt(3));
            if (i%5!=4 && room(i+1)) edges[count++]=2*i;
            if (i<20 && room(i+5)) edges[count++]=2*i+1;
        }
        int shortcuts=3;
        while (count>0) {
            int pick=random.nextInt(count),edge=edges[pick];
            edges[pick]=edges[--count];
            int from=edge/2;
            boolean south=edge%2!=0;
            int a=groups[from],b=groups[from+(south?5:1)];
            if (a==b) {
                if (shortcuts==0) continue;
                shortcuts--;
            } else {
                for (int i=0;i<groups.length;i++) if (groups[i]==b) groups[i]=a;
            }
            passage((from%5-2)*SPACING+(south?0:3),(from/5-2)*SPACING+(south?3:0),south);
        }
        passage(0,13,true);
        passage(-12,0,false);
        passage(13,0,false);
        passage(0,-12,true);
        // Two opposing stairs cross the centre above the lower gallery network.
        fill(-2,1,-2,3,3,3,CHISELED_STONE_BRICKS);
        fill(-1,3,-1,2,3,2,SMOOTH_STONE);
        for (int z:new int[]{-2,3}) {
            fill(-1,4,z,1,7,z,AIR);
            for (int x:new int[]{-2,3}) {
                pier(x,z,4,9,TUFF_BRICKS);
                put(x,7,z,CHISELED_TUFF_BRICKS);
                put(x,10,z,SEA_LANTERN);
                put(x,11,z,CHISELED_TUFF);
            }
        }
        // The western and eastern faces of the shrine are lintels, not extra corridors.
        for (int x:new int[]{-2,3}) {
            fill(x,4,-1,x,6,2,AIR);
            fill(x,9,-1,x,9,2,POLISHED_TUFF);
        }
        // A sealed vault over the second step would leave no headroom for the last jump.
        fill(-1,5,4,1,5,5,AIR);
        fill(-1,5,-4,1,5,-3,AIR);
        stairs(0,0,5,NORTH,3,STONE_BRICK_STAIRS,STONE_BRICKS);
        stairs(0,0,-4,SOUTH,3,STONE_BRICK_STAIRS,STONE_BRICKS);
        for (int z:new int[]{-2,3}) {
            fill(-1,8,z,2,8,z,TUFF_BRICKS);
            put(0,8,z,SEA_LANTERN);
        }
        guard(0,0,1,10);
        guard(1,-5,1,5);
        guard(2,10,1,0);
        guard(3,-5,1,-5);
        guard(4,5,1,-5);
        guard(5,0,4,0);
        loot(0,5,1,10);
        loot(1,10,1,4);
        loot(2,2,4,0);
    }

    private static boolean room(int index) {
        return index!=12 && !(abs(index%5-2)==2 && abs(index/5-2)==2);
    }

    private void chamber(int x,int z,int style) {
        for (int dx=-2;dx<=3;dx++) for (int dz=-2;dz<=3;dz++) {
            int a=x+dx,b=z+dz;
            put(a,0,b,worn(a,b,POLISHED_TUFF,MOSSY_STONE_BRICKS));
            boolean end=dx==-2 || dx==3,side=dz==-2 || dz==3;
            if (end && side) {
                int h=5+Math.floorMod(a+b+style,3);
                pier(a,b,1,h,TUFF_BRICKS);
                put(a,3,b,CHISELED_TUFF);
                put(a,h+1,b,CHISELED_TUFF_BRICKS);
                if (style==0) put(a,h+2,b,LANTERN);
            } else if (end || side) {
                pier(a,b,1,4,worn(a,b,STONE_BRICKS,MOSSY_STONE_BRICKS));
                put(a,5,b,TUFF_BRICKS);
            } else if (style==1 || style==2 && (dx==-1 || dz==2)) {
                // Collapsed roofs expose some vaults. A recessed lamp marks each intact one.
                put(a,5,b,dx==0 && dz==0?SEA_LANTERN:POLISHED_TUFF);
            }
        }
    }

    private void passage(int x,int z,boolean south) {
        for (int side=-1;side<=1;side++) {
            int a=x+(south?side:0),b=z+(south?0:side);
            pier(a,b,1,3,AIR);
            put(a,4,b,side==0?CHISELED_TUFF_BRICKS:POLISHED_TUFF);
            put(a,0,b,SMOOTH_STONE);
        }
    }
}
