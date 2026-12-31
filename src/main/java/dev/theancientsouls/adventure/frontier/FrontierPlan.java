package dev.theancientsouls.adventure.frontier;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static net.minecraft.world.level.block.Blocks.*;

/** Layers may overlap while drawing. Resolve them here so a world position is written
 * at most once. All decisions, including broken edges, depend only on the site seed. */
abstract class FrontierPlan {
    private static final int R=FrontierSite.RADIUS, WIDTH=2*R+1, HEIGHT=FrontierSite.HEIGHT+1;
    private final BlockState[] blocks=new BlockState[WIDTH*WIDTH*HEIGHT];
    private record Point(int x,int y,int z) {}
    private final Point[] guards=new Point[6], caches=new Point[3];
    long seed;

    abstract void draw();

    final void build(long seed,FrontierLayout.Sink sink) {
        this.seed=seed;
        draw();
        for (int y=0,i=0;y<HEIGHT;y++) for (int z=-R;z<=R;z++) for (int x=-R;x<=R;x++,i++)
            if (blocks[i]!=null) sink.block(x,y,z,blocks[i]);
        for (int i=0;i<caches.length;i++) {
            var p=caches[i];
            sink.loot(p.x,p.y,p.z,i);
        }
        for (int i=0;i<guards.length;i++) {
            var p=guards[i];
            sink.guard(p.x,p.y,p.z,i);
        }
    }

    // Guard indices 2 and 4 are optional reinforcements. All positions stay clear at every stage.
    final void guard(int index,int x,int y,int z) { guards[index]=new Point(x,y,z); }
    final void loot(int index,int x,int y,int z) { caches[index]=new Point(x,y,z); }

    final void put(int x,int y,int z,BlockState state) {
        if (x < -R || x>R || z < -R || z>R || y<0 || y>=HEIGHT)
            throw new IllegalArgumentException("Outside frontier site at "+x+","+y+","+z);
        blocks[(y*WIDTH+z+R)*WIDTH+x+R]=state;
    }

    final void put(int x,int y,int z,Block block) { put(x,y,z,block.defaultBlockState()); }

    final void fill(int x0,int y0,int z0,int x1,int y1,int z1,Block block) {
        for (int z=z0;z<=z1;z++) for (int x=x0;x<=x1;x++) for (int y=y0;y<=y1;y++)
            put(x,y,z,block);
    }

    final void pier(int x,int z,int bottom,int top,Block block) {
        for (int y=bottom;y<=top;y++) put(x,y,z,block);
    }

    /** A three-wide flight. y is the lower landing height. Both landings are outside the flight. */
    final void stairs(int x,int y,int z,Direction up,int count,Block stair,Block stone) {
        var tread=stair.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,up);
        for (int n=0;n<count;n++) {
            for (int side=-1;side<=1;side++) {
                int sx=x+side*up.getStepZ(),sz=z+side*up.getStepX();
                pier(sx,sz,y+1,y+n,stone);
                put(sx,y+n+1,sz,tread);
            }
            x+=up.getStepX();
            z+=up.getStepZ();
        }
    }

    final void lamp(int x,int y,int z,Block post) {
        pier(x,z,y+1,y+2,post);
        put(x,y+3,z,LANTERN);
    }

    final boolean alternate(int bit) { return (seed & (1L<<bit))!=0; }

    final Block worn(int x,int z,Block plain,Block weathered) {
        long h=seed+x*341873128712L+z*132897987541L;
        h=(h^(h>>>30))*0xbf58476d1ce4e5b9L;
        return (h>>>61)<2?weathered:plain;
    }
}
