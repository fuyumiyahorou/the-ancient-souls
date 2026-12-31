package dev.theancientsouls.realms;

import java.util.Arrays;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmLayoutTests {
    private static final String BATCH="realm_layout";
    private static final int SIDE=59,AREA=SIDE*SIDE;
    private static final int[] STEPS={1,-1,SIDE,-SIDE};
    private static final BoundingBox BOX=new BoundingBox(-28,-6,-28,28,55,28);

    private static RealmLayout plan(int kind,int variant) {
        return new RealmLayout(new RealmSite(BlockPos.ZERO,kind,3,8210+variant,new BlockPos(-16,kind==1 ? 49 : 8,-16)));
    }

    private static int at(int x,int y,int z) { return (y+6)*AREA+(z+29)*SIDE+x+29; }

    private static BlockState[] render(GameTestHelper t,RealmLayout layout,boolean sliced) {
        var map=new BlockState[(layout.height+13)*AREA];
        if (!sliced) draw(t,layout,BOX,map);
        else for (int x=16;x>=-32;x-=16) for (int z=16;z>=-32;z-=16) {
            draw(t,layout,new BoundingBox(x,-20,z,x+15,3,z+15),map);
            draw(t,layout,new BoundingBox(x,4,z,x+15,100,z+15),map);
        }
        return map;
    }

    private static void draw(GameTestHelper t,RealmLayout layout,BoundingBox clip,BlockState[] map) {
        layout.draw(clip,(p,state)->{
            if (!clip.isInside(p) || !BOX.isInside(p) || p.getY()>(layout.height+6)
                    || layout.site.kind()==1 && p.getY()< -3) t.fail("escaped slice "+p);
            int i=at(p.getX(),p.getY(),p.getZ());
            if (map[i]!=null) t.fail("duplicate write "+p);
            map[i]=state;
        });
    }

    private static boolean walk(BlockState[] map,int i) {
        return map[i-AREA]!=null && map[i-AREA].isSolid() && map[i]!=null && map[i+AREA]!=null
                && map[i].getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).isEmpty()
                && map[i+AREA].getCollisionShape(EmptyBlockGetter.INSTANCE,BlockPos.ZERO).isEmpty();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void roadsAndGuides(GameTestHelper t) {
        var shapes=new HashSet<Integer>();
        for (int kind=1;kind<=3;kind++) for (int variant=0;variant<2;variant++) {
            var layout=plan(kind,variant);
            var map=render(t,layout,false);
            var seen=new boolean[map.length];
            int[] queue=new int[AREA];
            int head=0,tail=1;
            int start=at(-16,0,-17);
            queue[0]=start;
            seen[start]=true;
            t.assertTrue(walk(map,start),"blocked shaft");
            while (head<tail) {
                int current=queue[head++];
                for (int step : STEPS) {
                    int next=current+step;
                    if (seen[next] || !walk(map,next)) continue;
                    seen[next]=true;
                    queue[tail++]=next;
                }
            }
            t.assertTrue(tail>600 && shapes.add(Arrays.hashCode(seen)),"identical or short route "+kind+"/"+variant);
            int stones=0;
            for (var state : map) if (state!=null && state.is(Blocks.LODESTONE)) stones++;
            t.assertTrue(stones==4,"unexpected magnetic triggers");
            int supplies=0;
            for (int z=-28;z<=28;z++) for (int x=-28;x<=28;x++) {
                var ground=map[at(x,-1,z)];
                if (ground!=null && ground.is(Blocks.BARREL)) {
                    supplies++;
                    t.assertTrue(seen[at(x,0,z)],"stranded realm supplies");
                }
            }
            t.assertTrue(supplies==2,"missing gallery caches "+kind+"/"+variant);
            layout.draw(BOX,false,(pos,state)->{
                if (state.is(Blocks.BARREL)) t.fail("old realm retrofitted");
            });
            for (int wing=0;wing<=3;wing++) {
                var target=layout.site.node(wing).above();
                var path=layout.route(wing);
                t.assertTrue(!path.isEmpty() && path.getLast().equals(target)
                        && map[at(target.getX(),-1,target.getZ())].is(Blocks.LODESTONE),"no guide to "+wing);
                var previous=path.getFirst();
                for (var p : path) {
                    int i=at(p.getX(),p.getY(),p.getZ());
                    if (!seen[i] || !walk(map,i) || previous.distManhattan(p)>1
                            || wing<3 && Math.max(Math.abs(p.getX()),Math.abs(p.getZ()))<=6)
                        t.fail("unsafe hint "+kind+"/"+variant+"/"+wing+" at "+p);
                    previous=p;
                }
                int radius=wing==3 ? 6 : 4;
                for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++) for (int h=0;h<5;h++)
                    if (!map[at(target.getX()+x,h,target.getZ()+z)].isAir()) t.fail("obstructed battle room");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void slicesAndLandmarks(GameTestHelper t) {
        for (int kind=1;kind<=3;kind++) for (int variant=0;variant<2;variant++) {
            var layout=plan(kind,variant);
            var map=render(t,layout,false);
            int top=layout.height;
            t.assertTrue(Arrays.equals(map,render(t,layout,true)),"slice order changed landmark");
            for (int y=0;y<top;y++) {
                var rung=map[at(-16,y,-16)];
                if (!rung.is(Blocks.LADDER) || rung.getValue(LadderBlock.FACING)!=Direction.NORTH
                        || !map[at(-16,y,-15)].isSolid()) t.fail("unsupported shaft rung "+y);
            }
            for (int i=1;i<=(kind==1 ? 11 : 12);i++)
                if (!walk(map,at(-16,top,-16-i))) t.fail("blocked surface walkway "+kind+" at "+i);
            if (kind==1) {
                for (int y=1;y<=4;y++) t.assertTrue(map[at(-16,top-y,-28)].is(Blocks.LADDER),"wet boarding");
                t.assertTrue(map[at(0,10,0)].is(Blocks.SEA_LANTERN),"dome crown");
            } else if (kind==2) {
                int x=variant==0 ? -23 : 23;
                t.assertTrue(map[at(x,-1,0)].is(Blocks.SMOOTH_BASALT) && map[at(x,3,0)].is(Blocks.BLACKSTONE)
                        && map[at(2,13,2)].is(Blocks.SHROOMLIGHT),"mine shelter or furnace");
            } else {
                t.assertTrue(map[at(0,11,0)].is(Blocks.PEARLESCENT_FROGLIGHT)
                        && map[at(0,-6,0)].is(Blocks.END_STONE),"orbital arch and island");
                for (int x=-28;x<=28;x++) for (int z=-28;z<=28;z++) if (layout.tile(x,z)==RealmLayout.EDGE)
                    if (!map[at(x,0,z)].isSolid() || !map[at(x,1,z)].isSolid()) t.fail("missing parapet");
                supported(t,map,at(0,11,0),0);
                supported(t,map,at(-16,top+5,-16),top);
                int span=variant==0 ? 3 : 2;
                for (int dx : new int[]{-3,3}) for (int dz : new int[]{-span,span}) {
                    for (int h=-1;h<=3;h++) {
                        var foot=map[at(-16+dx,top+h,-16+dz)];
                        if (foot==null || !foot.isSolid()) t.fail("floating portal post "+dx+","+h+","+dz);
                    }
                }
                for (int wing=0;wing<3;wing++) {
                    var p=layout.site.node(wing);
                    supported(t,map,at(p.getX(),11,p.getZ()),0);
                }
            }
        }
        t.succeed();
    }

    private static void supported(GameTestHelper t,BlockState[] map,int start,int floor) {
        int[] queue=new int[map.length],steps={-1,1,SIDE,-SIDE,AREA,-AREA};
        boolean[] visited=new boolean[map.length];
        int head=0,tail=1;
        queue[0]=start;
        visited[start]=true;
        while (head<tail) {
            int current=queue[head++];
            if (current/AREA-6==floor) return;
            for (int step : steps) {
                int i=current+step;
                if (i>=map.length || i<0 || visited[i] || map[i]==null || !map[i].isSolid()) continue;
                visited[i]=true;
                queue[tail++]=i;
            }
        }
        t.fail("unsupported astral arch at "+start);
    }

    @GameTest(template="den_site",batch=BATCH,skyAccess=true)
    public static void detachedChorus(GameTestHelper t) {
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(16,4,16));
        var site=new RealmSite(c,3,3,91,c.offset(-16,8,-16));
        var top=c.offset(2,14,2);
        var neighbor=top.east(3);
        int flags=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE;
        for (var pos : new BlockPos[]{top,neighbor}) {
            level.setBlock(pos,Blocks.END_STONE.defaultBlockState(),flags);
            level.setBlock(pos.above(),Blocks.CHORUS_PLANT.defaultBlockState(),flags);
            level.setBlock(pos.above(2),Blocks.CHORUS_FLOWER.defaultBlockState(),flags);
        }
        RealmLayout.build(level,BoundingBox.fromCorners(top.below(2),top),site);
        t.assertTrue(level.getBlockState(top).isAir() && level.getBlockState(top.above()).is(Blocks.CHORUS_PLANT),
                "out-of-slice plant changed directly");
        t.runAfterDelay(6,()->{
            t.assertTrue(level.getBlockState(top.above()).isAir() && level.getBlockState(top.above(2)).isAir()
                    && level.getBlockState(neighbor.above()).is(Blocks.CHORUS_PLANT)
                    && level.getBlockState(neighbor.above(2)).is(Blocks.CHORUS_FLOWER),"chorus pruning or nearby plant");
            t.succeed();
        });
    }

    /** Flood every untouched block simultaneously, from below as well as the ceiling. Treat even
     * ladders, signs and buttons as permeable, and reject any reachable interior air pocket. */
    @GameTest(template="empty",batch=BATCH)
    public static void closedShells(GameTestHelper t) {
        for (int kind=1;kind<=2;kind++) for (int variant=0;variant<2;variant++) {
            var layout=plan(kind,variant);
            var map=render(t,layout,false);
            int limit=kind==1 ? (layout.height+6)*AREA : map.length;
            var flooded=new boolean[limit];
            int[] queue=new int[limit];
            int head=0,tail=0;
            for (int i=0;i<limit;i++) if (map[i]==null) {
                flooded[i]=true;
                queue[tail++]=i;
            }
            int[] steps={-1,1,-SIDE,SIDE,-AREA,AREA};
            while (head<tail) {
                int here=queue[head++];
                for (int offset : steps) {
                    int next=here+offset;
                    if (next<0 || next>=limit || flooded[next] || map[next].blocksMotion()) continue;
                    flooded[next]=true;
                    queue[tail++]=next;
                }
            }
            for (int x=-28;x<=28;x++) for (int z=-28;z<=28;z++) {
                if (layout.tile(x,z)<RealmLayout.BRIDGE) continue;
                for (int y=0;y<=5;y++) if (flooded[at(x,y,z)]) t.fail("breach "+kind+"/"+variant+" at "+x+","+y+","+z);
            }
            for (int y=0;y<layout.height;y++) if (flooded[at(-16,y,-16)]) t.fail("shaft breached "+kind+" at "+y);
            if (kind==2) for (int i=0;i<12;i++) for (int h=0;h<3;h++)
                if (flooded[at(-16,layout.height+h,-16-i)]) t.fail("lava on elevated bridge");
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH,skyAccess=true)
    public static void controlRoom(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(16,5,16));
        var site=new RealmSite(at.offset(16,0,16),2,2,93,at.above(8));
        RealmLayout.build(level,BoundingBox.fromCorners(at.offset(-5,-1,-5),at.offset(5,6,5)),site);
        for (int wing=0;wing<3;wing++) {
            var p=at.offset(wing*2-2,1,-4);
            t.assertTrue(level.getBlockState(p).is(Blocks.POLISHED_BLACKSTONE_BUTTON)
                    && level.getBlockState(p).canSurvive(level,p)
                    && level.getBlockEntity(p.above()) instanceof SignBlockEntity sign && sign.isWaxed()
                    && !sign.getFrontText().getMessage(1,false).getString().isEmpty(),"broken wayfinder "+wing);
        }
        t.succeed();
    }
}
