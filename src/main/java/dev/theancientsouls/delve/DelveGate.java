package dev.theancientsouls.delve;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static net.minecraft.world.level.block.Blocks.*;

/** A sunken, north-facing processional stair and a broken double ring above the shaft. */
final class DelveGate {
    private DelveGate() {}

    static void raise(WorldGenLevel level,BoundingBox clip,BlockPos mouth,long seed) {
        int intact=(seed&1)==0?1:-1;
        for (int x=-5;x<=5;x++) for (int z=-5;z<=4;z++) {
            int a=Math.abs(x),b=Math.abs(z);
            if (a+b>7 || z==-5 && a>2) continue;
            var column=mouth.offset(x,0,z);
            if (!clip.isInside(column)) continue;
            // Step down to the first natural footing. Do not backfill a cave below a ridge.
            if (x!=0 || z!=0 && z!=1) {
                for (int d=1;d<=5;d++) {
                    var p=column.below(d);
                    if (!clip.isInside(p) || d>1 && level.getBlockState(p).isSolid()) break;
                    Block floor=d>1?COBBLED_DEEPSLATE:
                            a==1 && z<0?WAXED_WEATHERED_CUT_COPPER:
                            a+b==5 || a+b==6 ? POLISHED_TUFF : TUFF_BRICKS;
                    level.setBlock(p,floor.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
                }
            }
            for (int y=0;y<=5;y++) {
                if (x==0 && (z==0 || z==1) && y==0) continue;
                var p=column.above(y);
                if (!clip.isInside(p)) continue;
                var next=stone(x,y,z,intact);
                if (next.isAir() && level.getBlockState(p).isAir()) continue;
                level.setBlock(p,next,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    private static BlockState stone(int x,int y,int z,int intact) {
        int a=Math.abs(x);
        var inward=x<0?Direction.EAST:Direction.WEST;
        if (z==-5 && a==2 && y<2) return (y==1?SHROOMLIGHT:CHISELED_TUFF_BRICKS).defaultBlockState();
        if (z==-3 || z==2) {
            if (a==3 && y<=3) return (y==1?CHISELED_DEEPSLATE:y==2?SHROOMLIGHT:TUFF_BRICKS).defaultBlockState();
            if (a==2 && y==3) return stair(TUFF_BRICK_STAIRS,inward.getOpposite(),true);
            if (a==2 && y==4) return CHISELED_TUFF_BRICKS.defaultBlockState();
            if (a==1 && y==4) return stair(WAXED_OXIDIZED_CUT_COPPER_STAIRS,inward.getOpposite(),true);
            if (a<=1 && y==5) return (a==0?WAXED_CUT_COPPER:DEEPSLATE_TILES).defaultBlockState();
            if (a==0 && y==4) return SHROOMLIGHT.defaultBlockState();
        }
        if (a==3 && z>-3 && z<2 && y==3) return POLISHED_DEEPSLATE.defaultBlockState();
        if (a==4 && z>=-2 && z<=2) {
            int remaining=x*intact>0?3:Math.abs(z);
            if (y<remaining) return (y==0?MOSSY_STONE_BRICKS:POLISHED_TUFF).defaultBlockState();
            if (y==remaining) return stair(DEEPSLATE_TILE_STAIRS,inward,false);
        }
        if (a==5 && Math.abs(z)==1 && y==0) return stair(TUFF_BRICK_STAIRS,inward,false);
        if (z==1 && a==0 && y<=2) return (y==2?CHISELED_TUFF_BRICKS:POLISHED_DEEPSLATE).defaultBlockState();
        if (z==0 && a==1 && y==0) return TUFF_BRICK_WALL.defaultBlockState();
        if (z==3 && a<=2 && y<2) return (a==0?CHISELED_TUFF_BRICKS:MOSSY_STONE_BRICKS).defaultBlockState();
        if (z==3 && a==0 && y==2) return LANTERN.defaultBlockState();
        if (z==-1 && x==intact*3 && y==0) return STONECUTTER.defaultBlockState();
        if (z==1 && x==intact*3 && y==0) return CRAFTING_TABLE.defaultBlockState();
        if (z==-4 && a==2 && y==0) return stair(POLISHED_TUFF_STAIRS,Direction.SOUTH,false);
        return AIR.defaultBlockState();
    }

    private static BlockState stair(Block block,Direction direction,boolean inverted) {
        return block.defaultBlockState().setValue(StairBlock.FACING,direction)
                .setValue(StairBlock.HALF,inverted?Half.TOP:Half.BOTTOM);
    }
}
