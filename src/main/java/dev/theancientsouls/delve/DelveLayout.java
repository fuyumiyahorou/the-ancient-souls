package dev.theancientsouls.delve;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import static net.minecraft.world.level.block.Blocks.*;

/** Reconstruct the same plan for each clipped piece; never query surrounding terrain or another chunk. */
public final class DelveLayout {
    private DelveLayout() {}

    @FunctionalInterface
    interface Writer { void put(BlockPos pos,BlockState state,int rank); }

    public static void build(WorldGenLevel level,BoundingBox clip,DelveSite site) {
        build(level,clip,site,site.stage());
    }

    static void build(WorldGenLevel level,BoundingBox clip,DelveSite site,int rewardStage) {
        build(level,clip,site,rewardStage,true);
    }

    static void build(WorldGenLevel level,BoundingBox clip,DelveSite site,int rewardStage,boolean carved) {
        draw(clip,site,rewardStage>0,carved,(pos,state,rank)->{
            if (level.isOutsideBuildHeight(pos) || !level.ensureCanWrite(pos)) return;
            if (level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE) && state.hasBlockEntity())
                DelveRooms.initialize(level,pos,site,rank,rewardStage);
        });
    }

    static void draw(BoundingBox clip,DelveSite site,Writer writer) {
        draw(clip,site,true,writer);
    }

    static void draw(BoundingBox clip,DelveSite site,boolean expanded,Writer writer) {
        draw(clip,site,expanded,expanded,writer);
    }

    private static void draw(BoundingBox clip,DelveSite site,boolean expanded,boolean carved,Writer writer) {
        var center=site.center();
        int left=Math.max(-32,clip.minX()-center.getX()),right=Math.min(32,clip.maxX()-center.getX());
        int north=Math.max(-32,clip.minZ()-center.getZ()),south=Math.min(32,clip.maxZ()-center.getZ());
        if (left>right || north>south) return;
        var cursor=new BlockPos.MutableBlockPos();
        for (int rank=1;rank<=site.stage();rank++) {
            var floor=site.floor(rank);
            int bottom=Math.max(-1,clip.minY()-floor.getY());
            int top=Math.min(rank==1 ? 5 : 6,clip.maxY()-floor.getY());
            if (bottom>top) continue;
            var maze=new DelveMaze(site.seed(),rank,carved);
            for (int z=north;z<=south;z++) for (int x=left;x<=right;x++) {
                // DelvePiece owns the surface shaft and backing all the way down to the first landing.
                boolean entry=rank==1 && x==-24 && (z==-24 || z==-23);
                int variant=maze.variation(x,z);
                for (int y=bottom;y<=top;y++) {
                    if (entry && y>=0) continue;
                    var state=expanded ? DelveRooms.branch(maze,x,y,z) : null;
                    if (state==null && carved && y>=0 && y<=4 && maze.walk(x,z))
                        state=DelveRooms.arcade(rank,x,y,z);
                    if (state==null) state=state(maze,site.stage(),x,y,z,variant);
                    if (state!=null) writer.put(cursor.setWithOffset(floor,x,y,z),state,rank);
                }
            }
        }
    }

    static int shaft(int upper) { return upper==1 ? -27 : -21; }

    private static BlockState state(DelveMaze maze,int stage,int x,int y,int z,int variant) {
        int rank=maze.rank;
        // Each seam has one owner. The lower hall supplies its ceiling and the sealed rock collar;
        // the upper hall supplies the top rung in its floor.
        if ((rank>1 && y>=0 && x==shaft(rank-1)) || (rank<stage && y==-1 && x==shaft(rank))) {
            if (z==-24) return LADDER.defaultBlockState().setValue(LadderBlock.FACING,Direction.NORTH);
            if (z==-23) return CHISELED_STONE_BRICKS.defaultBlockState();
        }
        if (y==6) return Math.abs(x-shaft(rank-1))<=1 && Math.abs(z+24)<=1
                ? STONE_BRICKS.defaultBlockState() : null;
        if (y==-1) return DelveRooms.floor(maze,x,z,variant);
        if (y==5) return DelveRooms.vault(maze,x,z);
        if (!maze.walk(x,z)) return DelveRooms.wall(maze,x,y,z,variant);
        return DelveRooms.furnishing(rank,x,y,z);
    }
}
