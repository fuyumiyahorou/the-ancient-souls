package dev.theancientsouls.illager.city;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import dev.theancientsouls.illager.king.WarKing;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class IllagerCityTests {
    private static final String BATCH="illager_city";

    @GameTest(template="empty",batch=BATCH)
    public static void royalSitesAndOldChunks(GameTestHelper t) {
        var level=t.getLevel();
        var registry=level.registryAccess();
        var context=StructurePieceSerializationContext.fromLevel(level);
        int kind=0;
        for (var id:new String[]{"illager_post","illager_camp","illager_city"}) {
            var key=ResourceLocation.fromNamespaceAndPath(MOD_ID,id);
            var structure=(IllagerCity)registry.registryOrThrow(Registries.STRUCTURE).get(key);
            var set=registry.registryOrThrow(Registries.STRUCTURE_SET).get(key);
            t.assertTrue(structure!=null && set!=null && set.placement() instanceof RandomSpreadStructurePlacement
                    && set.structures().getFirst().structure().value()==structure,"missing registration "+id);
            for (int i=0;i<=5;i++)
                t.assertTrue(structure.unlocked(level,i)==(i>=kind)
                        && !structure.unlocked(level.getServer().getLevel(Level.NETHER),i),"gate "+id+" "+i);
            var site=new CitySite(new BlockPos(-88,77,136),kind,kind,300+kind,0xff02fd04);
            var piece=new CityPiece(site);
            var restored=new CityPiece(context,piece.createTag(context));
            t.assertTrue(site.equals(restored.site) && site.bounds().equals(restored.getBoundingBox()),"changed start "+id);
            kind++;
        }
        t.assertTrue(!IllagerCity.fresh(ChunkStatus.FULL,false) && !IllagerCity.fresh(ChunkStatus.EMPTY,true)
                && IllagerCity.fresh(ChunkStatus.EMPTY,false),"retrofitted old terrain");
        t.succeed();
    }

    private static final class Grid implements CityPlan.Sink {
        private static final int AREA=101*101;
        final BlockState[] blocks=new BlockState[AREA*32];
        final Map<BlockPos,Unit> guards=new HashMap<>();
        final Map<BlockPos,Integer> loot=new HashMap<>();

        BlockState at(int x,int y,int z) { return blocks[(y+12)*AREA+(z+50)*101+x+50]; }

        @Override public void put(BlockPos pos,BlockState state) {
            blocks[(pos.getY()+12)*AREA+(pos.getZ()+50)*101+pos.getX()+50]=state;
        }

        @Override public void stock(BlockPos pos,int role) {
            if (loot.put(pos,role)!=null) throw new AssertionError("duplicate store");
            put(pos,Blocks.BARREL.defaultBlockState());
        }

        @Override public void guard(BlockPos pos,Unit unit) {
            if (guards.put(pos,unit)!=null) throw new AssertionError("duplicate soldier");
        }

        boolean pass(int x,int y,int z) {
            return at(x,y-1,z).isSolid() && at(x,y,z).isAir() && at(x,y+1,z).isAir();
        }
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=200)
    public static void royalDistrictsAndRoads(GameTestHelper t) {
        for (int kind=0;kind<=2;kind++) {
            var hashes=new HashSet<Integer>();
            for (int variant=0;variant<3;variant++) {
                var site=new CitySite(BlockPos.ZERO,kind,5,variant,0x05fb02ff);
                var piece=new CityPiece(site);
                var full=new Grid();
                new CityPlan(site).draw(site.bounds(),full);
                int wall=site.radius()-6;
                t.assertTrue(full.at(wall+1,0,wall).is(Blocks.LADDER)
                        && full.pass(wall-2,0,wall),"inaccessible lookout "+kind);
                var sliced=new Grid();
                for (int x=3;x>=-4;x--) for (int z=3;z>=-4;z--) {
                    var clip=piece.slice(site.bounds(),new ChunkPos(x,z));
                    if (clip!=null) new CityPlan(site).draw(clip,sliced);
                }
                t.assertTrue(Arrays.equals(full.blocks,sliced.blocks) && full.loot.equals(sliced.loot)
                        && full.guards.equals(sliced.guards),"slice order "+kind);
                hashes.add(Arrays.hashCode(full.blocks));
                int districts=kind==0?1:kind==1?4:8;
                t.assertTrue(full.loot.size()==districts && full.guards.size()==districts*(kind==0?2:3)
                        && full.guards.values().stream().filter(Unit::officer).count()==districts,"districts "+kind);
                for (var pos:full.guards.keySet()) t.assertTrue(full.pass(pos.getX(),0,pos.getZ()),"obstructed guard "+pos);
                for (var pos:full.loot.keySet())
                    t.assertTrue(full.pass(pos.getX(),0,pos.getZ()-1),"inaccessible chest "+pos);
                for (var d:Direction.Plane.HORIZONTAL) {
                    int grade=site.grade(d);
                    for (int i=0;i<=site.radius();i++) {
                        int y=Integer.signum(grade)*Math.min(Math.abs(grade),Math.max(0,i-site.radius()+5));
                        t.assertTrue(full.pass(d.getStepX()*i,y,d.getStepZ()*i),"blocked gate "+d+" "+i);
                    }
                }
                if (kind==CitySite.CITY) {
                    t.assertTrue(full.at(1,-1,-1).is(Blocks.RED_GLAZED_TERRACOTTA),"missing rematch altar");
                    t.assertTrue(full.guards.containsValue(Unit.CAPTAIN) && full.guards.containsValue(Unit.GENERAL),
                            "former captains lost their garrison");
                    for (int x=-15;x<=15;x++) for (int z=-15;z<=15;z++) {
                        t.assertTrue(full.at(x,-1,z).isSolid(),"missing royal floor");
                        for (int y=0;y<11;y++) if (!full.at(x,y,z).isAir()) t.fail("palace obstruction");
                    }
                }
            }
            t.assertTrue(hashes.size()>1,"frozen layout repeated "+kind);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void districtAfterReloadRefusesForeignTargets(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(1,1,1));
        var unit=IllagerArmy.create(level,pos,Unit.BOWMAN);
        CityGarrison.assign(unit,pos);
        var reloaded=EntityType.PILLAGER.create(level);
        reloaded.load(unit.saveWithoutId(new CompoundTag()));
        var foe=EntityType.IRON_GOLEM.create(level);
        t.assertTrue(level.addFreshEntity(reloaded),"guard join");
        try {
            foe.moveTo(pos.getX()+3,pos.getY(),pos.getZ(),0,0);
            reloaded.setTarget(foe);
            t.assertTrue(reloaded.getTarget()==foe,"guard failed to defend its own post");
            reloaded.setTarget(null);
            foe.moveTo(pos.getX()+20,pos.getY(),pos.getZ(),0,0);
            reloaded.setTarget(foe);
            t.assertTrue(reloaded.getTarget()==null,"neighbour call crossed districts");
        } finally {
            reloaded.discard();
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void twoCitiesOneKingEachAndStaticCargo(GameTestHelper t) {
        var level=t.getLevel();
        var a=t.absolutePos(new BlockPos(1,1,1));
        var b=a.east(900);
        var king=WarKing.create(level);
        var second=WarKing.create(level);
        WarKing.bind(king,a);
        WarKing.bind(second,b);
        var claims=new KingClaims();
        t.assertTrue(claims.reserve(a,king.getUUID()) && !claims.reserve(a,second.getUUID())
                && claims.reserve(b,second.getUUID()),"duplicate or global throne");
        var saved=claims.save(new CompoundTag(),level.registryAccess());
        claims=KingClaims.load(saved,level.registryAccess());
        t.assertTrue(!claims.available(a) && !claims.finish(a,second.getUUID(),true)
                && claims.finish(a,king.getUUID(),true) && !claims.finish(a,king.getUUID(),false),"replay/foreign kill");
        claims=KingClaims.load(claims.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        t.assertTrue(!claims.reserve(a,king.getUUID()) && claims.finish(b,second.getUUID(),true),"death lost on reload");
        new CityPiece.Writer(level,new CitySite(a,2,2,42,0)).stock(a,CityPlan.FORGE);
        var barrel=(BarrelBlockEntity)level.getBlockEntity(a);
        t.assertTrue(barrel!=null && barrel.getLootTable()==null && Equipment.isGuard(barrel.getItem(0)),"no forged part");
        barrel.clearContent();
        new CityPiece.Writer(level,new CitySite(a,2,5,42,0)).stock(a,CityPlan.FORGE);
        t.assertTrue(barrel==level.getBlockEntity(a) && barrel.isEmpty(),"city restocked on level-up");
        t.succeed();
    }
}
