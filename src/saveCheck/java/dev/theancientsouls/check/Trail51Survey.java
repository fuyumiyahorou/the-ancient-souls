package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import static dev.theancientsouls.check.SaveCheck.expect;

/**
 * New disposable worlds only. Identical binary for both gameplay jars.
 * Cardinal BFS distances are horizontal blocks, not straight-line distances or human search times.
 * No spot or start is chosen by examining cave openings, structure candidates or caches.
 */
public final class Trail51Survey {
    private static final int HALF=7, SIDE=32*HALF, AREA=SIDE*SIDE, WALK=64, INSIDE=28;
    private static final int[] DIR={1,-1,SIDE,-SIDE};
    private static final int[][] OFFSETS={{0,0},{-12,-12},{12,-12},{-12,12},{12,12}};
    private static final TicketType<ChunkPos> TICKET=TicketType.create("tas_save_check:trail51",
            Comparator.comparingLong(ChunkPos::toLong));
    private static CompletableFuture<Boolean> pending;
    private static Trail51Survey survey;

    public static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            if (pending.join()) return true;
        }
        var host=mc.getSingleplayerServer();
        pending=host.submit(()->{
            if (survey==null) survey=new Trail51Survey(host.overworld());
            return survey.advance();
        });
        return false;
    }

    private enum Zone {
        FOREST, DRY, SNOW;
        boolean covers(Holder<Biome> b) {
            return switch (this) {
                case FOREST -> b.is(Biomes.FOREST)||b.is(Biomes.BIRCH_FOREST)||b.is(Biomes.OLD_GROWTH_BIRCH_FOREST);
                case DRY -> b.is(Biomes.DESERT);
                case SNOW -> b.is(Biomes.SNOWY_PLAINS)||b.is(Biomes.SNOWY_TAIGA)||b.is(Biomes.ICE_SPIKES);
            };
        }
    }

    private final ServerLevel level;
    private final List<ChunkPos> sites=new ArrayList<>(),tickets=new ArrayList<>();
    private final Stats total=new Stats();
    private Stats local=new Stats();
    private Zone zone;
    private int started;
    private Trail51Survey(ServerLevel level) {
        this.level=level;
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName())
                && level.getSeed()==Long.getLong("tas.seedNumber",77113L),"foreign survey world");
        System.out.println("TAS_TRAIL51_START seed="+level.getSeed()+" generator="+level.getChunkSource().getGenerator().getClass().getName()
            +" step=cardinal reversible=1 walk="+WALK+" covered="+INSIDE+" drop=8 side="+SIDE+" missing=-1");
    }

    private ChunkPos select(int index) {
        var random=new SplittableRandom(level.getSeed()^0x515249444745L^((long)index<<32));
        for (int n=0;n<50000;n++) {
            var p=new ChunkPos(random.nextInt(-1024,1025),random.nextInt(-1024,1025));
            if (Math.max(Math.abs(p.x),Math.abs(p.z))<48 ||
                sites.stream().anyMatch(q->Math.max(Math.abs(q.x-p.x),Math.abs(q.z-p.z))<48)) continue;
            int hits=0;
            if (!zone.covers(level.getUncachedNoiseBiome(p.x*4,18,p.z*4))) continue;
            for (int dx=-5;dx<=5;dx+=5) for (int dz=-5;dz<=5;dz+=5)
                if (zone.covers(level.getUncachedNoiseBiome(p.x*4+dx,18,p.z*4+dz))) hits++;
            if (hits==9) return p;
        }
        throw new IllegalStateException("no biome-only anchor "+zone);
    }

    private boolean advance() {
        var cache=level.getChunkSource();
        if (tickets.isEmpty()) {
            zone=Zone.values()[sites.size()/2];
            var anchor=select(sites.size());
            sites.add(anchor);
            started=level.getServer().getTickCount();
            System.out.println("TAS_TRAIL51_SITE zone="+zone+" site="+sites.size()+" x="+anchor.getMinBlockX()+" z="+anchor.getMinBlockZ());
            for (int z=-HALF;z<HALF;z++) for (int x=-HALF;x<HALF;x++) {
                var q=new ChunkPos(anchor.x+x,anchor.z+z);
                tickets.add(q);
                cache.addRegionTicket(TICKET,q,0,q);
            }
            return false;
        }
        boolean release=true;
        try {
            for (var q:tickets) if (cache.getChunkNow(q.x,q.z)==null) {
                expect(level.getServer().getTickCount()-started<3000,"trail51 FULL timeout "+q);
                release=false;
                return false;
            }
            var patch=new Patch(level,tickets.getFirst());
            for (var q:tickets) patch.read(cache.getChunkNow(q.x,q.z));
            patch.indexBarrels();
            System.out.println("TAS_TRAIL51_MARKERS zone="+zone+" site="+sites.size()+" markers="+patch.markers.size()
                    +" caches="+patch.barrels.size()+" nearMarkerCaves="+patch.markedEntrances());
            for (int n=0;n<OFFSETS.length;n++) {
                int start=patch.start(zone,OFFSETS[n][0],OFFSETS[n][1]);
                String id="zone="+zone+" site="+sites.size()+" trial="+(n+1);
                if (start<0) {
                    System.out.println("TAS_TRAIL51_INVALID "+id+" reason=no_walkable_start");
                    total.invalid++;
                    local.invalid++;
                    continue;
                }
                Result r=patch.walk(start);
                total.add(r);
                local.add(r);
                System.out.println("TAS_TRAIL51_ROW "+id+" start="+patch.xyz(start)+" biome="
                        +level.getBiome(patch.pos(start)).unwrapKey().orElseThrow().location()
                        +" cave="+r.cave+" lip="+patch.xyz(r.lip)+" inside="+patch.xyz(r.under)
                        +" drop="+r.drop+" cave12="+r.deep+" supply="+r.supply+" barrel="+r.barrel
                        +" any="+r.first()+" reached="+r.reached+" cachesInPatch="+patch.barrels.size());
            }
        } finally {
            if (release) {
                for (var q:tickets) cache.removeRegionTicket(TICKET,q,0,q);
                tickets.clear();
            }
        }
        if (sites.size()%2==0) {
            local.report(zone.toString());
            expect(local.rows>0,"no usable starts "+zone);
            local=new Stats();
        }
        if (sites.size()<6) return false;
        total.report("ALL");
        System.out.println("TAS_TRAIL51_OK valid="+total.rows+" invalid="+total.invalid);
        return true;
    }

    private static final class Result {
        int cave=-1,lip=-1,under=-1,drop=-1,deep=-1,supply=-1,reached;
        String barrel="-";
        int first() { return cave<0?supply:supply<0?cave:Math.min(cave,supply); }
    }
    private static final class Stats {
        int rows,invalid;
        final List<Integer> cave=new ArrayList<>(),deep=new ArrayList<>(),supply=new ArrayList<>(),any=new ArrayList<>();
        void add(Result r) {
            rows++;
            cave.add(r.cave); deep.add(r.deep); supply.add(r.supply); any.add(r.first());
        }
        void report(String label) {
            report(label,"cave8",cave); report(label,"cave12",deep); report(label,"supply",supply); report(label,"either",any);
        }
        void report(String label,String goal,List<Integer> values) {
            int[] hits=values.stream().mapToInt(Integer::intValue).filter(d->d>=0).sorted().toArray();
            int n=hits.length;
            double median=n==0?-1:(hits[(n-1)/2]+hits[n/2])/2.;
            System.out.printf(Locale.ROOT,"TAS_TRAIL51_STATS zone=%s goal=%s starts=%d invalid=%d hits=%d miss32=%d miss64=%d emptyPct=%.2f medianHit=%.1f meanHit=%.2f%n",
                    label,goal,rows,invalid,n,rows-Arrays.stream(hits).filter(d->d<=32).count(),rows-n,
                    rows==0?-1:100.*(rows-n)/rows,median,Arrays.stream(hits).average().orElse(-1));
        }
    }

    private static final class Patch {
        static final int CLEAR=32,SEEN=64;
        final ServerLevel world;
        final int x0,z0,min;
        final byte[] map;
        final int[] sky=new int[AREA],walk=new int[AREA],depth=new int[AREA],distance=new int[AREA];
        final int[] inner=new int[(2*INSIDE+1)*(2*INSIDE+1)*(2*INSIDE+1)];
        final List<Integer> markers=new ArrayList<>();
        final Map<BlockPos,String> barrels=new HashMap<>();
        final Map<Integer,String> accessible=new HashMap<>();

        Patch(ServerLevel world,ChunkPos origin) {
            this.world=world;
            x0=origin.getMinBlockX();
            z0=origin.getMinBlockZ();
            min=world.getMinBuildHeight();
            map=new byte[(world.getHeight()+6)*AREA];
        }

        int y(int i) { return i/AREA+min; }
        int floor(int i) { return map[i]&31; }
        int altitude(int i) { return (y(i)-1)*16+floor(i); }
        BlockPos pos(int i) { return new BlockPos(x0+i%SIDE,y(i),z0+i%AREA/SIDE); }
        String xyz(int i) { return i<0?"-":(x0+i%SIDE)+","+y(i)+","+(z0+i%AREA/SIDE); }

        void read(LevelChunk chunk) {
            for (var p:Set.copyOf(chunk.getBlockEntitiesPos())) {
                if (!(chunk.getBlockEntity(p) instanceof BarrelBlockEntity b) || b.getLootTable()==null) continue;
                var id=b.getLootTable().location();
                if (!id.getNamespace().equals("the_ancient_souls")) continue;
                var data=b.getPersistentData();
                String stop=data.getString("the_ancient_souls:wayfarer_stop");
                if (data.getBoolean("the_ancient_souls:wayfarer_cache") && id.getPath().startsWith("chests/wayfarer_ruin_")
                        || Set.of("camp","bark","dig").contains(stop) && id.getPath().equals("chests/wayfarer_stop_"+stop))
                    barrels.put(p.immutable(),id.getPath().substring("chests/wayfarer_".length())+"@"+p.getX()+","+p.getY()+","+p.getZ());
            }
            var at=new BlockPos.MutableBlockPos();
            for (int x=chunk.getPos().getMinBlockX();x<=chunk.getPos().getMaxBlockX();x++)
                for (int z=chunk.getPos().getMinBlockZ();z<=chunk.getPos().getMaxBlockZ();z++) {
                    int col=x-x0+(z-z0)*SIDE;
                    int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
                    int i=col+(top-min)*AREA;
                    for (int h=1;h<=4;h++) map[i+h*AREA]=CLEAR;
                    for (int y=top;y>=min;y--,i-=AREA) {
                        var s=chunk.getBlockState(at.set(x,y,z));
                        if (s.isAir()) { map[i]=CLEAR; continue; }
                        if (!s.getFluidState().isEmpty() || s.is(BlockTags.FIRE) || s.is(Blocks.CACTUS)
                                || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.MAGMA_BLOCK)) continue;
                        if (s.is(BlockTags.LOGS)||s.is(BlockTags.LEAVES)) continue;
                        if (s.canBeReplaced() && s.getCollisionShape(chunk,at).isEmpty()) {
                            map[i]=CLEAR;
                            continue;
                        }
                        int height;
                        if (s.isCollisionShapeFullBlock(chunk,at)) height=16;
                        else if (s.is(Blocks.SNOW) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.FARMLAND) || s.is(BlockTags.SLABS)) {
                            height=(int)Math.round(16*s.getCollisionShape(chunk,at).max(net.minecraft.core.Direction.Axis.Y));
                            if (height<1 || height>16) continue;
                        } else continue;
                        if (sky[col]==0) {
                            sky[col]=i+AREA;
                            if (s.is(Blocks.ANDESITE) && chunk.getBlockState(at.below()).is(Blocks.COBBLESTONE)
                                    && chunk.getBlockState(at.below(2)).is(Blocks.COBBLESTONE)) markers.add(col);
                        }
                        if ((map[i+AREA]&CLEAR)!=0 && (map[i+2*AREA]&CLEAR)!=0) map[i+AREA]|=(byte)height;
                    }
                }
        }

        // Auxiliary count only. Never feed a marker location to the route or anchor selector.
        // The full 28-step continuation must fit in the patch, so leave the outer band unclassified.
        String markedEntrances() {
            int tested=0,confirmed=0;
            for (int c:markers) {
                int x=c%SIDE,z=c/SIDE;
                if (x<34 || z<34 || x>=SIDE-34 || z>=SIDE-34) continue;
                tested++;
                outer: for (int a=-5;a<=5;a++) for (int b=-5;b<=5;b++) {
                    int cell=sky[c+a+b*SIDE];
                    if (floor(cell)!=0 && cave(cell)>=0) { confirmed++; break outer; }
                }
            }
            return confirmed+"/"+tested;
        }

        // Require a real visible, unopened marked barrel, not a generated-candidate prediction.
        void indexBarrels() {
            for (var e:barrels.entrySet()) {
                BlockPos p=e.getKey();
                for (int x=p.getX()-3;x<=p.getX()+3;x++) for (int z=p.getZ()-3;z<=p.getZ()+3;z++) {
                    if (x<x0||x>=x0+SIDE||z<z0||z>=z0+SIDE) continue;
                    int i=sky[x-x0+(z-z0)*SIDE];
                    if (floor(i)==0) continue;
                    var eye=new net.minecraft.world.phys.Vec3(x+.5,altitude(i)/16.+1.62,z+.5);
                    var target=p.getCenter();
                    if (target.distanceToSqr(eye)>4.5*4.5) continue;
                    var hit=world.clip(new net.minecraft.world.level.ClipContext(eye,target,
                            net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,
                            net.minecraft.world.phys.shapes.CollisionContext.empty()));
                    if (hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK && hit.getBlockPos().equals(p))
                        accessible.merge(i,e.getValue(),(a,b)->a.compareTo(b)<=0?a:b);
                }
            }
        }

        // Snap each fixed nominal point to the closest legal surface in its biome, never to a target.
        int start(Zone zone,int dx,int dz) {
            int start=-1,best=37;
            int center=SIDE/2+dx+(SIDE/2+dz)*SIDE;
            for (int a=-6;a<=6;a++) for (int b=-6;b<=6;b++) {
                int d=a*a+b*b;
                if (d>=best) continue;
                int c=center+a+b*SIDE;
                int s=sky[c];
                if (floor(s)==0 || !zone.covers(world.getBiome(pos(s)))) continue;
                int open=0;
                for (int u=-6;u<=6;u+=6) for (int v=-6;v<=6;v+=6)
                    if (y(sky[c+u+v*SIDE])<=y(s)+3) open++;
                if (open>=6) { best=d; start=s; }
            }
            return start;
        }

        // Bidirectional only. Account for swept head clearance while stepping up or down.
        boolean step(int from,int to) {
            if (to<AREA || floor(to)==0 || Math.abs(altitude(to)-altitude(from))>16) return false;
            if (y(to)==y(from)) return true;
            int low=y(to)<y(from)?to:from;
            return (map[low+2*AREA]&CLEAR)!=0;
        }

        // First covered foot and up to INSIDE actual steps from the lip. No diagonal jumps or water.
        int descend(int lip,int first) {
            int tail=1,cursor=0,best=-1;
            inner[0]=first;
            map[first]|=SEEN;
            for (int steps=1;steps<=INSIDE && cursor<tail;steps++) {
                int limit=tail;
                while (cursor<limit) {
                    int i=inner[cursor++],c=i%AREA;
                    if (y(sky[c])-y(i)>=5 && altitude(lip)-altitude(i)>=128 &&
                            (best<0 || altitude(i)<altitude(best))) best=i;
                    if (steps==INSIDE) continue;
                    for (int d:DIR) for (int dy=-1;dy<=1;dy++) {
                        int j=i+d+dy*AREA;
                        if (j>=sky[c+d] || !step(i,j) || (map[j]&SEEN)!=0) continue;
                        inner[tail++]=j;
                        map[j]|=SEEN;
                    }
                }
            }
            for (int n=0;n<tail;n++) map[inner[n]]&=~SEEN;
            return best;
        }

        int cave(int i) {
            int c=i%AREA;
            if (depth[c]!=0) return depth[c];
            int best=-1;
            for (int d:DIR) for (int dy=-1;dy<=1;dy++) {
                int j=i+d+dy*AREA;
                if (j>=sky[c+d] || !step(i,j)) continue;
                int under=descend(i,j);
                if (under<0 || best>=0 && altitude(under)>=altitude(best)) continue;
                if (!world.structureManager().getStructureWithPieceAt(pos(j),s->true).isValid()) best=under;
            }
            return depth[c]=best;
        }

        Result walk(int start) {
            Arrays.fill(distance,-1);
            var r=new Result();
            walk[0]=start;
            distance[start%AREA]=0;
            int tail=1;
            for (int cursor=0;cursor<tail;cursor++) {
                int i=walk[cursor],c=i%AREA,n=distance[c];
                if (r.supply<0 && accessible.containsKey(i)) {
                    r.supply=n;
                    r.barrel=accessible.get(i);
                }
                if (r.deep<0) {
                    int under=cave(i);
                    if (under>=0) {
                        int drop=(altitude(i)-altitude(under))/16;
                        if (r.cave<0) { r.cave=n; r.lip=i; r.under=under; r.drop=drop; }
                        if (drop>=12) r.deep=n;
                    }
                }
                if (n>=WALK) continue;
                for (int d:DIR) if (distance[c+d]<0 && step(i,sky[c+d])) {
                    distance[c+d]=n+1;
                    walk[tail++]=sky[c+d];
                }
            }
            r.reached=tail;
            return r;
        }
    }
}
