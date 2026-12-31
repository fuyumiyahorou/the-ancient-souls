package dev.theancientsouls.curse.tomb;

import dev.theancientsouls.curse.host.CursedHost;
import dev.theancientsouls.curse.king.UndeadKing;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CursedTombsTests {
    private static final String BATCH="cursed_tombs";

    @GameTest(template="empty",batch=BATCH,timeoutTicks=400)
    public static void separatedCryptsAndRealRoyalStart(GameTestHelper t) {
        var home=t.getLevel();
        var nether=home.getServer().getLevel(Level.NETHER);
        var sets=home.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        for (var name:new String[]{"cursed_crypts","royal_crypt"}) {
            boolean royal=name.equals("royal_crypt");
            var set=sets.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,name));
            var spread=(RandomSpreadStructurePlacement)set.placement();
            t.assertTrue(set.structures().size()==(royal?1:3),"missing crypts");
            var footprints=new HashSet<net.minecraft.world.level.levelgen.structure.BoundingBox>();
            for (int i=-4;i<4;i++) for (int j=-4;j<4;j++) {
                var at=spread.getPotentialStructureChunk(home.getSeed(),i*spread.spacing(),j*spread.spacing());
                var site=new CryptSite(at.getMiddleBlockPosition(70),royal?3:Math.floorMod(i+j,3),0,i+j);
                var box=site.bounds();
                for (var other:footprints)
                    t.assertTrue(!other.intersects(box.minX()-160,box.minZ()-160,box.maxX()+160,box.maxZ()+160),
                            "crypt boundaries too close");
                footprints.add(box);
            }
            if (!royal) continue;
            var structure=set.structures().getFirst().structure().value();
            var source=nether.getChunkSource();
            var gen=source.getGenerator();
            for (int i=0;i<512;i++) {
                var pos=spread.getPotentialStructureChunk(nether.getSeed(),(i%32+200)*spread.spacing(),(i/32-132)*spread.spacing());
                var predicted=CursedTombs.royalCandidate(nether,pos);
                if (predicted==null) continue;
                t.assertTrue(CursedTombs.royalCandidate(home,pos)==null,"overworld royal crypt");
                var start=structure.generate(nether.registryAccess(),gen,gen.getBiomeSource(),source.randomState(),
                        nether.getStructureManager(),nether.getSeed(),pos,0,nether,structure.biomes()::contains);
                t.assertTrue(start.isValid(),"compass target failed generation");
                var context=StructurePieceSerializationContext.fromLevel(nether);
                var saved=StructureStart.loadStaticStart(context,start.createTag(context,pos),nether.getSeed());
                var site=((CryptPiece)saved.getPieces().getFirst()).site;
                t.assertTrue(site.royal() && predicted.equals(site.center())
                        && CryptSite.read(site.write(new CompoundTag())).equals(site),"wrong saved throne");
                t.succeed();
                return;
            }
        }
        t.fail("no valid royal crypt in 512 random-spread cells");
    }

    private static final class Grid implements CryptPlan.Sink {
        private static final int AREA=69*74;
        final BlockState[] blocks=new BlockState[AREA*29];
        final Map<BlockPos,Boolean> guards=new HashMap<>();
        final Map<BlockPos,Integer> stock=new HashMap<>();

        private int index(int x,int y,int z) { return (y+3)*AREA+(z+34)*69+x+34; }
        BlockState at(int x,int y,int z) { return blocks[index(x,y,z)]; }

        @Override public void put(BlockPos pos,BlockState state) {
            if (blocks[index(pos.getX(),pos.getY(),pos.getZ())]!=null && state.isAir())
                throw new AssertionError("overlapping slices");
            blocks[index(pos.getX(),pos.getY(),pos.getZ())]=state;
        }
        @Override public void stock(BlockPos pos,int role) {
            if (stock.put(pos,role)!=null) throw new AssertionError("repeated chest");
            put(pos,Blocks.BARREL.defaultBlockState());
        }
        @Override public void guard(BlockPos pos,boolean archer) {
            if (guards.put(pos,archer)!=null) throw new AssertionError("repeated squad");
        }
        boolean pass(int x,int y,int z) {
            return at(x,y-1,z).isSolid() && at(x,y,z).isAir() && at(x,y+1,z).isAir();
        }
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=200)
    public static void stairsGuardsAndVaultsInReverseChunks(GameTestHelper t) {
        var context=StructurePieceSerializationContext.fromLevel(t.getLevel());
        for (int kind=0;kind<=3;kind++) {
            var variants=new HashSet<Map<BlockPos,Integer>>();
            for (int seed=0;seed<4;seed++) {
                var site=new CryptSite(BlockPos.ZERO,kind,seed,seed);
                var full=new Grid();
                new CryptPlan(site).draw(site.bounds(),full);
                var piece=new CryptPiece(context,new CryptPiece(site).createTag(context));
                var actual=new Grid();
                for (int x=2;x>=-3;x--) for (int z=2;z>=-3;z--) {
                    var clip=piece.slice(site.bounds(),new ChunkPos(x,z));
                    if (clip!=null) new CryptPlan(piece.site).draw(clip,actual);
                }
                t.assertTrue(Arrays.equals(full.blocks,actual.blocks) && full.guards.equals(actual.guards)
                        && full.stock.equals(actual.stock) && full.stock.size()==3 && full.guards.size()==6,"slices "+kind);
                variants.add(full.stock);
                for (int z=0;z<=39;z++) {
                    int y=Math.clamp(z-site.room()-2,0,site.rise());
                    t.assertTrue(full.pass(0,y,z),"blocked stair "+kind+" "+z);
                }
                for (int i=0;i<=29;i++) t.assertTrue(full.pass(0,0,-i) && full.pass(i,0,0) && full.pass(-i,0,0),"vault cut");
                for (var guard:full.guards.keySet()) t.assertTrue(full.pass(guard.getX(),0,guard.getZ()),"guard embedded");
                int r=site.room();
                t.assertTrue(full.at(0,site.rise()+8,39).isSolid()
                        && full.at(6,site.rise()+7,39).is(Blocks.SOUL_LANTERN)
                        && full.at(6,site.rise()+7,38)==null
                        && full.at(1,-1,1).is(kind==CryptSite.MOON?Blocks.SEA_LANTERN:Blocks.SHROOMLIGHT)
                        && full.at(0,site.royal()?11:8,0).is(kind==CryptSite.MOON?Blocks.SEA_LANTERN:Blocks.SHROOMLIGHT),
                        "missing entrance buttress, altar or vault rose");
                for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++)
                    for (int y=0;y<(site.royal()?11:8);y++) if (!full.at(x,y,z).isAir()) t.fail("lord clearance");
            }
            t.assertTrue(variants.size()>1,"no layout variation");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void ordinaryMapsExcludeRoyalAndKeepNegativeSeams(GameTestHelper t) {
        var level=t.getLevel();
        var at=new BlockPos(-504,60,-264);
        var atlas=new CryptAtlas();
        var royal=new CryptSite(at,3,0,9);
        atlas.add(royal);
        t.assertTrue(atlas.find(level,at,0)==null && CryptMaps.draw(level,royal).isEmpty(),"royal map leak");
        for (int i=0;i<3;i++) {
            var entry=new CryptSite(at.east(i*512),i,0,i);
            atlas.add(entry);
            atlas=CryptAtlas.load(atlas.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            var found=atlas.find(level,at,i);
            t.assertTrue(entry.equals(found),"wrong faction");
            var stack=CryptMaps.draw(level,found);
            var marker=stack.get(DataComponents.MAP_DECORATIONS).decorations().get(CryptMaps.TARGET);
            var data=MapItem.getSavedData(stack,level);
            t.assertTrue(marker.type().equals(MapDecorationTypes.RED_X) && marker.x()==entry.entrance().getX()
                    && marker.z()==entry.entrance().getZ() && Math.abs(marker.x()-data.centerX)<=128
                    && Math.abs(marker.z()-data.centerZ)<=128,"missing entrance or edge marker");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void lordsAndPermanentIndependentClaims(GameTestHelper t) {
        var level=t.getLevel();
        var here=t.absolutePos(new BlockPos(1,1,1));
        for (int i=0;i<3;i++) {
            var site=new CryptSite(here,i,0,i);
            var boss=CursedHost.create(level,here,site.lord());
            var guard=CursedHost.create(level,here,site.guard());
            t.assertTrue(boss.kind.boss && !guard.kind.boss && boss.kind.faction==i && guard.kind.faction==i,"wrong garrison");
        }
        var first=UndeadKing.create(level.getServer().getLevel(Level.NETHER));
        var owner=first.getUUID();
        var other=UUID.randomUUID();
        var a=CursedTombs.key(here);
        var b=CursedTombs.key(here.east(600));
        var claims=new CryptClaims();
        t.assertTrue(a.equals(CursedTombs.key(here.above(45))) && claims.reserve(a,owner) && claims.reserve(b,other)
                && !claims.reserve(a,other),"duplicate or cross-site owner");
        claims=CryptClaims.load(claims.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(!claims.cleared(a) && !claims.available(a) && !claims.finish(a,other,true)
                && claims.finish(a,owner,true) && !claims.finish(a,owner,false),"withdrawal, foreign or replay clear");
        claims=CryptClaims.load(claims.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(claims.cleared(a) && !claims.cleared(b) && claims.finish(b,other,false) && claims.available(b),"shared death");
        new CryptPiece.Writer(level,new CryptSite(here,0,0,1)).stock(here,0);
        var barrel=(BarrelBlockEntity)level.getBlockEntity(here);
        t.assertTrue(!barrel.isEmpty() && barrel.getLootTable()==null,"unrolled cache");
        barrel.clearContent();
        new CryptPiece.Writer(level,new CryptSite(here,0,5,1)).stock(here,0);
        t.assertTrue(barrel.isEmpty(),"cache rerolled");
        t.succeed();
    }
}
