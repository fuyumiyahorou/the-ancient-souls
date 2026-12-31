package dev.theancientsouls.end.city;

import dev.theancientsouls.end.army.EndLegion;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EndPalaceTests {
    private static final String BATCH="end_palace";

    static StructureStart generate(ServerLevel level,Structure structure,ChunkPos pos) {
        var source=level.getChunkSource();
        var gen=source.getGenerator();
        return structure.generate(level.registryAccess(),gen,gen.getBiomeSource(),source.randomState(),
                level.getStructureManager(),level.getSeed(),pos,0,level,structure.biomes()::contains);
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=600)
    public static void royalExtensionNeverRewritesShips(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.END);
        var id=ResourceLocation.withDefaultNamespace("end_city");
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(id);
        var sets=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        var placement=(RandomSpreadStructurePlacement)sets.get(ResourceLocation.withDefaultNamespace("end_cities")).placement();
        var context=StructurePieceSerializationContext.fromLevel(level);
        t.assertTrue(!EndPalace.outer(BlockPos.ZERO,42) && !EndPalace.outer(new BlockPos(1081,70,0),42)
                && EndPalace.outer(new BlockPos(1082,70,0),42),"main island exclusion");
        t.assertTrue(!EndPalace.fresh(ChunkStatus.FULL,false) && !EndPalace.fresh(ChunkStatus.EMPTY,true),"retrofit");
        boolean ordinary=false,royal=false,ship=false;
        try (var fixture=new DelveBattlePressure(level)) {
            for (int i=0;i<4;i++) WorldPressure.record(level,"boss","outer_test_"+i,3);
            t.assertTrue(WorldPressure.generationStage(level)>=2,"stage fixture");
            for (int i=0;i<900 && !(ordinary && royal && ship);i++) {
                var pos=placement.getPotentialStructureChunk(level.getSeed(),(i%30+11)*placement.spacing(),
                        (i/30-70)*placement.spacing());
                var start=generate(level,structure,pos);
                if (!start.isValid()) continue;
                var parts=start.getPieces();
                t.assertTrue(parts.getLast() instanceof PalacePiece,"no End city extension");
                var district=((PalacePiece)parts.getLast()).site;
                var originals=parts.subList(0,parts.size()-1);
                t.assertTrue(!originals.isEmpty(),"vanilla city lost");
                var grid=new Grid();
                new PalacePlan(district).draw(district.bounds(),grid);
                var templates=new ArrayList<CompoundTag>();
                for (var original:originals) {
                    var tag=original.createTag(context);
                    templates.add(tag);
                    if (tag.getString("Template").endsWith("ship")) ship=true;
                    var box=original.getBoundingBox();
                    for (var placed:grid.blocks.keySet()) if (box.isInside(placed)) t.fail("overwrote "+tag.getString("Template"));
                }
                if (district.kind()==PalaceSite.CITY) {
                    ordinary=true;
                    t.assertTrue(grid.blocks.isEmpty(),"ordinary city modified");
                } else {
                    royal=true;
                    t.assertTrue(!EndPalace.royal(1,district.seed()) && EndPalace.royal(2,district.seed()),"threshold");
                }
                var before=start.createTag(context,pos);
                try (var reset=new DelveBattlePressure(level)) {
                    var restored=StructureStart.loadStaticStart(context,before,level.getSeed());
                    t.assertTrue(district.equals(((PalacePiece)restored.getPieces().getLast()).site),"stage on reload");
                    var same=generate(level,structure,pos).getPieces();
                    t.assertTrue(same.size()==templates.size()+1,"lost vanilla templates");
                    for (int j=0;j<templates.size();j++)
                        t.assertTrue(same.get(j).createTag(context).equals(templates.get(j)),"vanilla tower or ship changed");
                }
            }
        }
        t.assertTrue(ordinary && royal && ship,"missing ordinary, royal or ship "+ordinary+" "+royal+" "+ship);
        t.succeed();
    }

    static final class Grid implements PalacePlan.Sink {
        final Map<BlockPos,Block> blocks=new HashMap<>();
        final Map<BlockPos,Integer> stores=new HashMap<>();
        final Map<BlockPos,Boolean> units=new HashMap<>();

        @Override public void put(BlockPos p,Block b) { blocks.put(p,b); }
        @Override public void guard(BlockPos p,boolean construct) {
            if (units.put(p,construct)!=null) throw new AssertionError("duplicate guard");
        }
        @Override public void store(BlockPos p,int role) {
            if (stores.put(p,role)!=null) throw new AssertionError("duplicate barrel");
            put(p,Blocks.BARREL);
        }
        boolean pass(BlockPos p) {
            return blocks.getOrDefault(p.below(),Blocks.AIR).defaultBlockState().isSolid()
                    && clear(p) && clear(p.above());
        }
        boolean clear(BlockPos p) { return blocks.getOrDefault(p,Blocks.AIR)==Blocks.AIR; }
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=300)
    public static void directFlightAndEveryAscent(GameTestHelper t) {
        var c=new BlockPos(-201,151,1627);
        var layouts=new HashSet<Map<BlockPos,Integer>>();
        for (int side=0;side<4;side++) {
            var site=new PalaceSite(c,PalaceSite.PALACE,side+2,side,side,64+side);
            var full=new Grid();
            new PalacePlan(site).draw(site.bounds(),full);
            var piece=new PalacePiece(site);
            var slices=new Grid();
            var start=new ChunkPos(c);
            for (int x=4;x>=-4;x--) for (int z=4;z>=-4;z--) {
                var clip=piece.slice(site.bounds(),new ChunkPos(start.x+x,start.z+z));
                if (clip!=null) new PalacePlan(site).draw(clip,slices);
            }
            t.assertTrue(full.blocks.equals(slices.blocks) && full.stores.equals(slices.stores)
                    && full.units.equals(slices.units) && full.stores.size()==4 && full.units.size()==8,"slice mismatch");
            layouts.add(full.stores);
            t.assertTrue(full.blocks.containsValue(Blocks.MAGENTA_STAINED_GLASS)
                    && full.blocks.containsValue(Blocks.CHAIN) && full.blocks.containsValue(Blocks.BOOKSHELF)
                    && full.blocks.containsValue(Blocks.TARGET) && full.clear(c.offset(18,0,18)),
                    "missing crown, suspended lights or district furnishings");
            for (int y=site.base();y<=c.getY();y++) {
                var stone=PalacePlan.step(site,y);
                t.assertTrue(full.pass(stone.above()),"blocked spiral "+stone);
                if (y>site.base()) t.assertTrue(stone.distManhattan(PalacePlan.step(site,y-1))==2,"stair gap");
            }
            for (var d:Direction.Plane.HORIZONTAL) for (int i=0;i<=31;i++)
                t.assertTrue(full.pass(c.relative(d,i)),"bridge interrupted "+d+" "+i);
            for (int x=-15;x<=15;x++) for (int z=-15;z<=15;z++) {
                t.assertTrue(full.pass(c.offset(x,0,z)),"missing landing floor");
                for (int y=2;y<=10;y++) if (!full.clear(c.offset(x,y,z))) t.fail("throne obstructed");
            }
            for (var p:full.units.keySet()) t.assertTrue(full.pass(p),"embedded guard");
        }
        t.assertTrue(layouts.size()>1,"repeated interior");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void harborMuralAndRuinedFleet(GameTestHelper t) {
        var level=t.getLevel();
        var set=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"end_relics"));
        t.assertTrue(set.structures().size()==2,"lost ruins or harbor");
        for (int kind=2;kind<4;kind++) for (int side=0;side<4;side++) {
            var site=new PalaceSite(new BlockPos(-1777,66,251),kind,1,side,side,66);
            var grid=new Grid();
            new PalacePlan(site).draw(site.bounds(),grid);
            t.assertTrue(grid.stores.size()==1 && grid.units.size()==2,"remnant garrison");
            var c=site.center();
            var slices=new Grid();
            var piece=new PalacePiece(site);
            var start=new ChunkPos(c);
            for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++) {
                var clip=piece.slice(site.bounds(),new ChunkPos(start.x+x,start.z+z));
                if (clip!=null) new PalacePlan(site).draw(clip,slices);
            }
            t.assertTrue(grid.blocks.equals(slices.blocks) && grid.stores.equals(slices.stores)
                    && grid.units.equals(slices.units),"incomplete remnant in adjacent chunks");
            if (kind==PalaceSite.PORT) {
                t.assertTrue(grid.blocks.containsValue(Blocks.CHAIN) && grid.blocks.containsValue(Blocks.CARTOGRAPHY_TABLE)
                        && grid.blocks.containsValue(Blocks.STRIPPED_WARPED_STEM),"missing gantry or cargo");
            } else {
                t.assertTrue(grid.blocks.containsValue(Blocks.LOOM) && grid.blocks.containsValue(Blocks.BOOKSHELF)
                        && grid.blocks.containsValue(Blocks.CRAFTING_TABLE),"lost working rooms");
                for (int i=-10;i<=10;i++) t.assertTrue(grid.pass(c.relative(site.approach(),i)),"blocked avenue");
                t.assertTrue(grid.blocks.get(c.above(4))==Blocks.SEA_LANTERN,"missing street lantern");
            }
            if (kind==2) t.assertTrue(grid.blocks.containsValue(Blocks.BLACKSTONE)
                    && grid.blocks.containsValue(Blocks.SEA_LANTERN) && grid.units.containsValue(true),"lost mural or construct");
            for (var guard:grid.units.keySet()) t.assertTrue(grid.pass(guard),"blocked remnant soldier");
        }
        var pos=t.absolutePos(new BlockPos(1,1,1));
        var writer=new PalacePiece.Writer(level,new PalaceSite(pos,2,2,18,3,pos.getY()));
        writer.store(pos,4);
        var barrel=(BarrelBlockEntity)level.getBlockEntity(pos);
        var log=barrel.getItem(2).get(DataComponents.WRITTEN_BOOK_CONTENT);
        var oath=PalacePiece.chronicle(0).get(DataComponents.WRITTEN_BOOK_CONTENT);
        t.assertTrue(log.pages().size()==3 && log.pages().get(1).equals(oath.pages().get(1)),"missing shared oath");
        barrel.clearContent();
        writer.store(pos,4);
        t.assertTrue(barrel.isEmpty(),"refilled on return");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void twoMonarchsOneChallengePerCity(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.END);
        var first=new BlockPos(-1512,116,841);
        var second=first.west(850);
        var owner=UUID.randomUUID();
        var other=UUID.randomUUID();
        var ledger=new MonarchClaims();
        t.assertTrue(ledger.reserve(first,owner) && ledger.reserve(second,other) && !ledger.reserve(first,other),"duplicate");
        ledger=MonarchClaims.load(ledger.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(!ledger.cleared(first) && !ledger.available(first) && !ledger.finish(first,other,true)
                && ledger.finish(first,owner,true) && !ledger.finish(first,owner,false),"foreign credit or withdrawal");
        ledger=MonarchClaims.load(ledger.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(ledger.cleared(first) && !ledger.cleared(second) && ledger.finish(second,other,false)
                && ledger.available(second),"cross-city record");
        var home=t.getLevel();
        var pos=t.absolutePos(new BlockPos(1,1,1));
        for (var id:new String[]{"end_soldier","end_construct"}) {
            var original=EndLegion.create(home,pos,id);
            var loaded=original.getType().create(home);
            loaded.load(original.saveWithoutId(new CompoundTag()));
            t.assertTrue(loaded instanceof EndLegion guard && !EndLegion.officer(guard) && pos.equals(EndLegion.home(guard))
                    && guard.isPersistenceRequired() && guard.getTarget()==null,"not a neutral persistent guard");
        }
        t.succeed();
    }
}
