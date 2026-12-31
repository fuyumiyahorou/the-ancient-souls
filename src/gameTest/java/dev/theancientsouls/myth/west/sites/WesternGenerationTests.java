package dev.theancientsouls.myth.west.sites;

import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.TribalGenerationTests.StructureWindow;
import dev.theancientsouls.expedition.WorldPressure;
import java.nio.file.Files;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WesternGenerationTests {
    private static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath(MOD_ID,"cerberus_ruins");

    private static WesternSite fresh(ServerLevel level) {
        var placement=(RandomSpreadStructurePlacement)level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ID).placement();
        var region=level.getServer().getWorldPath(LevelResource.ROOT).resolve("DIM-1/region");
        for (int i=0;i<1200;i++) {
            var pos=placement.getPotentialStructureChunk(level.getSeed(),(570+i%40)*placement.spacing(),
                    (348+i/40)*placement.spacing());
            if ((pos.x&31)<4 || (pos.z&31)<4 || (pos.x&31)>27 || (pos.z&31)>27
                    || !Files.notExists(region.resolve("r."+(pos.x>>5)+"."+(pos.z>>5)+".mca"))
                    || level.getChunkSource().getChunkNow(pos.x,pos.z)!=null
                    || !placement.isStructureChunk(level.getChunkSource().getGeneratorState(),pos.x,pos.z)) continue;
            var site=WesternSites.survey(level,pos,"cerberus",WorldPressure.generationStage(level));
            if (site!=null) return site;
        }
        throw new AssertionError("no fresh underworld candidate");
    }

    @GameTest(template="empty",batch="western_generation",timeoutTicks=1200)
    public static void crossChunkUnderworldCourt(GameTestHelper t) {
        if (!(t.getLevel().getServer() instanceof GameTestServer server))
            throw new AssertionError("only for the disposable GameTest server");
        var level=server.getLevel(Level.NETHER);
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
        try (var pressure=new DelveBattlePressure(level); var enabled=new StructureWindow(server,level)) {
            for (int i=0;i<8;i++) WorldPressure.record(level,"boss","western_test_"+i,5);
            for (int i=0;i<4;i++) for (var type:new String[]{"special","elite"})
                WorldPressure.record(level,type,"western_test_"+i,3);
            t.assertTrue(WorldPressure.generationStage(level)==3,"stage fixture");
            var site=fresh(level);
            var center=site.center();
            var pos=new ChunkPos(center);
            var chunk=level.getChunk(pos.x,pos.z);
            var start=chunk.getStartForStructure(structure);
            t.assertTrue(start!=null && start.isValid() && site.equals(((WesternPiece)start.getPieces().getFirst()).site),
                    "no matching natural ruins "+pos);
            t.assertTrue(level.getBlockState(center.below()).is(Blocks.NETHER_BRICKS) && level.getBlockState(center).isAir()
                    && level.getBlockState(center.above(9)).isAir(),"blocked guardian court");
            for (int x:new int[]{-24,24}) {
                var at=center.offset(x,0,(site.seed()&1)==0?3:-3);
                t.assertTrue(site.equals(WesternSite.read(level.getChunkAt(at).getExistingDataOrNull(WesternSites.SITE.get()))),
                        "missing side marker "+at);
                t.assertTrue(level.getBlockEntity(at) instanceof BarrelBlockEntity barrel && !barrel.isEmpty()
                        && barrel.getLootTable()==null,"missing static wing loot "+at);
            }
            for (int i=0;i<=29;i++) {
                var at=center.south(i);
                t.assertTrue(level.getBlockState(at.below()).isSolid() && level.getBlockState(at).isAir()
                        && level.getBlockState(at.above()).isAir(),"blocked gate "+at);
            }
        }
        t.succeed();
    }
}
