package dev.theancientsouls.check;

import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Read the actual seeded generator without creating route chunks. No gameplay references in the vanilla JVM. */
final class BiomeSpanSurvey {
    private static final int[] OFFSETS={-6144,-1536,1536,6144};
    private static final int STRIDE=16, RANGE=8192, SAMPLES=2*RANGE/STRIDE;
    private static final String[] WINDS={"E","SE","S","SW","W","NW","N","NE"};
    private static CompletableFuture<Boolean> task;
    private static BiomeSpanSurvey survey;
    private final ServerLevel level;
    private final BiomeManager zoom;
    private final String profile;
    private final BlockPos spawn;
    private final String origin;
    private final Stats same=new Stats(), similar=new Stats(), woodland=new Stats();
    private final String[] line=new String[SAMPLES];
    private int next,land,water,caves,wind,distance,change,changeLand,changeFamily;
    private String to;

    static boolean tick(Minecraft mc) {
        if (task!=null) {
            if (!task.isDone()) return false;
            if (task.join()) return true;
        }
        var server=mc.getSingleplayerServer();
        task=server.submit(()->{
            if (survey==null) survey=new BiomeSpanSurvey(server.overworld());
            return survey.advance();
        });
        return false;
    }

    private BiomeSpanSurvey(ServerLevel level) {
        this.level=level;
        boolean ranges=Boolean.getBoolean("tas.ranges");
        var mode=System.getProperty("tas.saveCheck");
        boolean base="cavesbase".equals(mode);
        profile=base?"vanilla":ranges?"ranges":"normal";
        var world=level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        long seed=Long.getLong("tas.seedNumber",77113L);
        expect((Boolean.getBoolean("tas.span55") || Boolean.getBoolean("tas.fieldAudit")) && (base || "caves".equals(mode)) && !(base && ranges)
                && world.getParent().endsWith("build/save-check/saves")
                && world.getFileName().toString().matches("tas-"+mode+"-"+(ranges?"ranges":"normal")+"-"+seed+"-[0-9]+")
                && level.getSeed()==seed && ModList.get().isLoaded("the_ancient_souls")!=base,"bad span fixture "+world);
        Class<?> generator=level.getChunkSource().getGenerator().getClass();
        expect(ranges ? generator.getName().equals("dev.theancientsouls.world.GreatRangesGenerator")
                : generator==NoiseBasedChunkGenerator.class,"wrong span generator "+generator);
        zoom=new BiomeManager(level::getUncachedNoiseBiome,BiomeManager.obfuscateSeed(seed));
        spawn=level.getSharedSpawnPos();
        origin=sample(spawn.getX(),spawn.getZ());
        System.out.printf("TAS_SPAN_START %s seed=%d world=%s spawn=(%s) origin=%s actual=%s%n",
                profile,seed,world,spawn.toShortString(),origin,level.getBiome(spawn).unwrapKey().orElseThrow().location());
    }

    private String sample(int x,int z) {
        var cache=level.getChunkSource();
        int y=cache.getGenerator().getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,level,cache.randomState());
        return zoom.getBiome(new BlockPos(x,y,z)).unwrapKey().orElseThrow().location().getPath();
    }

    private static String family(String id) {
        if (id.endsWith("ocean") || id.endsWith("river")) return "water";
        return switch (id) {
            case "deep_dark","lush_caves","dripstone_caves" -> "cave";
            case "forest","flower_forest","birch_forest","old_growth_birch_forest","dark_forest","cherry_grove" -> "forest";
            case "taiga","old_growth_pine_taiga","old_growth_spruce_taiga","snowy_taiga","frostwood","grove" -> "taiga";
            case "plains","sunflower_plains","meadow" -> "plains";
            case "snowy_plains","ice_spikes" -> "snowy_plains";
            case "savanna","savanna_plateau","windswept_savanna" -> "savanna";
            case "windswept_hills","windswept_gravelly_hills","windswept_forest" -> "windswept";
            case "jungle","sparse_jungle","bamboo_jungle" -> "jungle";
            case "badlands","eroded_badlands","wooded_badlands" -> "badlands";
            case "swamp","mangrove_swamp" -> "swamp";
            case "frozen_peaks","jagged_peaks","stony_peaks","snowy_slopes" -> "peaks";
            case "beach","snowy_beach","stony_shore" -> "coast";
            default -> id;
        };
    }

    private static boolean land(String family) { return !family.equals("water") && !family.equals("cave"); }

    private boolean advance() {
        for (int budget=0;budget<64;budget++) {
            if (next<2*OFFSETS.length*SAMPLES) {
                int route=next/SAMPLES, i=next%SAMPLES;
                int fixed=OFFSETS[route%OFFSETS.length], moving=-RANGE+i*STRIDE+STRIDE/2;
                var id=route<OFFSETS.length ? sample(moving,fixed) : sample(fixed,moving);
                var f=family(id);
                if (land(f)) land++;
                else if (f.equals("water")) water++;
                else caves++;
                line[i]=id;
                next++;
                if (i==SAMPLES-1) {
                    countRuns(route,false);
                    countRuns(route,true);
                }
            } else if (wind<WINDS.length) {
                distance+=4;
                double radians=wind*Math.PI/4;
                var id=sample(spawn.getX()+(int)Math.round(distance*Math.cos(radians)),
                        spawn.getZ()+(int)Math.round(distance*Math.sin(radians)));
                String f=family(id);
                if (!origin.equals(id) && change==0) { change=distance; to=id; }
                if (land(f) && !origin.equals(id) && changeLand==0) changeLand=distance;
                if (land(f) && !family(origin).equals(f)) changeFamily=distance;
                if (changeFamily!=0 || distance==4096) {
                    System.out.printf("TAS_SPAN_SPAWN %s seed=%d dir=%s origin=%s first=%d to=%s otherLand=%d otherFamily=%d%n",
                            profile,level.getSeed(),WINDS[wind],origin,change,to,changeLand,changeFamily);
                    wind++;
                    change=changeLand=changeFamily=distance=0;
                    to=null;
                }
            } else {
                expect(land+water+caves==next && land>0 && similar.n>0 && same.n>0,"span coverage");
                System.out.printf("TAS_SPAN_TOTAL %s seed=%d routes=%d step=%d samples=%d land=%d water=%d cave=%d%n",
                        profile,level.getSeed(),OFFSETS.length*2,STRIDE,next,land,water,caves);
                same.report("identical");
                similar.report("family");
                woodland.report("forest");
                return true;
            }
        }
        return false;
    }

    // Drop both clipped end runs, never bridge a river or underground sample.
    private void countRuns(int route,boolean merge) {
        for (int start=0;start<SAMPLES;) {
            String key=merge?family(line[start]):line[start];
            int end=start+1;
            while (end<SAMPLES && key.equals(merge?family(line[end]):line[end])) end++;
            if (start>0 && end<SAMPLES && land(family(line[start]))) {
                var sink=merge?similar:same;
                sink.add(route,start,end,key);
                if (merge && key.equals("forest")) woodland.add(route,start,end,key);
            }
            start=end;
        }
    }

    private final class Stats {
        final TreeMap<Integer,Integer> hist=new TreeMap<>();
        int n,max;
        String longest;
        void add(int route,int start,int end,String key) {
            int len=(end-start)*STRIDE;
            hist.merge(len,1,Integer::sum);
            n++;
            if (len>max) {
                max=len;
                longest=key+"@"+(route<OFFSETS.length?"x":"z")+"="+(-RANGE+start*STRIDE+STRIDE/2)
                        +",fixed="+OFFSETS[route%OFFSETS.length];
            }
        }
        int quantile(int pct) {
            int need=(pct*n+99)/100;
            for (var pair:hist.entrySet()) if ((need-=pair.getValue())<=0) return pair.getKey();
            return 0;
        }
        void report(String kind) {
            String counts=hist.entrySet().stream().map(p->p.getKey()+":"+p.getValue()).collect(Collectors.joining(","));
            System.out.printf("TAS_SPAN_RUN %s seed=%d kind=%s n=%d p50=%d p90=%d max=%d longest=%s hist=%s%n",
                    profile,level.getSeed(),kind,n,quantile(50),quantile(90),max,longest,counts);
        }
    }
}
