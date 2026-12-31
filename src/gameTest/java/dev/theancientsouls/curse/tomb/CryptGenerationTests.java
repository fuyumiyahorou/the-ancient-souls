package dev.theancientsouls.curse.tomb;

import dev.theancientsouls.expedition.TribalGenerationTests.StructureWindow;
import java.nio.file.Files;
import net.minecraft.core.BlockPos;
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
public final class CryptGenerationTests {
    private static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath(MOD_ID,"royal_crypt");

    private static BlockPos fresh(ServerLevel level) {
        var placement=(RandomSpreadStructurePlacement)level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ID).placement();
        var region=level.getServer().getWorldPath(LevelResource.ROOT).resolve("DIM-1/region");
        for (int i=0;i<1024;i++) {
            var pos=placement.getPotentialStructureChunk(level.getSeed(),(-251-i%32)*placement.spacing(),
                    (188+i/32)*placement.spacing());
            if ((pos.x&31)<4 || (pos.z&31)<4 || (pos.x&31)>27 || (pos.z&31)>27
                    || !Files.notExists(region.resolve("r."+(pos.x>>5)+"."+(pos.z>>5)+".mca"))
                    || level.getChunkSource().getChunkNow(pos.x,pos.z)!=null) continue;
            var target=CursedTombs.royalCandidate(level,pos);
            if (target!=null) return target;
        }
        throw new AssertionError("no fresh crypt region");
    }

    @GameTest(template="empty",batch="crypt_generation",timeoutTicks=1200)
    public static void freshRoyalCryptMatchesCompass(GameTestHelper t) {
        if (!(t.getLevel().getServer() instanceof GameTestServer server))
            throw new AssertionError("disposable GameTest server only");
        var level=server.getLevel(Level.NETHER);
        var center=fresh(level);
        var pos=new ChunkPos(center);
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
        try (var window=new StructureWindow(server,level)) {
            var chunk=level.getChunk(pos.x,pos.z);
            var start=chunk.getStartForStructure(structure);
            t.assertTrue(start!=null && start.isValid(),"no natural royal crypt "+pos);
            var site=((CryptPiece)start.getPieces().getFirst()).site;
            t.assertTrue(center.equals(site.center()) && center.equals(CursedTombs.royalCandidate(level,pos))
                    && !CursedTombs.cleared(level,pos.getMiddleBlockPosition(0)),"compass missing after decoration "+pos);
            t.assertTrue(level.getBlockState(center.below()).is(Blocks.POLISHED_BLACKSTONE_BRICKS)
                    && level.getBlockState(center).isAir() && level.getBlockState(center.above(10)).isAir(),
                    "blocked throne "+center);
            for (int i=0;i<=39;i++) {
                var feet=center.offset(0,Math.clamp(i-site.room()-2,0,site.rise()),i);
                t.assertTrue(level.getBlockState(feet.below()).isSolid() && level.getBlockState(feet).isAir()
                        && level.getBlockState(feet.above()).isAir(),"broken crypt stair "+feet);
            }
            var left=level.getBlockEntity(center.offset(4,0,-30));
            var right=level.getBlockEntity(center.offset(-4,0,-30));
            var box=left instanceof BarrelBlockEntity?left:right;
            t.assertTrue(box instanceof BarrelBlockEntity barrel && barrel.getLootTable()==null && !barrel.isEmpty(),
                    "missing fixed vault loot "+center);
        }
        t.succeed();
    }
}
