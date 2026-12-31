package dev.theancientsouls.end.city;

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
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PalaceGenerationTests {
    private static PalaceSite fresh(ServerLevel level,Structure city) {
        var placement=(RandomSpreadStructurePlacement)level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ResourceLocation.withDefaultNamespace("end_cities")).placement();
        var dir=level.getServer().getWorldPath(LevelResource.ROOT).resolve("DIM1/region");
        for (int i=0;i<1800;i++) {
            var p=placement.getPotentialStructureChunk(level.getSeed(),(310+i%50)*placement.spacing(),
                    (-300+i/50)*placement.spacing());
            if (!EndPalace.royal(2,EndPalace.layoutSeed(level.getSeed(),p)) || (p.x&31)<4 || (p.x&31)>27
                    || (p.z&31)<4 || (p.z&31)>27 || !Files.notExists(dir.resolve("r."+(p.x>>5)+"."+(p.z>>5)+".mca"))
                    || level.getChunkSource().getChunkNow(p.x,p.z)!=null
                    || !placement.isStructureChunk(level.getChunkSource().getGeneratorState(),p.x,p.z)) continue;
            var start=EndPalaceTests.generate(level,city,p);
            if (start.isValid() && start.getPieces().getLast() instanceof PalacePiece piece
                    && piece.site.kind()==PalaceSite.PALACE) return piece.site;
        }
        throw new AssertionError("no unvisited outer city with unobstructed shaft");
    }

    @GameTest(template="empty",batch="palace_generation",timeoutTicks=1200)
    public static void realOuterCityBeforeDragon(GameTestHelper t) {
        if (!(t.getLevel().getServer() instanceof GameTestServer server))
            throw new AssertionError("only for the disposable GameTest server");
        var level=server.getLevel(Level.END);
        var city=level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .get(ResourceLocation.withDefaultNamespace("end_city"));
        try (var pressure=new DelveBattlePressure(level); var enabled=new StructureWindow(server,level)) {
            for (int i=0;i<4;i++) WorldPressure.record(level,"boss","city_test_"+i,3);
            var predicted=fresh(level,city);
            var center=predicted.center();
            var pos=new ChunkPos(center);
            var chunk=level.getChunk(pos.x,pos.z);
            var start=chunk.getStartForStructure(city);
            t.assertTrue(start!=null && start.isValid() && start.getPieces().size()>1,"vanilla start lost "+pos);
            var stored=PalaceSite.read(chunk.getExistingDataOrNull(EndPalace.SITE.get()));
            t.assertTrue(predicted.equals(stored) && level.getBlockState(center.below()).is(Blocks.END_STONE_BRICKS)
                    && level.getBlockState(center).isAir() && level.getBlockState(center.above(10)).isAir(),
                    "throne did not generate "+center);
            var grid=new EndPalaceTests.Grid();
            new PalacePlan(predicted).draw(predicted.bounds(),grid);
            for (var at:grid.stores.keySet()) {
                t.assertTrue(predicted.equals(PalaceSite.read(level.getChunkAt(at).getExistingDataOrNull(EndPalace.SITE.get()))),
                        "different tower slice "+at);
                t.assertTrue(level.getBlockEntity(at) instanceof BarrelBlockEntity box && box.getLootTable()==null
                        && !box.isEmpty(),"missing tower store "+at);
            }
            for (int y=predicted.base()+1;y<=center.getY();y++) {
                var p=PalacePlan.step(predicted,y);
                t.assertTrue(level.getBlockState(p).is(Blocks.PURPUR_BLOCK) && level.getBlockState(p.above()).isAir()
                        && level.getBlockState(p.above(2)).isAir(),"broken ascent "+p);
            }
        }
        t.succeed();
    }
}
