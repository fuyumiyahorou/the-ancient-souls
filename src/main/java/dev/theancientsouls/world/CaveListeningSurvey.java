package dev.theancientsouls.world;

import java.util.Arrays;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Follow dry, walkable seams between the surface and a natural roof, nearest first. */
final class CaveListeningSurvey {
    static final int RADIUS=64;
    private static final int MISSING=Integer.MIN_VALUE;
    private static final int[] DX={1,0,-1,0}, DZ={0,1,0,-1};
    private static final int[] ORDER=distances();
    private static final int CACHE_RADIUS=(RADIUS+16)/16;
    private static final int WIDTH=CACHE_RADIUS*2+1;
    private final LevelChunk[] loaded=new LevelChunk[WIDTH*WIDTH];
    private final boolean[] checked=new boolean[loaded.length];
    private final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
    private final long[] frontier=new long[96];
    final BlockPos origin;
    private int index;
    private BlockPos entrance;

    CaveListeningSurvey(BlockPos origin) { this.origin=origin.immutable(); }
    BlockPos entrance() { return entrance; }

    // Distances in the high bits, signed X and Z in the low bytes. No per-scan sort or square roots.
    private static int[] distances() {
        int[] offsets=new int[(2*RADIUS+1)*(2*RADIUS+1)];
        int n=0;
        for (int x=-RADIUS;x<=RADIUS;x++) for (int z=-RADIUS;z<=RADIUS;z++) {
            int d=x*x+z*z;
            if (d<=RADIUS*RADIUS) offsets[n++]=(d<<16)|((x&255)<<8)|(z&255);
        }
        Arrays.sort(offsets,0,n);
        return Arrays.copyOf(offsets,n);
    }

    private LevelChunk chunk(ServerLevel level,int x,int z) {
        int cx=x>>4,cz=z>>4;
        int dx=cx-(origin.getX()>>4),dz=cz-(origin.getZ()>>4);
        if (Math.abs(dx)>CACHE_RADIUS || Math.abs(dz)>CACHE_RADIUS) return null;
        int i=(dx+CACHE_RADIUS)*WIDTH+dz+CACHE_RADIUS;
        if (!checked[i]) {
            checked[i]=true;
            loaded[i]=level.getChunkSource().getChunkNow(cx,cz);
        }
        return loaded[i];
    }

    private int top(ServerLevel level,int x,int z) {
        var chunk=chunk(level,x,z);
        if (chunk==null || !chunk.hasPrimedHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES)) return MISSING;
        return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
    }

    private int surface(ServerLevel level,int x,int z) {
        int y=top(level,x,z);
        if (y==MISSING) return y;
        // Tall grass has two halves. Snow may or may not be counted by the motion heightmap.
        for (int n=0;n<2 && cover(at(level,x,y,z));n++) y--;
        return y;
    }

    private BlockState at(ServerLevel level,int x,int y,int z) {
        var chunk=chunk(level,x,z);
        if (chunk==null || level.isOutsideBuildHeight(y)) return Blocks.BARRIER.defaultBlockState();
        return chunk.getBlockState(cursor.set(x,y,z));
    }

    static boolean ground(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(Blocks.GRAVEL) || state.is(BlockTags.SAND)
                || state.is(Blocks.CLAY) || state.is(Blocks.SNOW_BLOCK);
    }

    static boolean cover(BlockState state) {
        return state.is(Blocks.SNOW) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.DEAD_BUSH);
    }

    private static boolean rock(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.SANDSTONE)
                || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.CALCITE) || state.is(Blocks.DRIPSTONE_BLOCK)
                || state.is(Blocks.TERRACOTTA);
    }

    private static boolean floor(BlockState state) {
        return (rock(state) || ground(state)) && state.getFluidState().isEmpty();
    }

    private static boolean clear(BlockState state) {
        return state.isAir() || cover(state) || state.is(Materials.DRY_BRANCHES.get())
                || state.is(Materials.LOOSE_STONES.get());
    }

    /** One fixed slice. No chunk references or negative cache entries survive a tick. */
    boolean advance(ServerLevel level) {
        if (entrance!=null) return true;
        Arrays.fill(checked,false);
        int probes=0;
        int end=Math.min(index+256,ORDER.length);
        try {
            while (index<end) {
                int offset=ORDER[index++];
                int x=origin.getX()+(byte)(offset>>8), z=origin.getZ()+(byte)offset;
                int y=surface(level,x,z);
                if (y==MISSING) continue;
                // The lip is exposed. At least one neighbour must have room for a player below its surface.
                boolean edge=false;
                for (int i=0;i<4;i++) if (top(level,x+DX[i],z+DZ[i])>=y+3) { edge=true; break; }
                if (!edge || !floor(at(level,x,y,z)) || !clear(at(level,x,y+1,z))
                        || !clear(at(level,x,y+2,z))) continue;
                if (passage(level,x,y,z) && approach(level,x,y,z)) {
                    entrance=new BlockPos(x,y,z);
                    return true;
                }
                if (++probes>=8) break;
            }
            return index==ORDER.length;
        } finally {
            Arrays.fill(loaded,null);
        }
    }

    // A vertical shaft can open onto a walkable cave floor. Only report a mouth if
    // there is also a dry, exposed approach with three consecutive walkable steps.
    private boolean approach(ServerLevel level,int x,int y,int z) {
        for (int dir=0;dir<4;dir++) {
            int last=y;
            for (int step=1;step<=3;step++) {
                int sx=x+DX[dir]*step,sz=z+DZ[dir]*step;
                int sy=surface(level,sx,sz);
                if (sy==MISSING || Math.abs(sy-last)>1 || !floor(at(level,sx,sy,sz))
                        || !clear(at(level,sx,sy+1,sz)) || !clear(at(level,sx,sy+2,sz))) break;
                if (step==3) return true;
                last=sy;
            }
        }
        return false;
    }

    // Every step must have a natural floor, two empty body cells and a solid natural ceiling.
    // Search under the roof only, never across open ground to another distant hole.
    private boolean passage(ServerLevel level,int startX,int startY,int startZ) {
        frontier[0]=BlockPos.asLong(startX,startY,startZ);
        int size=1;
        for (int read=0;read<size;read++) {
            long pos=frontier[read];
            int y=BlockPos.getY(pos);
            for (int dir=0;dir<4;dir++) {
                int x=BlockPos.getX(pos)+DX[dir],z=BlockPos.getZ(pos)+DZ[dir];
                int dx=x-startX,dz=z-startZ;
                int distance=dx*dx+dz*dz;
                if (distance>100 || distance==0) continue;
                int height=top(level,x,z);
                if (height<y+1 || !clear(at(level,x,y+2,z))) continue;
                int ground=y+1;
                while (ground>=y-2 && clear(at(level,x,ground,z))) ground--;
                if (ground<y-2 || height<ground+3 || !floor(at(level,x,ground,z))) continue;
                if (ground>y && (!clear(at(level,x,ground+2,z))
                        || !clear(at(level,BlockPos.getX(pos),ground+2,BlockPos.getZ(pos))))) continue;
                long next=BlockPos.asLong(x,ground,z);
                if (seen(next,size)) continue;
                int roof=ground+3;
                while (roof<=ground+14 && clear(at(level,x,roof,z))) roof++;
                if (roof>ground+14 || !floor(at(level,x,roof,z))) continue;
                if (distance>=36 && solidCover(level,x,roof,z)) return true;
                if (size==frontier.length) return false;
                frontier[size++]=next;
            }
        }
        return false;
    }

    private boolean seen(long pos,int size) {
        for (int i=0;i<size;i++) if (frontier[i]==pos) return true;
        return false;
    }

    private boolean solidCover(ServerLevel level,int x,int roof,int z) {
        boolean stone=false;
        for (int y=roof;y<roof+4;y++) {
            var state=at(level,x,y,z);
            if (!floor(state)) return false;
            stone|=rock(state);
        }
        return stone;
    }
}
