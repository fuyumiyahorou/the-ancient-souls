package dev.theancientsouls.realms;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** One deterministic floor plan per clip. The same graph also drives the optional wayfinder. */
public final class RealmLayout {
    static final int VOID=0,EDGE=1,BRIDGE=2,COOL=3,GALLERY=4,HALL=5;
    private static final int[] STEPS={1,-1,57,-57};
    final RealmSite site;
    final int height;
    private final byte[] tiles=new byte[57*57];

    RealmLayout(RealmSite site) {
        this.site=site;
        height=site.entrance().getY()-site.center().getY();
        boolean alt=site.variant()!=0;
        switch (site.kind()) {
            case 1 -> tide(alt);
            case 2 -> forge(alt);
            case 3 -> stars(alt);
        }
        for (int wing=0;wing<4;wing++) {
            var pos=site.node(wing).subtract(site.center());
            room(pos.getX(),pos.getZ(),wing==3 ? 6 : 4,HALL);
        }
        room(-16,-16,4,HALL);
        // Backing for three controls. Keep a gap in front of the return ladder.
        for (int x=-19;x<=-13;x++) tiles[index(x,-21)]=EDGE;
        for (int z=-27;z<=27;z++) for (int x=-27;x<=27;x++) {
            if (tile(x,z)<BRIDGE) continue;
            for (int dz=-1;dz<=1;dz++) for (int dx=-1;dx<=1;dx++) {
                int i=index(x+dx,z+dz);
                if (tiles[i]==VOID) tiles[i]=EDGE;
            }
        }
    }

    static int index(int x,int z) { return (z+28)*57+x+28; }
    int tile(int x,int z) { return tiles[index(x,z)]; }

    private void room(int x,int z,int radius,int kind) {
        for (int row=z-radius;row<=z+radius;row++) for (int col=x-radius;col<=x+radius;col++) {
            int i=index(col,row);
            tiles[i]=(byte)Math.max(tiles[i],kind);
        }
    }

    private void run(int kind,int... points) {
        int x=points[0],z=points[1];
        for (int i=2;i<points.length;i+=2) {
            int dx=points[i]-x,dz=points[i+1]-z;
            int n=Math.max(Math.abs(dx),Math.abs(dz));
            for (int step=0;step<=n;step++) room(x+Math.round((float)dx*step/n),z+Math.round((float)dz*step/n),1,kind);
            x=points[i];
            z=points[i+1];
        }
    }

    // A ring of sealed air bells. The second plan winds in and out of the peripheral chambers.
    private void tide(boolean alt) {
        for (int d : new int[]{-1,1}) {
            room(0,d*22,3,GALLERY);
            room(d*22,0,3,GALLERY);
        }
        if (!alt) {
            run(BRIDGE,-16,-16,-9,-22,9,-22,16,-16,22,-9,22,9,16,16,9,22,-9,22,-16,16,-22,9,-22,-9,-16,-16);
            run(BRIDGE,0,-22,0,22);
            run(BRIDGE,-22,0,22,0);
        } else {
            run(BRIDGE,-16,-16,-9,-9,0,-22,9,-9,16,-16,22,0,10,5,16,16,0,22,-9,10,-16,16,-22,0,-10,-5,-16,-16);
            run(BRIDGE,-9,-9,0,0,10,5);
            run(BRIDGE,9,-9,0,0,-9,10);
        }
    }

    // Basalt relief route, furnace viaducts and two side yards. Alternate plans exchange east and west.
    private void forge(boolean alt) {
        int m=alt ? -1 : 1;
        run(BRIDGE,-16,-16,16,-16,16,16,-16,16,-16,-16);
        run(BRIDGE,0,-16,0,16);
        run(BRIDGE,-16,0,16,0);
        room(m*23,0,3,GALLERY);
        room(-m*23,8,3,GALLERY);
        run(COOL,-m*16,-14,-m*23,-14,-m*23,14,-m*16,14);
        run(COOL,-m*23,8,-m*8,8,-m*8,0);
        run(BRIDGE,m*16,-8,m*23,-8,m*23,8,m*16,8);
        if (alt) run(BRIDGE,-16,16,-16,23,8,23,8,16);
        else run(BRIDGE,-8,-16,-8,-23,16,-23,16,-16);
    }

    // Suspended stepping islands and a pair of long, angular bypasses around the garden.
    private void stars(boolean alt) {
        int s=alt ? -1 : 1;
        room(-23,4*s,3,GALLERY);
        room(23,-4*s,3,GALLERY);
        room(4*s,23,3,GALLERY);
        room(-4*s,-23,3,GALLERY);
        run(BRIDGE,-16,-16,-4*s,-23,16,-16,23,-4*s,16,16,4*s,23,-16,16,-23,4*s,-16,-16);
        if (alt) {
            run(BRIDGE,-16,-16,-8,-7,0,0,8,7,16,16);
            run(BRIDGE,-16,16,-7,8,0,0,7,-8,16,-16);
        } else {
            run(BRIDGE,-4,-23,5,-11,0,0,-5,11,4,23);
            run(BRIDGE,-23,4,-11,-5,0,0,11,5,23,-4);
        }
    }

    /** Keep guide paths outside the central battle and away from the ladder backing. */
    List<BlockPos> route(int wing) {
        int[] parent=new int[tiles.length],queue=new int[tiles.length];
        Arrays.fill(parent,-1);
        var offset=site.node(wing).subtract(site.center());
        int goal=index(offset.getX(),offset.getZ()),start=index(-16,-17);
        parent[start]=start;
        int head=0,tail=1;
        queue[0]=start;
        while (head<tail && parent[goal]<0) {
            int current=queue[head++];
            for (int step : STEPS) {
                int i=current+step;
                if (parent[i]!=-1 || tiles[i]<BRIDGE) continue;
                int x=i%57-28,z=i/57-28;
                if (wing!=3 && Math.max(Math.abs(x),Math.abs(z))<=6 || RealmRooms.blocked(x,z)
                        || tiles[i]==GALLERY && RealmArcades.bench(this,x,z)) continue;
                queue[tail++]=i;
                parent[i]=current;
            }
        }
        if (parent[goal]<0) return List.of();
        var path=new ArrayList<BlockPos>();
        for (int i=goal;;i=parent[i]) {
            path.add(site.center().offset(i%57-28,0,i/57-28));
            if (i==start) break;
        }
        Collections.reverse(path);
        return path;
    }

    @FunctionalInterface interface Writer { void write(BlockPos pos,BlockState state); }

    public static void build(WorldGenLevel level,BoundingBox clip,RealmSite site) {
        build(level,clip,site,site.stage());
    }

    static void build(WorldGenLevel level,BoundingBox clip,RealmSite site,int rewardStage) {
        build(level,clip,site,rewardStage,true);
    }

    static void build(WorldGenLevel level,BoundingBox clip,RealmSite site,int rewardStage,boolean carved) {
        var layout=new RealmLayout(site);
        layout.draw(clip,rewardStage>0,carved,(pos,state)->{
            if (level.isOutsideBuildHeight(pos) || !level.ensureCanWrite(pos)) return;
            if (site.kind()==3 && pos.getY()>=site.center().getY()) {
                var old=level.getBlockState(pos);
                if (old.is(Blocks.CHORUS_PLANT) || old.is(Blocks.CHORUS_FLOWER)) {
                    for (var direction : Direction.Plane.HORIZONTAL) {
                        var adjacent=pos.relative(direction);
                        if (clip.isInside(adjacent)) checkPlant(level,adjacent);
                    }
                }
                if (pos.getY()==site.entrance().getY()+6 || old.is(Blocks.CHORUS_PLANT)
                        || old.is(Blocks.END_STONE)) checkPlant(level,pos.above());
            }
            if (level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE) && state.hasBlockEntity())
                RealmRooms.inscribe(level,pos,site);
        });
    }

    /** A branch crossing the top of the clip is still owned by this chunk. Only schedule a
     * vanilla survival check: the plant may still have a fully rooted lateral connection. */
    private static void checkPlant(WorldGenLevel level,BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return;
        var state=level.getBlockState(pos);
        if (state.is(Blocks.CHORUS_PLANT) || state.is(Blocks.CHORUS_FLOWER))
            level.scheduleTick(pos,state.getBlock(),1);
    }

    void draw(BoundingBox clip,Writer out) {
        draw(clip,true,out);
    }

    void draw(BoundingBox clip,boolean expanded,Writer out) {
        draw(clip,expanded,expanded,out);
    }

    private void draw(BoundingBox clip,boolean expanded,boolean carved,Writer out) {
        var c=site.center();
        int lo=Math.max(clip.minY()-c.getY(),site.kind()==1 ? -3 : -6);
        int hi=Math.min(clip.maxY()-c.getY(),height+6);
        var cursor=new BlockPos.MutableBlockPos();
        for (int z=Math.max(-28,clip.minZ()-c.getZ());z<=Math.min(28,clip.maxZ()-c.getZ());z++)
            for (int x=Math.max(-28,clip.minX()-c.getX());x<=Math.min(28,clip.maxX()-c.getX());x++) {
                int kind=tile(x,z);
                boolean entry=Math.abs(x+16)<=4 && z<=-12;
                boolean port=carved && Math.abs(x+16)<=7 && z<=-10;
                if (kind==VOID && !entry && !port) continue;
                int max=entry || port ? hi : Math.min(hi,site.kind()==1 ? 10 : 14);
                for (int y=lo;y<=max;y++) {
                    var state=port?RealmArcades.port(this,x+16,y-height,z+16):null;
                    if (state==null && entry) state=RealmArchitecture.entrance(this,x,y,z);
                    if (state==null && carved && kind!=VOID) state=RealmArcades.room(this,kind,x,y,z);
                    if (state==null && kind!=VOID) state=RealmArchitecture.interior(this,kind,x,y,z);
                    if (expanded && kind==GALLERY && y==-1 && stash(x,z)) state=Blocks.BARREL.defaultBlockState();
                    if (state!=null) out.write(cursor.setWithOffset(c,x,y,z),state);
                }
            }
    }

    private boolean stash(int x,int z) {
        int sign=(site.seed()&2)==0?1:-1;
        return switch (site.kind()) {
            case 1 -> Math.abs(x)==22 && z==sign;
            case 2 -> Math.abs(x)==23 && z==((x>0)==(site.variant()==0)?0:8)+sign;
            default -> Math.abs(x)==23 && z==(site.variant()==0?-4:4)*Integer.signum(x)+sign;
        };
    }
}
