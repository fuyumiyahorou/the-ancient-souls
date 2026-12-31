package dev.theancientsouls.check;

import dev.theancientsouls.expedition.WorldPressure;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.saveddata.SavedData;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Short, fresh ranges-world probe. FULL surface transects and registry structure starts are separate samples. */
final class StructureSurvey55 {
    // The paired release comparison samples only early Overworld exploration.
    private static final boolean FRONTIER=Boolean.getBoolean("tas.survey56");
    private static final String MOD="the_ancient_souls";
    private static final TicketType<ChunkPos> TICKET=TicketType.create("tas_save_check:survey55",Comparator.comparingLong(ChunkPos::toLong));
    private static final int WIDTH=Boolean.getBoolean("tas.wide55")?128:64;
    private static final int[] STAGES={0,2,5};
    private static CompletableFuture<Boolean> pending;
    private static StructureSurvey55 probe;

    static boolean tick(Minecraft mc) {
        if(pending!=null) {
            if(!pending.isDone())return false;
            if(pending.join())return true;
        }
        var server=mc.getSingleplayerServer();
        pending=server.submit(()->{
            if(probe==null)probe=new StructureSurvey55(server.overworld());
            return probe.advance();
        });
        return false;
    }

    private final ServerLevel home;
    private final List<ChunkPos> tickets=new ArrayList<>();
    private final List<Loot> caches=new ArrayList<>();
    private final List<Loot> waypoints=new ArrayList<>();
    private final Map<String,Integer> tables=new TreeMap<>();
    private final List<Window> windows=new ArrayList<>();
    private int strip,index,requestTick,alreadyLoaded;
    private long requestNs;
    private record Loot(BlockPos pos,String table) {}
    private record Window(ServerLevel level,int stage,int x,int z) {}
    private record Start(String id,BoundingBox box) {}
    private record Line(String name,int x,int z,int dx,int dz,int length) {}
    private final List<Line> lines=new ArrayList<>();

    private StructureSurvey55(ServerLevel level) {
        home=level;
        var server=home.getServer();
        expect(Boolean.getBoolean("tas.survey55") && Boolean.getBoolean("tas.ranges")
                && !Boolean.getBoolean("tas.fieldAudit") && "caves".equals(System.getProperty("tas.saveCheck"))
                && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                && home.getSeed()==Long.getLong("tas.seedNumber",77113L) && WorldPressure.stage(home)==0,
                "need new isolated ranges world");
        var spawn=home.getSharedSpawnPos();
        lines.add(new Line("spawn_E",spawn.getX(),spawn.getZ(),1,0,128));
        lines.add(new Line("spawn_W",spawn.getX(),spawn.getZ(),-1,0,128));
        lines.add(new Line("spawn_S",spawn.getX(),spawn.getZ(),0,1,128));
        lines.add(new Line("spawn_N",spawn.getX(),spawn.getZ(),0,-1,128));
        // Absolute coordinates are held constant, including when biome scaling moves spawn.
        lines.add(new Line("north",6144,-1280,0,1,512));
        lines.add(new Line("south",1536,5376,0,1,512));
        var levels=new ArrayList<ServerLevel>();
        server.getAllLevels().forEach(levels::add);
        levels.sort(Comparator.comparing(l->l.dimension().location().toString()));
        for(int stage:STAGES)for(var dim:levels) {
            if(FRONTIER && (stage!=0 || dim!=home))continue;
            if(stage==0 && dim!=home)continue;
            if(dim.dimension().location().getNamespace().equals(MOD) && stage!=5)continue;
            windows.add(new Window(dim,stage,400+128*stage,-448));
        }
        System.out.printf("TAS_STRUCTURE_START seed=%d spawn=%s generator=%s windows=%d%n",
                home.getSeed(),spawn.toShortString(),home.getChunkSource().getGenerator().getClass().getName(),windows.size());
    }

    // Use the same isolated saved-ledger publication as PressureCheck. All subsequent starts are natural.
    private void stage(int wanted) {
        if(WorldPressure.stage(home)==wanted)return;
        var tag=new CompoundTag();
        tag.putInt("ProgressVersion",1);
        tag.putBoolean("Nether",wanted==5);
        tag.putBoolean("End",wanted==5);
        var bosses=new CompoundTag();
        for(int i=0;i<(wanted==5?10:3);i++)bosses.putInt("survey55_"+i,wanted==5?3:4);
        tag.put("boss",bosses);
        try {
            var load=Class.forName("dev.theancientsouls.expedition.PressureData")
                    .getDeclaredMethod("load",CompoundTag.class,HolderLookup.Provider.class);
            load.setAccessible(true);
            var data=(SavedData)load.invoke(null,tag,home.registryAccess());
            home.getDataStorage().set(MOD+"_world_pressure",data);
            var refresh=WorldPressure.class.getDeclaredMethod("refresh",ServerLevel.class);
            refresh.setAccessible(true);
            refresh.invoke(null,home);
        } catch(ReflectiveOperationException e) { throw new IllegalStateException(e); }
        expect(WorldPressure.stage(home)==wanted,"stage "+wanted);
    }

    private boolean advance() {
        if(strip<3) {
            if(tickets.isEmpty())request();
            else if(ready())strip++;
            return false;
        }
        if(index<windows.size()) {
            var window=windows.get(index);
            if(survey==null) {
                stage(window.stage);
                survey=new Survey(window);
            }
            if(survey.advance()) {
                index++;
                survey=null;
            }
            return false;
        }
        if(!FRONTIER && strip<6) {
            if(tickets.isEmpty())request();
            else if(ready())strip++;
            return false;
        }
        System.out.println("TAS_STRUCTURE_OK windows="+index+" routes="+lines.size());
        return true;
    }

    private ServerLevel region() {
        return switch(strip) {
            case 3 -> home.getServer().getLevel(Level.NETHER);
            case 4 -> home.getServer().getLevel(Level.END);
            default -> home;
        };
    }

    private void request() {
        var cache=region().getChunkSource();
        int first=strip==0?0:strip+3,last=strip==0?3:first;
        var set=new LinkedHashSet<ChunkPos>();
        if(FRONTIER) {
            var anchor=lines.get(first);
            int cx=anchor.x>>4,cz=anchor.z>>4;
            for(int x=cx-11;x<cx+11;x++)for(int z=cz-11;z<cz+11;z++)set.add(new ChunkPos(x,z));
        } else if(strip>=3) {
            for(int x=192;x<200;x++)for(int z=192;z<200;z++)set.add(new ChunkPos(x,z));
        } else for(int i=first;i<=last;i++) {
            var line=lines.get(i);
            for(int d=0;d<line.length;d++)for(int lateral=-32;lateral<32;lateral++) {
                int x=line.x+line.dx*d+Math.abs(line.dz)*lateral;
                int z=line.z+line.dz*d+Math.abs(line.dx)*lateral;
                set.add(new ChunkPos(x>>4,z>>4));
            }
        }
        tickets.addAll(set);
        alreadyLoaded=0;
        for(var p:tickets)if(cache.getChunkNow(p.x,p.z)!=null)alreadyLoaded++;
        requestTick=home.getServer().getTickCount();
        requestNs=System.nanoTime();
        for(var p:tickets)cache.addRegionTicket(TICKET,p,0,p);
    }
    private boolean ready() {
        var cache=region().getChunkSource();
        boolean release=true;
        try {
            for(var p:tickets)if(cache.getChunkNow(p.x,p.z)==null) {
                expect(home.getServer().getTickCount()-requestTick<850,"FULL timeout "+p);
                release=false;
                return false;
            }
            long elapsed=System.nanoTime()-requestNs;
            caches.clear();
            waypoints.clear();
            tables.clear();
            var biomes=new TreeMap<String,Integer>();
            for(var p:tickets) {
                var chunk=cache.getChunkNow(p.x,p.z);
                var at=p.getMiddleBlockPosition(chunk.getHeight(Heightmap.Types.WORLD_SURFACE,p.getMiddleBlockX(),p.getMiddleBlockZ()));
                biomes.merge(chunk.getNoiseBiome(at.getX()>>2,at.getY()>>2,at.getZ()>>2)
                        .unwrapKey().orElseThrow().location().getPath(),1,Integer::sum);
                read(chunk);
            }
            System.out.printf(Locale.ROOT,"TAS_STRUCTURE_FULL strip=%d dimension=%s stage=%d chunks=%d warm=%d elapsed_ms=%.2f ticks=%d surface_caches=%d biomes=%s tables=%s%n",
                    strip,region().dimension().location(),WorldPressure.stage(home)+1,tickets.size(),alreadyLoaded,elapsed/1e6,
                    home.getServer().getTickCount()-requestTick,caches.size(),biomes,tables);
            waypointStats();
            if(FRONTIER) frontierStats();
            if(!FRONTIER && strip==0)lines.subList(0,4).forEach(this::measure);
            else if(!FRONTIER && strip<3)measure(lines.get(strip+3));
            return true;
        } finally {
            if(release) {
                for(var p:tickets)cache.removeRegionTicket(TICKET,p,0,p);
                tickets.clear();
            }
        }
    }

    private void frontierStats() {
        var registry=home.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var counts=new TreeMap<String,Integer>();
        var positions=new ArrayList<BlockPos>();
        int harvest=0;
        var areas=new ArrayList<BoundingBox>();
        for(var p:tickets) {
            var chunk=home.getChunkSource().getChunkNow(p.x,p.z);
            harvest+=RoadsideSurvey56.harvestSites(chunk);
            chunk.getAllStarts().forEach((structure,start)->{
                var id=registry.getKey(structure);
                if(start.isValid() && id!=null && id.getNamespace().equals(MOD))
                    counts.merge(id.getPath(),1,Integer::sum);
                if(start.isValid() && id!=null && id.toString().equals(MOD+":frontier"))
                    areas.add(start.getBoundingBox());
            });
            for(var pos:chunk.getBlockEntitiesPos()) {
                var box=chunk.getBlockEntity(pos);
                if(!(box instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity))continue;
                var tag=box.getPersistentData();
                if(tag.contains(MOD+":waypoint") || tag.contains(MOD+":wayfarer_stop") || tag.contains(MOD+":wayfarer_cache"))
                    positions.add(pos);
            }
        }
        long near=positions.stream().filter(a->positions.stream().anyMatch(b->!a.equals(b)
                && Math.hypot(a.getX()-b.getX(),a.getZ()-b.getZ())<=50)).count();
        System.out.printf("TAS_FRONTIER strip=%d chunks=%d marked=%d near50=%d harvest=%d starts=%s%n",
                strip,tickets.size(),positions.size(),near,harvest,counts);
        for(var area:areas) {
            var c=area.getCenter();
            var chests=caches.stream().filter(p->area.isInside(p.pos)&&p.table.startsWith("chests/frontier/")).toList();
            var guards=home.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,
                    net.minecraft.world.phys.AABB.of(area),mob->mob.getTags().contains(MOD+":frontier_post"));
            boolean full=tickets.contains(new ChunkPos(area.minX()>>4,area.minZ()>>4))
                    &&tickets.contains(new ChunkPos(area.maxX()>>4,area.maxZ()>>4));
            System.out.printf("TAS_FRONTIER_SITE pos=%s interior=%s guards=%d chests=%s%n",
                    c.toShortString(),full,guards.size(),chests.stream().map(Loot::table).toList());
            if(full) {
                expect(chests.stream().map(Loot::table).distinct().count()==3,"incomplete frontier caches at "+c);
                expect(guards.size()==4,"incomplete stage I garrison at "+c);
            }
        }
    }

    private void read(LevelChunk chunk) {
        for(var pos:chunk.getBlockEntitiesPos()) {
            if(!(chunk.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box) || box.getLootTable()==null)continue;
            var key=box.getLootTable().location();
            if(!key.getNamespace().equals(MOD))continue;
            tables.merge(key.getPath(),1,Integer::sum);
            // Island ruins can share a supplies table with a waypoint. Count only the
            // original feature's marked barrel with the matching type and location.
            if(key.getPath().startsWith("chests/waypoints/")) {
                var tag=box.getPersistentData();
                String kind=tag.getString(MOD+":waypoint");
                if(!kind.isEmpty() && key.getPath().equals("chests/waypoints/"+kind)
                        && tag.getLong(MOD+":waypoint_anchor")==pos.asLong())
                    waypoints.add(new Loot(pos.immutable(),key.getPath()));
            }
            if(region()!=home)continue;
            int ground=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ());
            if(pos.getY()<ground-12)continue;
            caches.add(new Loot(pos.immutable(),key.getPath()));
        }
    }

    // The feature's one marked barrel per site also allows counting underground challenges.
    // Resolve its classifier only when such a barrel exists, leaving the old release independent.
    private void waypointStats() {
        var hard=new ArrayList<Loot>();
        if(!waypoints.isEmpty())try {
            var classifier=Class.forName("dev.theancientsouls.waypoints.Waypoints").getMethod("challenge",String.class);
            for(var point:waypoints)if(Boolean.TRUE.equals(classifier.invoke(null,point.table)))hard.add(point);
        } catch(ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        int min=Integer.MAX_VALUE,repeats=0;
        for(int i=0;i<waypoints.size();i++)for(int j=0;j<i;j++) {
            var a=waypoints.get(i);
            var b=waypoints.get(j);
            int d=(int)Math.round(Math.hypot(a.pos.getX()-b.pos.getX(),a.pos.getZ()-b.pos.getZ()));
            if(a.table.equals(b.table) && d<64)repeats++;
            if(hard.contains(a) && hard.contains(b))min=Math.min(min,d);
        }
        System.out.printf("TAS_STRUCTURE_WAYPOINTS strip=%d sites=%d types=%d challenges=%d min_spacing=%d repeats_lt64=%d%n",
                strip,waypoints.size(),waypoints.stream().map(Loot::table).distinct().count(),hard.size(),
                min==Integer.MAX_VALUE?-1:min,repeats);
    }

    // Distances are projections onto a straight route, including the empty prefix and suffix.
    // Same-table containers within 16 blocks form one stop. This does not claim visibility or walkability.
    private void measure(Line line) {
        var seen=new ArrayList<Loot>();
        var hits=new TreeMap<Integer,List<String>>();
        caches.sort(Comparator.comparingInt(c->(c.pos.getX()-line.x)*line.dx+(c.pos.getZ()-line.z)*line.dz));
        for(var c:caches) {
            int x=c.pos.getX()-line.x,z=c.pos.getZ()-line.z;
            int d=x*line.dx+z*line.dz,side=x*Math.abs(line.dz)+z*Math.abs(line.dx);
            if(d<0 || d>=line.length || side< -32 || side>=32)continue;
            if(seen.stream().anyMatch(old->old.table.equals(c.table) && old.pos.distSqr(c.pos)<=256))continue;
            seen.add(c);
            hits.computeIfAbsent(d,k->new ArrayList<>()).add(c.table);
        }
        int last=0,longest=0;
        for(int d:hits.keySet()) {
            longest=Math.max(longest,d-last);
            last=d;
        }
        System.out.printf("TAS_STRUCTURE_ROUTE name=%s x=%d z=%d length=%d width=64 first=%d longest=%d stops=%d kinds=%d hits=%s%n",
                line.name,line.x,line.z,line.length,hits.isEmpty()?-1:hits.firstKey(),Math.max(longest,line.length-last),
                seen.size(),seen.stream().map(Loot::table).distinct().count(),hits);
    }

    private Survey survey;

    private static final class Survey {
        final Window window;
        final Queue<ChunkPos> candidates=new ArrayDeque<>();
        final List<Start> starts=new ArrayList<>();
        final Map<String,Integer> rolled=new TreeMap<>(),generated=new TreeMap<>();
        int measured;
        long nanos;

        Survey(Window window) {
            this.window=window;
            var source=window.level.getChunkSource();
            var state=source.getGeneratorState();
            var unique=new TreeSet<ChunkPos>(Comparator.comparingInt((ChunkPos p)->p.z).thenComparingInt(p->p.x));
            for(var holder:state.possibleStructureSets()) {
                var id=holder.unwrapKey().orElseThrow().location();
                if(!id.getNamespace().equals(MOD))continue;
                var placement=holder.value().placement();
                expect(placement instanceof RandomSpreadStructurePlacement,"unmeasured placement "+id);
                var spread=(RandomSpreadStructurePlacement)placement;
                int step=spread.spacing();
                for(int x=Math.floorDiv(window.x,step)*step;x<window.x+WIDTH;x+=step)
                    for(int z=Math.floorDiv(window.z,step)*step;z<window.z+WIDTH;z+=step) {
                        var p=spread.getPotentialStructureChunk(window.level.getSeed(),x,z);
                        if(p.x<window.x || p.z<window.z || p.x>=window.x+WIDTH || p.z>=window.z+WIDTH
                                || !spread.isStructureChunk(state,p.x,p.z))continue;
                        unique.add(p);
                        rolled.merge(id.getPath(),1,Integer::sum);
                    }
            }
            candidates.addAll(unique);
        }

        boolean advance() {
            var level=window.level;
            var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            for(int n=0;n<6 && !candidates.isEmpty();n++) {
                var p=candidates.remove();
                long begin=System.nanoTime();
                var chunk=level.getChunk(p.x,p.z,ChunkStatus.STRUCTURE_STARTS);
                nanos+=System.nanoTime()-begin;
                measured++;
                for(var entry:chunk.getAllStarts().entrySet()) {
                    var key=registry.getKey(entry.getKey());
                    var start=entry.getValue();
                    if(key==null || !key.getNamespace().equals(MOD) || !start.isValid())continue;
                    generated.merge(key.getPath(),1,Integer::sum);
                    starts.add(new Start(key.getPath(),start.getBoundingBox()));
                }
            }
            if(!candidates.isEmpty())return false;
            report();
            return true;
        }

        void report() {
            var nearest=new ArrayList<Integer>();
            int overlap=0,repeat=0;
            for(int i=0;i<starts.size();i++) {
                var a=starts.get(i);
                var pa=a.box.getCenter();
                int best=Integer.MAX_VALUE;
                for(int j=0;j<starts.size();j++)if(j!=i) {
                    var b=starts.get(j);
                    var pb=b.box.getCenter();
                    int d=(int)Math.round(Math.hypot(pa.getX()-pb.getX(),pa.getZ()-pb.getZ()));
                    best=Math.min(best,d);
                    if(j>i && a.id.equals(b.id) && d<128)repeat++;
                    if(j>i && a.box.intersects(b.box)) {
                        overlap++;
                        System.out.println("TAS_STRUCTURE_INTERSECTION a="+a+" b="+b);
                    }
                }
                if(best!=Integer.MAX_VALUE)nearest.add(best);
            }
            Collections.sort(nearest);
            System.out.printf(Locale.ROOT,
                    "TAS_STRUCTURE_WINDOW dimension=%s stage=%d x=%d z=%d width_chunks=%d rolls=%d sampled=%d valid_starts=%d types=%d nearest_min=%d nearest_p50=%d repeats_lt128=%d overlap3d=%d starts_ms=%.3f generated=%s candidates=%s%n",
                    window.level.dimension().location(),window.stage+1,window.x,window.z,WIDTH,
                    rolled.values().stream().mapToInt(Integer::intValue).sum(),measured,starts.size(),generated.size(),
                    nearest.isEmpty()?-1:nearest.getFirst(),nearest.isEmpty()?-1:nearest.get((nearest.size()-1)/2),
                    repeat,overlap,nanos/1e6,generated,rolled);
        }
    }
}
