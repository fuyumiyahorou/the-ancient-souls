package dev.theancientsouls.delve;

import static net.minecraft.world.level.block.Blocks.*;

import java.util.function.IntBinaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Both measurements are relative to the first maze floor. A zero crown leaves the centre buried. */
record DelveApproach(int depth,int crown) {
    DelveApproach {
        if (depth<10 || depth>17 || crown!=0 && (crown<9 || Math.abs(crown-depth)>3))
            throw new IllegalArgumentException("Invalid delve terrace");
    }

    // Use generator columns only. Leave at least three blocks of cover over the ceiling, including
    // on the downhill side. The first flight has ten steps; the other can take up another seven.
    @Nullable static DelveApproach survey(int surface,int sea,IntBinaryOperator ground) {
        if (surface<sea || Math.abs(ground.applyAsInt(0,-7)-surface)>1) return null;
        for (int x:new int[]{-6,6}) for (int z:new int[]{-5,0,5}) {
            int y=ground.applyAsInt(x,z);
            if (y<sea || Math.abs(y-surface)>3) return null;
        }
        int low=surface,high=surface,middle=surface;
        for (int x=-8;x<=56;x+=16) for (int z=-8;z<=56;z+=16) {
            int y=ground.applyAsInt(x,z);
            if (y<sea-2 || surface-y>8 || y-surface>18) return null;
            low=Math.min(low,y);
            high=Math.max(high,y);
            if (x==24 && z==24) middle=y;
        }
        int depth=Math.max(10,surface+9-low);
        if (high-low>6 || Math.abs(middle-surface)>3) return new DelveApproach(depth,0);
        for (int x:new int[]{17,24,31}) for (int z:new int[]{17,24,31}) {
            if (x==24 && z==24) continue;
            int y=ground.applyAsInt(x,z);
            if (y<sea || Math.abs(y-middle)>2) return new DelveApproach(depth,0);
        }
        return new DelveApproach(depth,depth+middle-surface);
    }

    private static BlockState stair(Block block,Direction uphill,boolean inverted) {
        return block.defaultBlockState().setValue(StairBlock.FACING,uphill)
                .setValue(StairBlock.HALF,inverted?Half.TOP:Half.BOTTOM);
    }

    private static void put(WorldGenLevel level,BoundingBox clip,BlockPos at,BlockState block) {
        if (!clip.isInside(at) || block.isAir() && level.getBlockState(at).isAir()) return;
        level.setBlock(at,block,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
    }

    // The north portico, dry ladder, two-wide switchback and its entire retaining wall are in
    // the start chunk. The lower flight passes under the portico, clear of both inter-floor ladders.
    void gate(WorldGenLevel level,BoundingBox clip,BlockPos mouth,long seed) {
        for (int x=-6;x<=7;x++) for (int z=-7;z<=6;z++) {
            if (Math.abs(x)+Math.abs(z)>10 || x==7 && (z<0 || z>3)) continue;
            for (int y=-depth-1;y<=10;y++) {
                var state=gateBlock(x,y,z,seed);
                if (state!=null) put(level,clip,mouth.offset(x,y,z),state);
            }
        }
    }

    @Nullable BlockState gateBlock(int x,int y,int z,long seed) {
        if (x==0 && (z==0 || z==1) && y<=0) return null;
        int a=Math.abs(x);
        boolean down=z>=2 && z<=3 && x>=-3 && x<=6;
        boolean turn=x<=-4 && x>=-5 && z>=-3 && z<=3;
        boolean back=z>=-3 && z<=-2 && x>=-3 && x<=depth-14;
        if (y<0) {
            if (down || turn || back) {
                int step=down?x-7:turn?-11:-14-x;
                if (y==step) return turn ? POLISHED_TUFF.defaultBlockState()
                        : stair(TUFF_BRICK_STAIRS,down?Direction.EAST:Direction.WEST,false);
                if (y>step && (down || y<=-4)) return AIR.defaultBlockState();
                if (y==step-1) return DEEPSLATE_BRICKS.defaultBlockState();
            }
            if (y==-1) return (a==1 && z<0 ? WAXED_WEATHERED_CUT_COPPER
                    : a+Math.abs(z)>=8 ? MOSSY_STONE_BRICKS : POLISHED_TUFF).defaultBlockState();
            if (x==-6 && y==-9 && Math.abs(z)==2) return OCHRE_FROGLIGHT.defaultBlockState();
            if (z==-4 && y==-5 && a<=2 && x%2==0) return CHISELED_TUFF_BRICKS.defaultBlockState();
            // End every footing on the maze's structural roof, even above a surface cave.
            if (y>=5-depth || x==-6 && Math.abs(z)<=3 || x==-5 && Math.abs(z)==4)
                return TUFF_BRICKS.defaultBlockState();
            return null;
        }
        if (down) return AIR.defaultBlockState();
        boolean tall=(seed&1)==0?x<0:x>0;
        var inward=x<0?Direction.EAST:Direction.WEST;
        if (z==-6 && a==2 && y<2) return (y==0?CHISELED_TUFF_BRICKS:OCHRE_FROGLIGHT).defaultBlockState();
        // Paired receding arches and one broken bell pier mark the north road from a distance.
        if ((z==-4 || z==0) && a<=3) {
            int h=z==-4?6:4;
            if (a==3 && y<h) return (y==0 || y==h-1?CHISELED_DEEPSLATE:
                    y==2?OCHRE_FROGLIGHT:TUFF_BRICKS).defaultBlockState();
            if (a==2 && y==h-2 || a==1 && y==h-1)
                return stair(TUFF_BRICK_STAIRS,inward.getOpposite(),true);
            if (a==2 && y==h-1 || a<=1 && y==h)
                return (a==0?WAXED_CUT_COPPER:DEEPSLATE_TILES).defaultBlockState();
            if (a==0 && y==h-1) return OCHRE_FROGLIGHT.defaultBlockState();
        }
        if ((z==-4 || z==-3) && a>=4 && a<=5) {
            int h=tall ? 8 : crown==0 ? 4 : 5;
            if (y<h) return (y==0 || y==h-1 ? CHISELED_TUFF_BRICKS : y==h-2
                    ? SHROOMLIGHT : y==2 ? WAXED_WEATHERED_CUT_COPPER : POLISHED_DEEPSLATE).defaultBlockState();
            if (y==h) return stair(DEEPSLATE_TILE_STAIRS,a==5?inward:inward.getOpposite(),false);
        }
        if (a==3 && z>-4 && z<0 && y==3) return POLISHED_TUFF.defaultBlockState();
        if (a==4 && z==-2 && y==0) return (tall?STONECUTTER:CRAFTING_TABLE).defaultBlockState();
        if (x==0 && z==1 && y<=2) return (y==2?CHISELED_DEEPSLATE:POLISHED_DEEPSLATE).defaultBlockState();
        if (z==0 && a==1 && y==0) return TUFF_BRICK_WALL.defaultBlockState();
        if (y==0 && (z==1 && x>=-3 && x<=4 || z==4 && x>=-4 && x<=5))
            return (x%3==0?CHISELED_TUFF_BRICKS:TUFF_BRICK_WALL).defaultBlockState();
        if (x==-4 && z>=1 && z<=3 && y<=1)
            return (y==1 && z==2?OCHRE_FROGLIGHT:MOSSY_STONE_BRICKS).defaultBlockState();
        if (a==5 && z==4 && y<3) return (y==2?WAXED_OXIDIZED_CUT_COPPER:TUFF_BRICKS).defaultBlockState();
        if (a<=4 && z==5 && y==0 && x!=0)
            return stair(POLISHED_TUFF_STAIRS,Direction.NORTH,false);
        return AIR.defaultBlockState();
    }

    // A second, independent landmark on level sites. The glass is flush with the upper paving.
    // Light reaches the existing central court without exposing a combatant to the weather.
    void lantern(WorldGenLevel level,BoundingBox clip,DelveSite site) {
        if (crown==0) return;
        var c=site.center();
        for (int x=Math.max(-8,clip.minX()-c.getX());x<=Math.min(8,clip.maxX()-c.getX());x++)
            for (int z=Math.max(-8,clip.minZ()-c.getZ());z<=Math.min(8,clip.maxZ()-c.getZ());z++) {
                if (Math.abs(x)+Math.abs(z)>12) continue;
                for (int y=5;y<=crown+7;y++) put(level,clip,c.offset(x,y,z),lanternBlock(x,y-crown,z));
            }
    }

    static BlockState lanternBlock(int x,int y,int z) {
        int a=Math.abs(x),b=Math.abs(z),r=Math.max(a,b),s=a+b;
        boolean eye=r<=3 && s<=4;
        boolean ring=r==5 && s<=7 || r==4 && s>=6;
        boolean pier=r==5 && s==7;
        if (y<0) {
            if (eye) return (y<-1?AIR:s==0?OCHRE_FROGLIGHT:a==0 || b==0
                    ? WAXED_CUT_COPPER:GLASS).defaultBlockState();
            if (y==-1) return (r==4 || a==0 || b==0 ? POLISHED_TUFF
                    : r>=7 ? MOSSY_STONE_BRICKS : TUFF_BRICKS).defaultBlockState();
            return (ring?CHISELED_TUFF_BRICKS:STONE_BRICKS).defaultBlockState();
        }
        if (pier && y<4) return (y==2?OCHRE_FROGLIGHT:y==0?CHISELED_TUFF_BRICKS:POLISHED_DEEPSLATE).defaultBlockState();
        if (r==5 && s==6 && y==3) return stair(TUFF_BRICK_STAIRS,
                a>b?(z>0?Direction.SOUTH:Direction.NORTH):(x>0?Direction.EAST:Direction.WEST),true);
        if (ring && y==4) return (pier?CHISELED_DEEPSLATE:TUFF_BRICKS).defaultBlockState();
        if (ring && y==5) return (s==5?WAXED_CUT_COPPER:WAXED_WEATHERED_CUT_COPPER).defaultBlockState();
        if (pier && y==6) return DEEPSLATE_TILE_SLAB.defaultBlockState();
        if (r==6 && s==8 && y==0) return stair(STONE_BRICK_STAIRS,
                a>b?(x>0?Direction.WEST:Direction.EAST):(z>0?Direction.NORTH:Direction.SOUTH),false);
        return AIR.defaultBlockState();
    }
}
