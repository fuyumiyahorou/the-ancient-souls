package dev.theancientsouls.adventure.cache;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.TribalGenerationTests.StructureWindow;
import dev.theancientsouls.expedition.WorldPressure;
import java.nio.file.Files;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AnnexGenerationTests {
    private static final int OPS=24;

    // Measure only the hook after the primary structure has been selected. Do not time
    // pressure changes, prefiltering or chunk loads together with the paired probes.
    private static long timed(ServerLevel level,StructureStart base,boolean active) {
        try (var fixture=new DelveBattlePressure(level)) {
            if (active) WorldPressure.record(level,"boss","annex_sample",5);
            var source=level.getChunkSource();
            int count=0;
            long started=System.nanoTime();
            for (int i=0;i<OPS;i++) {
                var next=AdvancedAnnex.extend(level.registryAccess(),source.getGenerator(),source.randomState(),
                        level.getSeed(),level,base);
                count+=next.getPieces().size()-base.getPieces().size();
            }
            long elapsed=System.nanoTime()-started;
            if (count!=(active ? OPS : 0)) throw new AssertionError("wrong probe path "+count);
            return elapsed/OPS;
        }
    }

    @GameTest(template="empty",batch="annex_cost",timeoutTicks=600)
    public static void pairedAnnexSelection(GameTestHelper t) {
        var level=t.getLevel();
        var id=ResourceLocation.withDefaultNamespace("buried_treasure");
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(id);
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        try (var isolated=new DelveBattlePressure(level)) {
            var pos=new ChunkPos(521,817);
            while (Math.floorMod(AdvancedAnnex.roll(level.getSeed(),pos,id),3)!=0) pos=new ChunkPos(pos.x+1,pos.z);
            var base=structure.generate(level.registryAccess(),generator,generator.getBiomeSource(),source.randomState(),
                    level.getStructureManager(),level.getSeed(),pos,0,level,biome->true);
            t.assertTrue(base.isValid() && base.getPieces().size()==1,"baseline changed");
            long[] ordinary=new long[11],chosen=new long[11];
            for (int i=-4;i<ordinary.length;i++) {
                boolean first=(i&1)==0;
                long a=timed(level,base,first), b=timed(level,base,!first);
                if (i<0) continue;
                ordinary[i]=first?b:a;
                chosen[i]=first?a:b;
            }
            Arrays.sort(ordinary);
            Arrays.sort(chosen);
            LogUtils.getLogger().info("TAS_ANNEX_COST flat treasure {} warmup=4 rounds=11 ops={} ns/op"
                    +" stage1_median={} stage2_selected_median={} stage1_sorted={} stage2_sorted={}",
                    pos,OPS,ordinary[5],chosen[5],Arrays.toString(ordinary),Arrays.toString(chosen));
        }
        t.succeed();
    }

    private static boolean ledge(ServerLevel level,BlockPos at) {
        var source=level.getChunkSource();
        for (int dx=-6;dx<=6;dx+=6) for (int dz=-6;dz<=6;dz+=6) {
            var col=source.getGenerator().getBaseColumn(at.getX()+dx,at.getZ()+dz,level,source.randomState());
            int y=at.getY();
            if (!col.getBlock(y-2).isSolid() || !col.getBlock(y+1).isAir()
                    || !col.getBlock(y+3).isAir() || !col.getBlock(y+5).isAir()) return false;
        }
        return true;
    }

    @GameTest(template="empty",batch="annex_generation",timeoutTicks=1800)
    public static void freshNetherFossilAndTwoStores(GameTestHelper t) {
        if (!(t.getLevel().getServer() instanceof GameTestServer server))
            throw new AssertionError("requires disposable GameTest server");
        var level=server.getLevel(Level.NETHER);
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        var id=ResourceLocation.withDefaultNamespace("nether_fossil");
        var fossil=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(id);
        var spread=(RandomSpreadStructurePlacement)level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ResourceLocation.withDefaultNamespace("nether_fossils")).placement();
        var directory=server.getWorldPath(LevelResource.ROOT).resolve("DIM-1/region");
        int loads=0;
        try (var isolated=new DelveBattlePressure(level); var window=new StructureWindow(server,level)) {
            WorldPressure.record(level,"boss","annex_sample",5);
            for (int i=0;i<12000 && loads<5;i++) {
                var p=spread.getPotentialStructureChunk(level.getSeed(),(2031+i%120)*spread.spacing(),
                        (-1359+i/120)*spread.spacing());
                if ((p.x&31)<4 || (p.x&31)>27 || (p.z&31)<4 || (p.z&31)>27
                        || Math.floorMod(AdvancedAnnex.roll(level.getSeed(),p,id),3)!=0
                        || !spread.isStructureChunk(source.getGeneratorState(),p.x,p.z)
                        || !Files.notExists(directory.resolve("r."+(p.x>>5)+"."+(p.z>>5)+".mca"))
                        || source.getChunkNow(p.x,p.z)!=null) continue;
                var start=fossil.generate(level.registryAccess(),generator,generator.getBiomeSource(),source.randomState(),
                        level.getStructureManager(),level.getSeed(),p,0,level,fossil.biomes()::contains);
                if (!start.isValid() || !(start.getPieces().getLast() instanceof AnnexPiece wing)) continue;
                t.assertTrue(wing.getBoundingBox().maxY()<generator.getMinY()+generator.getGenDepth()
                        && wing.getBoundingBox().maxY()<128,"wing above Nether roof "+wing.at);
                if (!ledge(level,wing.at)) continue;
                var chunkPos=new ChunkPos(wing.at);
                if (source.getChunkNow(chunkPos.x,chunkPos.z)!=null) continue;
                loads++;
                long begin=System.nanoTime();
                var chunk=level.getChunk(chunkPos.x,chunkPos.z);
                var original=level.getChunk(p.x,p.z).getStartForStructure(fossil);
                long loadNs=System.nanoTime()-begin;
                LogUtils.getLogger().info("TAS_ANNEX_LOAD attempt={} seed={} fossil={} wing={} chunk_pair_ns={}",
                        loads,level.getSeed(),p,wing.at,loadNs);
                if (original==null || !original.isValid() || !(original.getPieces().getLast() instanceof AnnexPiece stored)
                        || !level.getBlockState(wing.at.below()).is(Blocks.SOUL_SOIL)) continue;
                t.assertTrue(stored.stage==1 && stored.seed==wing.seed && stored.at.equals(wing.at)
                        && chunk.getReferencesForStructure(fossil).contains(p.toLong()),"natural start mismatch");
                int bones=0, gold=0;
                for (var at:chunk.getBlockEntitiesPos()) {
                    if (!stored.getBoundingBox().isInside(at)
                            || !(level.getBlockEntity(at) instanceof BarrelBlockEntity barrel)) continue;
                    if (barrel.getItem(0).is(Items.BONE)) bones++;
                    if (barrel.getItem(0).is(Items.GOLD_NUGGET)) gold++;
                }
                if (bones==0 && gold==0) continue;
                t.assertTrue(bones==1 && gold==1,"missing split supplies");
                LogUtils.getLogger().info("TAS_ANNEX_NATURAL_OK fossil={} wing={} bones={} gold={}",p,wing.at,bones,gold);
                t.succeed();
                return;
            }
        }
        throw new AssertionError("no natural fossil annex in fresh candidate sample, loads="+loads);
    }
}
