package dev.theancientsouls.golden.court;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.golden.GoldenSovereign;
import dev.theancientsouls.golden.trade.PiglinTrade;
import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class GoldenCourtTests {
    private static final String BATCH="golden_court";
    private static final BlockPos SEAT=new BlockPos(-24,36,8);

    private static NoiseColumn column(boolean lava,int height,int ceiling) {
        var blocks=new BlockState[96];
        Arrays.fill(blocks,Blocks.AIR.defaultBlockState());
        Arrays.fill(blocks,0,height,(lava ? Blocks.LAVA : Blocks.NETHERRACK).defaultBlockState());
        Arrays.fill(blocks,ceiling,96,Blocks.NETHERRACK.defaultBlockState());
        return new NoiseColumn(0,blocks);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void siteNeedsLavaHeadroomAndWalkableBank(GameTestHelper t) {
        var sea=column(true,32,80);
        var land=column(false,36,80);
        var low=column(true,32,45);
        var cliff=column(false,48,80);
        for (int rise:new int[]{-4,0,6}) {
            var bank=column(false,36+rise,80);
            var site=CourtSurvey.choose(SEAT,0,(x,z)->z>=SEAT.getZ()+74 ? bank : sea,s->true);
            t.assertTrue(site!=null && site.outward()==Direction.SOUTH && site.rise()==rise
                    && site.span()==74 && site.ramp(74)==rise && site.ramp(44)==0,"bad shore "+rise);
        }
        t.assertTrue(CourtSurvey.choose(SEAT,0,(x,z)->sea,s->true)==null
                && CourtSurvey.choose(SEAT,0,(x,z)->land,s->true)==null
                && CourtSurvey.choose(SEAT,0,(x,z)->z>=82 ? land : low,s->true)==null
                && CourtSurvey.choose(SEAT,0,(x,z)->z>=82 ? cliff : sea,s->true)==null
                && CourtSurvey.choose(SEAT,0,(x,z)->z>=82 ? land : sea,s->false)==null,
                "accepted missing land, dry floor, low ceiling, steep bank or adjacent structure");
        t.succeed();
    }

    private static final class Model implements CourtLayout.Sink {
        final Map<BlockPos,BlockState> blocks=new HashMap<>();
        final Map<BlockPos,String> barrels=new HashMap<>();
        final Map<BlockPos,Role> guards=new HashMap<>();
        BoundingBox clip;

        private void check(BlockPos p) {
            if (!clip.isInside(p)) throw new AssertionError("write outside centre chunk "+p);
        }
        @Override public void block(BlockPos pos,BlockState state) {
            check(pos);
            if (state.isAir()) blocks.remove(pos);
            else blocks.put(pos,state);
        }
        @Override public void supplies(BlockPos pos,String district,long seed) {
            block(pos,Blocks.BARREL.defaultBlockState());
            if (barrels.put(pos,district)!=null) throw new AssertionError("duplicate cache");
        }
        @Override public void station(BlockPos pos,Role role,boolean ranged,float yaw) {
            check(pos);
            if (guards.put(pos,role)!=null) throw new AssertionError("duplicate guard");
        }

        void build(CourtSite site,BoundingBox bounds) {
            if (bounds==null) return;
            clip=bounds;
            new CourtLayout(site,bounds).build(this);
        }

        boolean passable(BlockPos feet) {
            if (!blocks.containsKey(feet.below())) return false;
            var stair=blocks.get(feet);
            if (stair!=null && !(stair.getBlock() instanceof StairBlock)) return false;
            for (int dy=1;dy<=4;dy++) if (blocks.containsKey(feet.above(dy))) return false;
            return true;
        }
    }

    @GameTest(template="empty",batch=BATCH)
    public static void palaceAndCausewayRemainOpenInAllRotations(GameTestHelper t) {
        for (int i=0;i<4;i++) {
            var site=new CourtSite(SEAT,Direction.from2DDataValue(i),80,(i&1)==0 ? -4 : 6,13+i);
            var city=new Model();
            city.build(site,site.bounds());
            t.assertTrue(city.blocks.get(site.at(0,13,43)).is(Blocks.SHROOMLIGHT)
                    && city.blocks.get(site.at(4,13,43)).is(Blocks.GILDED_BLACKSTONE)
                    && city.blocks.get(site.at(4,2,50)).is(Blocks.POLISHED_BLACKSTONE_SLAB),"gate sun or causeway lights");
            for (int v=0;v<=site.span();v++) {
                int h=site.ramp(v);
                t.assertTrue(Math.abs(site.ramp(v+1)-h)<=1,"cliff on bridge");
                for (int u=-2;u<=2;u++) {
                    var p=site.at(u,h,v);
                    t.assertTrue(city.passable(p),"blocked approach "+p);
                    if (city.blocks.get(p)!=null)
                        t.assertTrue(city.blocks.get(p).getValue(StairBlock.FACING)==
                                (site.rise()>0 ? site.outward() : site.outward().getOpposite()),"reversed step");
                }
            }
            for (int u=-15;u<=15;u++) for (int v=-2;v<=2;v++)
                t.assertTrue(city.passable(site.at(u,0,v)),"closed flank at "+u);
            for (int u=-4;u<=4;u++) for (int v=-4;v<=4;v++)
                t.assertTrue(city.passable(site.at(u,0,v)),"throne obstructed");
            t.assertTrue(city.barrels.size()==13 && city.barrels.values().containsAll(
                    Set.of("embassy","treasury","mint","barracks","market"))
                    && city.barrels.values().stream().filter("embassy"::equals).count()==5
                    && city.guards.containsValue(Role.ROYAL) && city.guards.containsValue(Role.SOLDIER)
                    && city.guards.values().stream().filter(Role.COURT::equals).count()==1,
                    "missing district, gift or garrison");
            for (var p:city.guards.keySet())
                t.assertTrue(city.passable(p),"guard obstructed "+p);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void independentChunkSlicesSurviveReload(GameTestHelper t) {
        var nether=t.getLevel().getServer().getLevel(Level.NETHER);
        t.assertTrue(!GoldenCourt.unlocked(t.getLevel(),5) && !GoldenCourt.unlocked(nether,1)
                && GoldenCourt.unlocked(nether,2) && GoldenCourt.unlocked(nether,5)
                && GoldenCourt.fresh(ChunkStatus.EMPTY,false)
                && !GoldenCourt.fresh(ChunkStatus.STRUCTURE_STARTS,false)
                && !GoldenCourt.fresh(ChunkStatus.EMPTY,true),"wrong world, gate or old-region policy");
        var site=new CourtSite(SEAT,Direction.WEST,110,6,317L);
        var box=site.bounds();
        var ctx=StructurePieceSerializationContext.fromLevel(nether);
        var tag=new CourtPiece(site).createTag(ctx);
        var all=new Model();
        all.build(site,box);
        var rebuilt=new Model();
        for (int x=box.maxX()>>4;x>=box.minX()>>4;x--) for (int z=box.maxZ()>>4;z>=box.minZ()>>4;z--) {
            var piece=new CourtPiece(ctx,tag.copy());
            var restored=CourtSite.read(tag);
            t.assertTrue(site.equals(restored),"layout changed after load");
            rebuilt.build(restored,piece.slice(box,new ChunkPos(x,z)));
        }
        t.assertTrue(all.blocks.equals(rebuilt.blocks) && all.barrels.equals(rebuilt.barrels)
                && all.guards.equals(rebuilt.guards),"missing or changed seam after load");
        tag.putInt("Span",1000000);
        t.assertTrue(CourtSite.read(tag)==null,"unbounded bridge accepted");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void seasonIsPerSeatAndSurvivesReload(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        var next=SEAT.east(500);
        var incumbent=UUID.randomUUID();
        var successor=UUID.randomUUID();
        for (long death:new long[]{672000L-1,2688000L-1}) {
            var data=new Succession();
            t.assertTrue(data.take(SEAT,incumbent,death-1) && data.take(next,successor,death-1)
                    && !data.vacate(SEAT,successor,death,true) && !data.ready(SEAT,Long.MAX_VALUE),
                    "unload or a foreign death vacated the throne");
            t.assertTrue(data.vacate(SEAT,incumbent,death,true)
                    && !data.vacate(SEAT,incumbent,death+20,true),"duplicate death reset the clock");
            var reload=Succession.load(data.save(new CompoundTag(),access),access);
            t.assertTrue(!reload.ready(SEAT,death-1) && !reload.ready(SEAT,death+671999)
                    && !reload.ready(next,death+672000) && reload.ready(SEAT,death+672000),
                    "calendar season rounded, crossed seats or lost state");
            var heir=UUID.randomUUID();
            t.assertTrue(reload.take(SEAT,heir,death+672000)
                    && !reload.take(SEAT,UUID.randomUUID(),death+672000)
                    && !reload.vacate(SEAT,incumbent,death+672001,true)
                    && reload.vacate(SEAT,heir,death+672001,false) && reload.ready(SEAT,death+672001),
                    "duplicate heir or peaceful despawn consumed a season");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void remoteThroneDoesNotLoadTerrain(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.NETHER);
        var seat=new BlockPos(15720008,36,-15719992);
        var chunk=new ChunkPos(seat);
        t.assertTrue(level.getChunkSource().getChunkNow(chunk.x,chunk.z)==null
                && Succession.summon(level,seat,GoldenSovereign::create)==null
                && level.getChunkSource().getChunkNow(chunk.x,chunk.z)==null,"summon loaded remote terrain");
        t.succeed();
    }

    private static void kit(GameTestHelper t,Mob mob,EquipmentTemplate template) {
        for (var slot:EquipmentSlot.values())
            t.assertTrue(!GearPolicy.disabled(mob.getItemBySlot(slot)),"disabled gear in "+slot);
        t.assertTrue(mob.isPersistenceRequired() && !mob.canPickUpLoot()
                && Equipment.isEquipment(mob.getItemBySlot(EquipmentSlot.HEAD))
                && (template==null ? mob.getMainHandItem().is(Items.GOLD_INGOT)
                    : EquipmentTemplate.forParts(Equipment.parts(mob.getMainHandItem()))==template),
                "bad kit "+template+" "+mob.getMainHandItem());
    }

    @GameTest(template="site",batch=BATCH)
    public static void garrisonAndSuppliesAreRealAndPersistent(GameTestHelper t) {
        var world=t.getLevel();
        var at=t.absolutePos(new BlockPos(2,2,2));
        var writer=new CourtWorld(world);
        var area=new AABB(at).inflate(5);
        try {
            writer.station(at,Role.ROYAL,false,0);
            writer.station(at.east(2),Role.SOLDIER,true,0);
            writer.station(at.east(3),Role.SOLDIER,false,0);
            writer.station(at.north(),Role.COURT,false,0);
            var brutes=world.getEntities(EntityType.PIGLIN_BRUTE,area,e->true);
            var watchers=world.getEntities(EntityType.PIGLIN,area,e->true);
            t.assertTrue(brutes.size()==1 && watchers.size()==3,"bad bridge or palace guard");
            kit(t,brutes.getFirst(),EquipmentTemplate.AXE);
            for (var pig:watchers) {
                var restored=EntityType.PIGLIN.create(world);
                restored.load(pig.saveWithoutId(new CompoundTag()));
                boolean merchant=pig.blockPosition().equals(at.north());
                var role=merchant ? Role.COURT : Role.SOLDIER;
                for (Piglin resident:java.util.List.of(pig,restored)) {
                    t.assertTrue(!resident.isBaby() && PiglinTrade.role(resident)==role && PiglinTrade.tribe(resident)==0
                            && PiglinTrade.combatant(resident)!=merchant,"merchant joined a skirmish or soldier traded");
                    kit(t,resident,merchant ? null : pig.blockPosition().equals(at.east(2))
                            ? EquipmentTemplate.CROSSBOW : EquipmentTemplate.SWORD);
                }
            }
            for (String district:Set.of("mint","embassy","barracks","market","treasury")) {
                var p=at.south(2);
                writer.supplies(p,district,123);
                var barrel=(BarrelBlockEntity)world.getBlockEntity(p);
                t.assertTrue(barrel!=null && barrel.hasCustomName() && barrel.getLootTable()!=null,
                        "barrel lost district "+district);
                barrel.unpackLootTable(null);
                t.assertTrue(!barrel.isEmpty(),"missing supplies "+district);
                barrel.clearContent();
                world.removeBlock(p,false);
            }
        } finally {
            for (var mob:world.getEntities(EntityType.PIGLIN_BRUTE,area,e->e.hasCustomName())) mob.discard();
            for (var mob:world.getEntities(EntityType.PIGLIN,area,e->e.hasCustomName())) mob.discard();
        }
        t.succeed();
    }
}
