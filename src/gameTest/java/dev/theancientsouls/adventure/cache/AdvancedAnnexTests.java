package dev.theancientsouls.adventure.cache;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static net.minecraft.world.level.block.Blocks.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AdvancedAnnexTests {
    private static StructureStart generate(ServerLevel level,Structure structure,ChunkPos pos) {
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        return structure.generate(level.registryAccess(),generator,generator.getBiomeSource(),source.randomState(),
                level.getStructureManager(),level.getSeed(),pos,1,level,biome->true);
    }

    @GameTest(template="empty",batch="annex")
    public static void vanillaWhitelistAndSavedVariant(GameTestHelper t) {
        var level=t.getLevel();
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var excluded=Set.of("stronghold","ancient_city","end_city","fortress");
        int count=0;
        for (var id:registry.keySet()) {
            boolean wanted=id.getNamespace().equals("minecraft") && !excluded.contains(id.getPath());
            t.assertTrue((AdvancedAnnex.kind(id)!=null)==wanted,"unexpected coverage "+id);
            if (wanted) count++;
        }
        t.assertTrue(count==30,"vanilla structure IDs "+count);
        var context=StructurePieceSerializationContext.fromLevel(level);
        var id=ResourceLocation.withDefaultNamespace("buried_treasure");
        var structure=registry.get(id);
        try (var isolated=new DelveBattlePressure(level)) {
            WorldPressure.record(level,"boss","annex_one",5);
            t.assertTrue(WorldPressure.stage(level)==1,"stage II");
            boolean ordinary=false, advanced=false;
            for (int i=0;i<32 && !(ordinary && advanced);i++) {
                var pos=new ChunkPos(340+i,823);
                var start=generate(level,structure,pos);
                t.assertTrue(start.isValid() && start.getReferences()==1,"lost primary");
                boolean chosen=Math.floorMod(AdvancedAnnex.roll(level.getSeed(),pos,id),3)==0;
                if (!chosen) {
                    t.assertTrue(start.getPieces().size()==1,"ordinary changed");
                    ordinary=true;
                    continue;
                }
                t.assertTrue(start.getPieces().size()==2,"missing coastal yard");
                var annex=(AnnexPiece)start.getPieces().getLast();
                t.assertTrue(annex.kind==AnnexKind.QUAY && !annex.getBoundingBox().intersects(
                        start.getPieces().getFirst().getBoundingBox()),"overlapped treasure");
                var saved=start.createTag(context,pos);
                WorldPressure.record(level,"boss","annex_two",5);
                WorldPressure.record(level,"boss","annex_three",5);
                var restored=StructureStart.loadStaticStart(context,saved,level.getSeed());
                var replay=(AnnexPiece)restored.getPieces().getLast();
                t.assertTrue(WorldPressure.stage(level)>1 && replay.stage==1 && replay.seed==annex.seed
                        && replay.at.equals(annex.at),"upgraded saved side wing");
                advanced=true;
            }
            t.assertTrue(ordinary && advanced,"variant distribution");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="annex")
    public static void monumentRetainsOnlyItsSavedWing(GameTestHelper t) {
        var level=t.getLevel();
        var context=StructurePieceSerializationContext.fromLevel(level);
        var building=new OceanMonumentPieces.MonumentBuilding(RandomSource.create(123),0,0,Direction.NORTH);
        var wing=new AnnexPiece(new BlockPos(88,40,8),AnnexKind.TIDE,181,3,true);
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .get(ResourceLocation.withDefaultNamespace("monument"));
        var pos=new ChunkPos(2,2);
        for (int n=1;n<=2;n++) {
            var parts=n==1 ? new PiecesContainer(List.of(building)) : new PiecesContainer(List.of(building,wing));
            var start=new StructureStart(structure,pos,0,parts);
            for (int i=0;i<2;i++) {
                start=StructureStart.loadStaticStart(context,start.createTag(context,pos),level.getSeed());
                t.assertTrue(start.getPieces().size()==n
                        && start.getPieces().getFirst() instanceof OceanMonumentPieces.MonumentBuilding
                        && (n==1 || ((AnnexPiece)start.getPieces().getLast()).seed==181),
                        "lost/added a wing on monument reconstruction");
            }
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="annex",timeoutTicks=300)
    public static void distinctTradesWalkableAndSingleUse(GameTestHelper t) {
        var level=t.getLevel();
        var point=t.absolutePos(new BlockPos(16,9,16));
        var at=point.offset(8-(point.getX()&15),0,8-(point.getZ()&15));
        var box=new AABB(at).inflate(6);
        for (var kind:AnnexKind.values()) {
            var site=new AnnexPiece(at,kind,0,3,kind.wet());
            for (var pos:BlockPos.betweenClosed(at.offset(-6,-4,-6),at.offset(6,5,6)))
                level.setBlock(pos,(pos.getY()<at.getY() ? STONE : kind.wet() ? WATER : AIR).defaultBlockState(),2);
            level.setBlock(at.offset(6,0,6),CHEST.defaultBlockState(),2);
            t.assertTrue(!site.place(level) && level.getBlockState(at.offset(6,0,6)).is(CHEST),"overwrote chest "+kind);
            level.setBlock(at.offset(6,0,6),(kind.wet() ? WATER : AIR).defaultBlockState(),2);
            t.assertTrue(site.place(level),"placement "+kind);
            int y=kind.dig() ? -1 : 0;
            var a=(BarrelBlockEntity)level.getBlockEntity(at.offset(-3,y,-2));
            var b=(BarrelBlockEntity)level.getBlockEntity(at.offset(3,y,2));
            t.assertTrue(a.getItem(0).is(kind.prize) && !b.getItem(2).isEmpty(),"cargo "+kind);
            for (int z=-6;z<=6;z++) {
                int floor=kind.dig() ? Math.max(-3,Math.min(-1,Math.abs(z)-5)) : -1;
                var here=at.offset(0,floor,z);
                t.assertTrue(!level.getBlockState(here).getCollisionShape(level,here).isEmpty()
                        && level.getBlockState(here.above()).getCollisionShape(level,here.above()).isEmpty()
                        && level.getBlockState(here.above(2)).getCollisionShape(level,here.above(2)).isEmpty(),"blocked aisle "+kind);
            }
            var residents=level.getEntitiesOfClass(Mob.class,box);
            t.assertTrue(!residents.isEmpty() && residents.stream().allMatch(Mob::isPersistenceRequired),"guards "+kind);
            residents.forEach(Mob::discard);
            a.clearContent();
            t.assertTrue(!site.place(level) && a.isEmpty() && !b.isEmpty()
                    && level.getEntitiesOfClass(Mob.class,box).isEmpty(),"replayed cargo or guards "+kind);
            b.clearContent();
        }
        t.succeed();
    }
}
