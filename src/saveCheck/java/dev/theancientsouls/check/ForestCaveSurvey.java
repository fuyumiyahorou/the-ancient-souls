package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Same probe in both JVMs. cavesbase must not link any gameplay classes. */
final class ForestCaveSurvey {
    private static final int SITES=4, SIDE=160, AREA=SIDE*SIDE, BORDER=16;
    private static final int[] DIR={-1,1,-SIDE,SIDE};
    private static final TicketType<ChunkPos> TICKET=TicketType.create("tas_save_check:forest_caves",
            Comparator.comparingLong(ChunkPos::toLong));
    private static CompletableFuture<Boolean> task;
    private static ForestCaveSurvey survey;
    private final String profile;
    private final ServerLevel level;
    private final SplittableRandom random;
    private final Totals total=new Totals();
    private final List<ChunkPos> sites=new ArrayList<>();
    private final List<ChunkPos> tickets=new ArrayList<>();
    private int started;

    static boolean tick(Minecraft mc) {
        if (task!=null) {
            if (!task.isDone()) return false;
            if (task.join()) return true;
        }
        var server=mc.getSingleplayerServer();
        task=server.submit(() -> {
            if (survey==null) survey=new ForestCaveSurvey(server.overworld());
            return survey.advance();
        });
        return false;
    }

    private ForestCaveSurvey(ServerLevel level) {
        this.level=level;
        String mode=System.getProperty("tas.saveCheck");
        boolean ranges=Boolean.getBoolean("tas.ranges"), baseline=mode.equals("cavesbase");
        expect((baseline || mode.equals("caves")) && !(baseline && ranges) && !Boolean.getBoolean("tas.fieldAudit"),
                "forest survey only accepts new worlds");
        expect(ModList.get().isLoaded("the_ancient_souls")!=baseline, "unexpected mod set");
        var world=level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        var seed=Long.getLong("tas.seedNumber",77113L);
        expect(world.getParent().endsWith("build/save-check/saves")
                && world.getFileName().toString().matches("tas-"+mode+"-"+(ranges?"ranges":"normal")+"-"+seed+"-[0-9]+")
                && level.getSeed()==seed, "unexpected survey world "+world);
        Class<?> generator=level.getChunkSource().getGenerator().getClass();
        expect(ranges ? generator.getName().equals("dev.theancientsouls.world.GreatRangesGenerator")
                : generator==NoiseBasedChunkGenerator.class,"wrong forest generator "+generator);
        profile=baseline?"vanilla":ranges?"ranges":"normal";
        random=new SplittableRandom(seed^0x4652455354L);
        System.out.println("TAS_FOREST_START "+profile+" seed="+seed+" generator="+generator.getName()+" world="+world);
    }

    // Blind site selection. Use only forest biome samples, never height, cave noise or discovered openings.
    private ChunkPos select() {
        for (int tries=0;tries<20000;tries++) {
            ChunkPos p=new ChunkPos(random.nextInt(-1024,1025),random.nextInt(-1024,1025));
            if (Math.max(Math.abs(p.x),Math.abs(p.z))<64 ||
                    sites.stream().anyMatch(q->Math.max(Math.abs(p.x-q.x),Math.abs(p.z-q.z))<64)) continue;
            int hits=0;
            if (!level.getUncachedNoiseBiome(p.x*4,18,p.z*4).is(Biomes.FOREST)) continue;
            for (int x=-12;x<=12;x+=12) for (int z=-12;z<=12;z+=12)
                if (level.getUncachedNoiseBiome(p.x*4+x,18,p.z*4+z).is(Biomes.FOREST)) hits++;
            if (hits>=8) return p;
        }
        throw new IllegalStateException("Not enough forest sites");
    }

    private boolean advance() {
        var cache=level.getChunkSource();
        if (tickets.isEmpty()) {
            var p=select();
            sites.add(p);
            started=level.getServer().getTickCount();
            System.out.println("TAS_FOREST_REQUEST "+profile+" site="+sites.size()+" center="+p);
            for (int z=-5;z<5;z++) for (int x=-5;x<5;x++) {
                var q=new ChunkPos(p.x+x,p.z+z);
                tickets.add(q);
                cache.addRegionTicket(TICKET,q,0,q);
            }
            return false;
        }
        boolean release=true;
        try {
            for (var q:tickets) if (cache.getChunkNow(q.x,q.z)==null) {
                expect(level.getServer().getTickCount()-started<3000,"forest FULL timeout "+q);
                release=false;
                return false;
            }
            var sample=new Patch(level,tickets.getFirst());
            for (var q:tickets) sample.read(cache.getChunkNow(q.x,q.z));
            sample.measure(profile,sites.size(),total);
        } finally {
            if (release) {
                for (var q:tickets) cache.removeRegionTicket(TICKET,q,0,q);
                tickets.clear();
            }
        }
        if (sites.size()<SITES) return false;
        total.report("TOTAL",profile,SITES);
        expect(total.columns==SITES*128*128 && total.forest>total.columns/2,"insufficient forest coverage");
        return true;
    }

    private static final class Totals {
        int columns,forest,open,deep12,deep24,zero,best,edge,forestOpen,forestDeep;
        void report(String kind,String mode,int site) {
            System.out.printf(Locale.ROOT,
                    "TAS_FOREST_%s %s seed=%d site=%d columns=%d forest=%d mouths=%d drop12=%d drop24=%d y0=%d maxDrop=%d edge=%d mouthsPer10k=%.3f drop12Per10k=%.3f forestMouths=%d forestDrop12=%d forestMouthsPer10k=%.3f forestDrop12Per10k=%.3f%n",
                    kind,mode,Long.getLong("tas.seedNumber",77113L),site,columns,forest,open,deep12,deep24,zero,best,edge,
                    1e4*open/columns,1e4*deep12/columns,forestOpen,forestDeep,1e4*forestOpen/forest,1e4*forestDeep/forest);
        }
    }

    // Index = column + (feet Y - minY)*AREA. Flood only cardinal steps with swept head clearance.
    private static final class Patch {
        static final byte CLEAR=1, FLOOR=2, VISITED=4, SURFACE=8;
        final ServerLevel level;
        final int x0,z0,min;
        final int[] sky=new int[AREA];
        final boolean[] forest=new boolean[AREA];
        final byte[] map;
        int[] queue=new int[AREA];
        int tail;

        Patch(ServerLevel level,ChunkPos start) {
            this.level=level;
            x0=start.getMinBlockX();
            z0=start.getMinBlockZ();
            min=level.getMinBuildHeight();
            map=new byte[AREA*(level.getHeight()+5)];
        }

        void read(LevelChunk chunk) {
            var pos=new BlockPos.MutableBlockPos();
            for (int x=chunk.getPos().getMinBlockX();x<=chunk.getPos().getMaxBlockX();x++)
                for (int z=chunk.getPos().getMinBlockZ();z<=chunk.getPos().getMaxBlockZ();z++) {
                    int col=x-x0+(z-z0)*SIDE;
                    int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
                    int i=col+(top-min)*AREA;
                    // A three-block descent sweeps two player blocks plus three above the landing.
                    for (int h=1;h<=5;h++) map[i+h*AREA]=CLEAR;
                    for (int y=top;y>=min;y--,i-=AREA) {
                        var state=chunk.getBlockState(pos.set(x,y,z));
                        if (state.isAir() || state.getFluidState().isEmpty() && state.canBeReplaced()
                                && state.getCollisionShape(chunk,pos).isEmpty()) {
                            map[i]=CLEAR;
                            continue;
                        }
                        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) ||
                                !state.isCollisionShapeFullBlock(chunk,pos)) continue;
                        if (sky[col]==0) sky[col]=i+AREA;
                        if ((map[i+AREA]&CLEAR)!=0 && (map[i+2*AREA]&CLEAR)!=0) map[i+AREA]|=FLOOR;
                    }
                    if (core(col)) forest[col]=level.getBiome(pos.set(x,y(sky[col]),z)).is(Biomes.FOREST);
                }
        }

        static boolean core(int col) {
            return col%SIDE>=BORDER && col%SIDE<SIDE-BORDER && col/SIDE>=BORDER && col/SIDE<SIDE-BORDER;
        }

        int y(int i) { return min+i/AREA; }
        BlockPos at(int i) { return new BlockPos(x0+i%SIDE,y(i),z0+i%AREA/SIDE); }

        void offer(int i) {
            if (tail==queue.length) queue=Arrays.copyOf(queue,2*tail);
            queue[tail++]=i;
        }

        boolean step(int from,int to) {
            if (to<0 || (map[to]&FLOOR)==0) return false;
            if (y(to)>y(from)) return (map[from+2*AREA]&CLEAR)!=0;
            for (int j=to+2*AREA;j/AREA<=from/AREA+1;j+=AREA) if ((map[j]&CLEAR)==0) return false;
            return true;
        }

        // An exposed shaft bottom is not an approach. Start on dry, locally open terrain and walk downhill.
        void approaches() {
            tail=0;
            for (int c=0;c<AREA;c++) {
                if (c%SIDE<8 || c%SIDE>=SIDE-8 || c/SIDE<8 || c/SIDE>=SIDE-8 || (map[sky[c]]&FLOOR)==0) continue;
                int count=0;
                for (int a=-8;a<=8;a+=8) for (int b=-8;b<=8;b+=8)
                    if (y(sky[c+a+b*SIDE])<=y(sky[c])+3) count++;
                if (count>=6) {
                    map[sky[c]]|=SURFACE;
                    offer(sky[c]);
                }
            }
            for (int k=0;k<tail;k++) {
                int i=queue[k],c=i%AREA;
                if (rim(c)) continue;
                for (int d:DIR) {
                    int j=sky[c+d];
                    int dy=y(j)-y(i);
                    if (dy<=1 && dy>=-3 && (map[j]&SURFACE)==0 && step(i,j)) {
                        map[j]|=SURFACE;
                        offer(j);
                    }
                }
            }
        }

        static boolean rim(int c) {
            return c%SIDE==0 || c%SIDE==SIDE-1 || c/SIDE==0 || c/SIDE==SIDE-1;
        }

        record Path(int start,int end,int drop,boolean edge) {}

        Path descend(int start,int first) {
            tail=0;
            offer(first);
            map[first]|=VISITED;
            int low=first;
            boolean interior=false,edge=false;
            for (int k=0;k<tail;k++) {
                int i=queue[k],c=i%AREA;
                if (y(i)<y(low)) low=i;
                int dx=i%SIDE-start%SIDE, dz=c/SIDE-start%AREA/SIDE;
                if (dx*dx+dz*dz>=36 && y(sky[c])-y(i)>=5) interior=true;
                if (rim(c)) { edge=true; continue; }
                for (int d:DIR) for (int dy=-3;dy<=1;dy++) {
                    int j=i+d+dy*AREA;
                    if (j<0 || j>=sky[c+d] || (map[j]&VISITED)!=0 || !step(i,j)) continue;
                    map[j]|=VISITED;
                    offer(j);
                }
            }
            for (int k=0;k<tail;k++) map[queue[k]]&=~VISITED;
            return interior ? new Path(start,low,Math.max(0,y(start)-y(low)),edge) : null;
        }

        void measure(String mode,int id,Totals sum) {
            approaches();
            var mouths=new ArrayList<Path>();
            Totals local=new Totals();
            for (int c=0;c<AREA;c++) if (core(c)) {
                local.columns++;
                if (forest[c]) local.forest++;
                int i=sky[c];
                if ((map[i]&SURFACE)==0) continue;
                for (int d:DIR) for (int dy=-3;dy<=1;dy++) {
                    int j=i+d+dy*AREA;
                    if (j>=sky[c+d] || !step(i,j)) continue;
                    if (level.structureManager().getStructureWithPieceAt(at(j),s->true).isValid()) continue;
                    var path=descend(i,j);
                    if (path!=null) mouths.add(path);
                }
            }
            // Join contiguous lips of the same opening (including head-high steps).
            while (!mouths.isEmpty()) {
                var group=new ArrayList<Path>();
                group.add(mouths.removeLast());
                for (int k=0;k<group.size();k++) {
                    var a=at(group.get(k).start);
                    for (int n=mouths.size()-1;n>=0;n--) {
                        var b=at(mouths.get(n).start);
                        if (Math.abs(a.getX()-b.getX())<=2 && Math.abs(a.getZ()-b.getZ())<=2
                                && Math.abs(a.getY()-b.getY())<=3) group.add(mouths.remove(n));
                    }
                }
                var best=group.stream().max(Comparator.comparingInt(Path::drop)).orElseThrow();
                boolean wooded=forest[best.start%AREA];
                boolean edge=group.stream().anyMatch(Path::edge);
                boolean zero=group.stream().anyMatch(p->y(p.end)<=0);
                for (var t:List.of(local,sum)) {
                    t.open++;
                    if (best.drop>=12) t.deep12++;
                    if (best.drop>=24) t.deep24++;
                    if (zero) t.zero++;
                    if (edge) t.edge++;
                    if (wooded) t.forestOpen++;
                    if (wooded && best.drop>=12) t.forestDeep++;
                    t.best=Math.max(t.best,best.drop);
                }
                System.out.printf("TAS_FOREST_MOUTH %s site=%d from=(%s) to=(%s) drop=%d forest=%s edge=%s%n",
                        mode,id,at(best.start).toShortString(),at(best.end).toShortString(),best.drop,wooded,edge);
            }
            sum.columns+=local.columns;
            sum.forest+=local.forest;
            local.report("SITE",mode,id);
        }
    }
}
