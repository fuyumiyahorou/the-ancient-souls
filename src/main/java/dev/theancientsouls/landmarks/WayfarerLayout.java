package dev.theancientsouls.landmarks;

import dev.theancientsouls.travel.Travel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.Blocks.*;

/** A beacon court with a map room, climbing shaft, sheltered forge and separate arrival portico. */
final class WayfarerLayout {
    private record Palette(Block wall, Block broken, Block base, Block trim, Block timber,
                           Block slab, Block boards, Block stair, Block railing) {}
    private final WorldGenLevel level;
    private final BlockPos origin;
    private final WayfarerRuin.Climate climate;
    private final Palette p;

    private WayfarerLayout(WorldGenLevel level, BlockPos origin, WayfarerRuin.Climate climate) {
        this.level=level;
        this.origin=origin;
        this.climate=climate;
        p=switch (climate) {
            case TEMPERATE -> new Palette(STONE_BRICKS,MOSSY_STONE_BRICKS,COBBLESTONE,STONE_BRICK_SLAB,
                    STRIPPED_OAK_LOG,OAK_SLAB,OAK_PLANKS,OAK_STAIRS,OAK_FENCE);
            case HOT -> new Palette(CUT_SANDSTONE,SANDSTONE,SMOOTH_SANDSTONE,CUT_SANDSTONE_SLAB,
                    STRIPPED_ACACIA_LOG,ACACIA_SLAB,ACACIA_PLANKS,ACACIA_STAIRS,ACACIA_FENCE);
            case COLD -> new Palette(DEEPSLATE_BRICKS,CRACKED_DEEPSLATE_BRICKS,COBBLED_DEEPSLATE,DEEPSLATE_BRICK_SLAB,
                    STRIPPED_SPRUCE_LOG,SPRUCE_SLAB,SPRUCE_PLANKS,SPRUCE_STAIRS,SPRUCE_FENCE);
        };
    }

    private void put(int x,int y,int z,BlockState state) {
        if (Math.abs(x)>4 || Math.abs(z)>4 || y<0 || y>10)
            throw new IllegalArgumentException("Wayfarer layout exceeded its 9x9 footprint");
        level.setBlock(origin.offset(x,y,z),state,Block.UPDATE_CLIENTS);
    }
    private void put(int x,int y,int z,Block block) { put(x,y,z,block.defaultBlockState()); }
    private void post(int x,int z,int top) {
        put(x,0,z,p.base);
        for(int y=1;y<=top;y++)put(x,y,z,y==1?p.wall:p.timber);
    }

    static void build(WorldGenLevel level, BlockPos origin, WayfarerRuin.Climate climate) {
        var site=new WayfarerLayout(level,origin,climate);
        site.archive();
        site.porch();
        site.beacon();
    }

    // A walk-through gallery under the lookout. The north-facing ladder is reached
    // from either side of the fire shaft, avoiding a dead end behind the hearth.
    private void archive() {
        for(int x=-4;x<=4;x++) {
            for(int z=-4;z<=-1;z++) {
                put(x,0,z,Math.abs(x)==4 || z==-4?p.base:p.boards);
                if(z==-4 || Math.abs(x)==4) {
                    put(x,1,z,p.wall);
                    put(x,2,z,Math.abs(x)==2 || z==-2 ? CYAN_STAINED_GLASS:p.broken);
                    put(x,3,z,p.wall);
                }
                if(x!=0 || z!=-1)put(x,4,z,x==0 || z==-4?p.wall:p.boards);
            }
            put(x,3,-1,p.timber.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.X));
        }
        // Leave the whole ladder column open, including its exit onto the roof.
        for(int x:new int[]{-4,-1,1,4}) {
            post(x,-4,4);
            post(x,-1,3);
        }
        for(int x:new int[]{-3,3}) {
            put(x,1,-3,x<0?CARTOGRAPHY_TABLE:CRAFTING_TABLE);
            put(x,2,-3,x<0?LANTERN:FLOWER_POT);
            put(x,1,-2,p.stair.defaultBlockState().setValue(StairBlock.FACING,x<0?Direction.WEST:Direction.EAST));
        }
        // A flat crenellated parapet in the desert, two pitched ends in the snow,
        // and a half-fallen wood balustrade in mild regions.
        for(int x=-4;x<=4;x++) {
            if(climate==WayfarerRuin.Climate.HOT)put(x,5,-4,(x&1)==0?p.wall:p.trim);
            else put(x,5,-4,x==0 || Math.abs(x)==4?p.timber:p.railing);
        }
        for(int side:new int[]{-1,1})for(int z=-3;z<=-1;z++) {
            put(4*side,5,z,p.railing);
            if(climate==WayfarerRuin.Climate.COLD) {
                put(4*side,6,z,p.stair.defaultBlockState().setValue(StairBlock.FACING,side<0?Direction.EAST:Direction.WEST));
                put(3*side,6,z,p.boards);
                put(3*side,7,z,p.slab);
                put(2*side,6,z,p.slab);
            }
        }
        for(int side:new int[]{-1,1}) {
            put(2*side,5,-1,p.railing);
            put(3*side,5,-1,p.timber);
        }
    }

    private void porch() {
        for(int side:new int[]{-1,1}) {
            post(4*side,0,4);
            post(4*side,3,4);
            for(int z=0;z<=3;z++) {
                put(4*side,4,z,p.timber.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z));
                if(z>0 && z<3) {
                    put(4*side,1,z,p.broken);
                    put(4*side,2,z,p.railing);
                }
                for(int dx=2;dx<=4;dx++) {
                    var roof=climate==WayfarerRuin.Climate.HOT?((z&1)==1?CYAN_WOOL:WHITE_WOOL):p.slab;
                    put(side*dx,5,z,roof);
                }
            }
            for(int dx=2;dx<=3;dx++)put(side*dx,4,3,p.timber.defaultBlockState()
                    .setValue(RotatedPillarBlock.AXIS,Direction.Axis.X));
            put(3*side,3,3,LANTERN.defaultBlockState().setValue(LanternBlock.HANGING,true));
            put(3*side,0,2,p.base);
            put(2*side,0,2,p.base);
            put(4*side,1,4,p.trim);
            put(2*side,1,4,p.trim);
        }
        // Preserve the legacy cache, facing furnace, eastern landing and southern entry.
        put(-3,1,2,Travel.WAYSTONE.get());
        put(-3,1,1,p.stair.defaultBlockState().setValue(StairBlock.FACING,Direction.NORTH));
        put(3,0,1,p.base);
        put(3,1,1,FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING,Direction.WEST));
        for(int y=2;y<=5;y++)put(3,y,1,y==4?p.broken:p.wall);
        put(3,6,1,p.trim);
    }

    private void beacon() {
        for(int y=0;y<=7;y++)put(0,y,0,y==0?p.base:y==3 || y==6?p.broken:p.wall);
        for(int y=1;y<=5;y++)put(0,y,-1,LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.NORTH));
        for(int side:new int[]{-1,1}) {
            for(int y=1;y<=5;y++)put(side,y,0,y==3?CYAN_TERRACOTTA:p.wall);
            put(side,6,0,p.trim);
        }
        put(0,1,1,p.base);
        put(0,2,1,CHISELED_STONE_BRICKS);
        put(0,3,1,p.trim);
        for(var face:Direction.Plane.HORIZONTAL)put(face.getStepX(),7,face.getStepZ(),p.trim);
        put(0,8,0,CYAN_GLAZED_TERRACOTTA);
        put(0,9,0,CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,true));
    }
}
