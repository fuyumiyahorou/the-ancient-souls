package dev.theancientsouls.delve;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelveLayoutTests {
    private static final int AREA=65*65;
    private static final String BATCH="delve_layout";
    private static final BlockPos CENTER=new BlockPos(-256,24,48);
    private static final BoundingBox BOUNDS=new BoundingBox(-288,7,16,-224,29,80);
    private static int cell(int x,int z) { return (z+32)*65+x+32; }
    private static int at(int x,int y,int z) { return (y+17)*AREA+cell(x,z); }

    private static void render(GameTestHelper t,DelveSite site,BoundingBox clip,BlockState[] map) {
        DelveLayout.draw(clip,site,(pos,state,rank)->{
            if (!clip.isInside(pos) || !BOUNDS.isInside(pos)) t.fail("out-of-bounds write at "+pos);
            int n=at(pos.getX()-CENTER.getX(),pos.getY()-CENTER.getY(),pos.getZ()-CENTER.getZ());
            if (map[n]!=null) t.fail("duplicate write "+pos);
            map[n]=state;
        });
    }

    @GameTest(template="empty",batch=BATCH)
    public static void clippingAndShafts(GameTestHelper t) {
        var site=new DelveSite(CENTER,3,-3231);
        var full=new BlockState[23*AREA];
        var parts=new BlockState[full.length];
        render(t,site,BOUNDS,full);
        for (int x=-224;x>=-288;x-=16) for (int z=80;z>=16;z-=16) {
            render(t,site,new BoundingBox(x,14,z,x+15,42,z+15),parts);
            render(t,site,new BoundingBox(x,0,z,x+15,13,z+15),parts);
        }
        t.assertTrue(Arrays.equals(parts,full),"chunk order or height slicing changed geometry");
        for (int h=0;h<=5;h++) t.assertTrue(full[at(-24,h,-24)]==null && full[at(-24,h,-23)]==null,
                "surface shaft overwritten");
        for (int rank=1;rank<3;rank++) {
            int x=DelveLayout.shaft(rank);
            for (int y=-8*rank;y<-8*(rank-1);y++) {
                var ladder=full[at(x,y,-24)];
                t.assertTrue(ladder.is(Blocks.LADDER) && ladder.getValue(LadderBlock.FACING)==Direction.NORTH
                        && full[at(x,y,-23)].isSolid(),"unsupported ladder");
            }
            for (int end : new int[]{-8*rank,-8*(rank-1)}) t.assertTrue(full[at(x,end,-25)].isAir()
                    && full[at(x,end+1,-25)].isAir() && full[at(x,end-1,-25)].isSolid(),"blocked ladder landing");
        }
        t.succeed();
    }

    private static boolean[] visit(BlockState[] map,int y,boolean arena) {
        var seen=new boolean[AREA];
        var queue=new ArrayDeque<Integer>();
        queue.add(cell(-24,-25));
        while (!queue.isEmpty()) {
            int cursor=queue.removeFirst();
            if (seen[cursor]) continue;
            int x=cursor%65-32,z=cursor/65-32;
            if (!arena && Math.abs(x)<=6 && Math.abs(z)<=6) continue;
            var ground=map[at(x,y-1,z)];
            var feet=map[at(x,y,z)];
            if (!ground.isSolid() || feet==null || !feet.isAir() || !map[at(x,y+1,z)].isAir()) continue;
            seen[cursor]=true;
            queue.add(cursor+1);
            queue.add(cursor-1);
            queue.add(cursor+65);
            queue.add(cursor-65);
        }
        return seen;
    }

    @GameTest(template="empty",batch=BATCH)
    public static void pathsAndLoopDiversity(GameTestHelper t) {
        var hashes=new HashSet<Integer>();
        for (int seed=-3;seed<6;seed++) {
            var site=new DelveSite(CENTER,Math.floorMod(seed,3)+1,seed);
            var map=new BlockState[23*AREA];
            render(t,site,BOUNDS,map);
            for (int rank=1;rank<=site.stage();rank++) {
                int y=-8*(rank-1);
                var maze=new DelveMaze(seed,rank);
                var perimeter=visit(map,y,false);
                var all=visit(map,y,true);
                int side=(maze.salt&1)==0?1:-1;
                t.assertTrue(map[at(side*12,y,-31)].is(Blocks.BARREL) && perimeter[cell(side*12,-30)]
                        && map[at(-side*31,y,0)].is(Blocks.BARREL) && perimeter[cell(-side*30,0)]
                        && map[at(side*31,y,0)].is(rank==1?Blocks.IRON_ORE:rank==2?Blocks.DEEPSLATE_GOLD_ORE:Blocks.DEEPSLATE_REDSTONE_ORE)
                        && perimeter[cell(side*30,0)],"branch cache or mine unreachable "+rank);
                if (rank==3) observatories(t,maze,map,y,perimeter);
                int n=0;
                for (int x=-32;x<=32;x++) for (int z=-32;z<=32;z++) {
                    if (all[cell(x,z)]) n++;
                    if (Math.abs(x)==32 || Math.abs(z)==32)
                        if (!map[at(x,y,z)].isSolid()) t.fail("open perimeter");
                    if (maze.exit(x,z)==null) continue;
                    if (!perimeter[cell(x,z)]) t.fail("stranded corridor "+rank+" "+x+","+z);
                    int a=x,b=z;
                    for (int steps=0;maze.exit(a,b)!=null;steps++) {
                        var d=maze.exit(a,b);
                        if (steps>=225) t.fail("return arrow cycle");
                        a+=4*d.getStepX();
                        b+=4*d.getStepZ();
                    }
                    if (a!=-20 || b!=-24) t.fail("return arrows lost the entry");
                }
                t.assertTrue(maze.loops>0 && n>1800 && perimeter[cell(0,-24)] && hashes.add(Arrays.hashCode(all)),
                        "missing loop, puzzle or seed variation "+seed+"/"+rank+" n="+n);
                for (int wing=0;wing<=3;wing++) {
                    var p=site.node(rank,wing).above().subtract(CENTER);
                    int x=p.getX(),z=p.getZ(),r=wing==3 ? 6 : 4;
                    t.assertTrue(map[at(x,y-1,z)].is(Blocks.LODESTONE)
                            && (wing==3 ? all : perimeter)[cell(x,z)],"inaccessible node "+wing);
                    for (int i=-r;i<=r;i++) for (int j=-r;j<=r;j++) for (int k=0;k<5;k++)
                        if (!map[at(x+i,y+k,z+j)].isAir()) t.fail("room clearance "+wing);
                }
            }
        }
        t.succeed();
    }

    private static void observatories(GameTestHelper t,DelveMaze maze,BlockState[] map,int y,boolean[] perimeter) {
        int[][] widths={{2,3,4,4,4,4,4,3,2},{2,3,4,5,5,5,5,5,4,3,2}};
        for (int radius=4;radius<=5;radius++) for (int dz=-radius;dz<=radius;dz++)
            t.assertTrue(DelveMaze.halfWidth(radius,dz)==widths[radius-4][dz+radius],"octagon cross section");
        for (int[] point : new int[][]{{-24,0},{24,0},{0,24},{-12,-12},{12,-12},{-12,12},{12,12}}) {
            int cx=point[0],cz=point[1];
            for (int dz=-4;dz<=4;dz++) {
                int width=widths[0][dz+4];
                for (int dx=-width;dx<=width;dx++) {
                    int x=cx+dx,z=cz+dz;
                    if (!maze.walk(x,z)) t.fail("observatory row missing "+x+","+z);
                    boolean pillar=Math.abs(dx)==2 && Math.abs(dz)==2;
                    if (pillar) {
                        if (!map[at(x,y+2,z)].is(Blocks.PEARLESCENT_FROGLIGHT)) t.fail("missing crystal pillar");
                    } else if (!perimeter[cell(x,z)] || !map[at(x,y,z)].isAir()
                            || !map[at(x,y+1,z)].isAir()) t.fail("unreachable gallery tile "+x+","+z);
                }
            }
            t.assertTrue(map[at(cx,y+3,cz)].is(Blocks.PEARLESCENT_FROGLIGHT)
                    && map[at(cx,y+4,cz)].is(Blocks.AMETHYST_BLOCK),"missing star canopy");
        }
    }

    @GameTest(template="den_site",batch=BATCH,skyAccess=true)
    public static void lockedSideVault(GameTestHelper t) {
        var level=t.getLevel();
        var vault=t.absolutePos(new BlockPos(16,6,16));
        var clip=BoundingBox.fromCorners(vault.offset(-3,-1,-1),vault.offset(3,4,2));
        // Choose a seed that actually exercises the optional stage-five roll in this test world.
        for (int i=0;i<256;i++) {
            long salt=DelveMaze.salt(i,1);
            var random=net.minecraft.util.RandomSource.create(salt^vault.asLong());
            random.nextInt(5);
            random.nextInt(2);
            var prize=dev.theancientsouls.potential.LifeRewards.roll(5,random);
            if (prize.isEmpty()) continue;
            var site=new DelveSite(vault.offset((salt&1)==0?-12:12,0,31),3,i);
            DelveLayout.draw(clip,site,false,(pos,state,rank)->{
                if (pos.equals(vault)) t.assertTrue(state.isSolid() && !state.is(Blocks.BARREL),"legacy vault");
            });
            DelveLayout.build(level,clip,site,5);
            var box=(BarrelBlockEntity)level.getBlockEntity(vault);
            t.assertTrue(box!=null && box.getItem(2).is(prize.getItem()) && box.getLootTable()==null,"unlocked life roll");
            box.clearContent();
            DelveLayout.build(level,clip,site,5);
            t.assertTrue(level.getBlockEntity(vault)==box && box.isEmpty(),"revisit refilled the vault");
            t.succeed();
            return;
        }
        t.fail("no positive life roll");
    }

    @GameTest(template="den_site",batch=BATCH,skyAccess=true)
    public static void supplyRiddle(GameTestHelper t) {
        var level=t.getLevel();
        var room=t.absolutePos(new BlockPos(16,4,16));
        var site=new DelveSite(room.south(24),1,442);
        var clip=BoundingBox.fromCorners(room.offset(-5,-1,-5),room.offset(5,5,5));
        DelveLayout.build(level,clip,site);
        var cache=room.east(4);
        var barrel=(BarrelBlockEntity)level.getBlockEntity(cache);
        var sign=(SignBlockEntity)level.getBlockEntity(room.north(4).above(2));
        t.assertTrue(barrel!=null && barrel.isEmpty() && sign!=null && sign.isWaxed()
                && !sign.getFrontText().getMessage(0,false).getString().isEmpty(),"initial cache and sign");
        var solution=new BlockPos[3];
        for (int i=0;i<3;i++) {
            var colour=level.getBlockState(room.south(3-i).below()).getBlock();
            for (int x=-2;x<=2;x+=2) {
                var button=room.offset(x,1,-4);
                if (level.getBlockState(button.north()).is(colour)) solution[i]=button;
            }
            t.assertTrue(solution[i]!=null,"floor clue unmatched");
        }
        t.assertTrue("reset".equals(DelveRooms.press(level,site,solution[2])) && barrel.isEmpty(),"wrong guess");
        for (var button : solution) DelveRooms.press(level,site,button);
        t.assertTrue(barrel.getItem(0).is(Items.BREAD) && barrel.getItem(1).is(Items.TORCH)
                && barrel.getItem(2).is(Items.ARROW),"missing supplies");
        barrel.clearContent();
        for (var button : solution) DelveRooms.press(level,site,button);
        t.assertTrue(barrel.isEmpty(),"repeat payout");
        t.succeed();
    }
}
