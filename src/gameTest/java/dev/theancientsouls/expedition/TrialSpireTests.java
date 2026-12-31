package dev.theancientsouls.expedition;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.materials.Materials;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TrialSpireTests {
    private record Plot(ServerLevel level,LevelChunk chunk,BlockPos base) {
        void reload() {
            var nbt=chunk.writeAttachmentsToNBT(level.registryAccess()).copy();
            chunk.removeData(TrialSpire.SITE.get());
            chunk.readAttachmentsFromNBT(level.registryAccess(),nbt);
        }

        FakePlayer player(String name) {
            var player=new FakePlayer(level,new GameProfile(UUID.randomUUID(),name));
            player.setGameMode(GameType.SURVIVAL);
            return player;
        }

        Stray enter(ServerPlayer p,int floor) {
            p.setPos(base.offset(0,1+floor*5,3).getBottomCenter());
            SpireBattle.enter(p,chunk);
            var data=TrialSpire.record(chunk);
            String key=SpireBattle.liveKey(data,floor);
            return data.hasUUID(key) ? (Stray)level.getEntity(data.getUUID(key)) : null;
        }

        int count(net.minecraft.world.item.Item item) {
            return level.getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(7,43,7)).stream()
                    .map(ItemEntity::getItem).filter(s->s.is(item)).mapToInt(s->s.getCount()).sum();
        }
    }

    private static Plot plot(GameTestHelper t) {
        var level=t.getLevel();
        var sample=t.absolutePos(new BlockPos(16,8,16));
        var chunk=level.getChunkAt(sample);
        var base=chunk.getPos().getBlockAt(8,sample.getY(),8);
        chunk.removeData(TrialSpire.SITE.get());
        for (var pos : BlockPos.betweenClosed(base.offset(-6,-1,-6),base.offset(6,51,6))) {
            var block=pos.getY()>base.getY() ? Blocks.AIR : Blocks.DIRT;
            if (!level.getBlockState(pos).is(block)) level.setBlock(pos,block.defaultBlockState(),2);
        }
        return new Plot(level,chunk,base);
    }

    @GameTest(template="den_site",batch="trial_spire",skyAccess=true)
    public static void rejectOldOrOccupiedSpireSite(GameTestHelper t) {
        var site=plot(t);
        var level=site.level;
        var base=site.base;
        t.assertTrue(!TrialSpire.fresh(site.chunk) && !TrialSpire.build(level,base,0)
                && !TrialSpire.build(level,base.east(),1),"old, stage zero or off-center");
        var far=base.offset(6,42,6);
        level.setBlock(far,Blocks.CHEST.defaultBlockState(),2);
        t.assertTrue(!TrialSpire.build(level,base,2) && level.getBlockState(base).is(Blocks.DIRT)
                && level.getBlockState(far).is(Blocks.CHEST),"partial write over player chest");
        level.setBlock(far,Blocks.AIR.defaultBlockState(),2);
        level.setBlock(base.south(3),Blocks.WATER.defaultBlockState(),2);
        t.assertTrue(!TrialSpire.build(level,base,1),"flooded terrain");
        level.setBlock(base.south(3),Blocks.DIRT.defaultBlockState(),2);
        t.assertTrue(!TrialSpire.build(level,base,6) && TrialSpire.build(level,base,5)
                && !TrialSpire.build(level,base,3),"duplicate tower or invalid generation stage");
        site.reload();
        t.assertTrue(TrialSpire.stage(site.chunk)==3 && TrialSpire.floors(site.chunk)==8 && base.equals(TrialSpire.center(site.chunk))
                && level.getBlockState(base.offset(-4,1,2)).is(Blocks.TUFF_BRICK_STAIRS)
                && level.getBlockState(base.offset(4,6,-2)).is(Blocks.TUFF_BRICK_STAIRS)
                && level.getBlockState(base.offset(0,35,-4)).is(Blocks.LADDER),"stage or routes lost");
        t.succeed();
    }

    @GameTest(template="den_site",batch="trial_spire",skyAccess=true)
    public static void spireGatesRetryAndRewards(GameTestHelper t) {
        var site=plot(t);
        var level=site.level;
        var base=site.base;
        t.assertTrue(TrialSpire.build(level,base,2),"generation");
        var p=site.player("climber");
        var other=site.player("ally");
        var cache=(BarrelBlockEntity)level.getBlockEntity(SpireMasonry.cache(base,1));
        t.assertTrue(cache!=null && cache.isEmpty() && cache.getLootTable()==null,"early loot");
        var lord=site.enter(other,7);
        t.assertTrue(lord!=null && TrialSpire.isLord(lord),"roof access");
        for (int gate=0;gate<7;gate++) {
            var box=level.getBlockEntity(SpireMasonry.cache(base,gate));
            t.assertTrue(box instanceof BarrelBlockEntity barrel && barrel.isEmpty() && barrel.getLootTable()==null
                    && barrel.getPersistentData().getLong(SpireMasonry.CACHE)==base.asLong(),"overwritten cache "+gate);
        }
        var retreat=site.enter(p,0);
        t.assertTrue(retreat!=null,"no gate guard");
        p.setPos(base.above(36).getCenter());
        for (int i=0;i<100;i++) SpireBattle.fight(new EntityTickEvent.Post(retreat));
        t.assertTrue(retreat.isRemoved() && !TrialSpire.cleared(site.chunk,0),"retreat advanced gate");
        var blocked=base.offset(-1,4,-6);
        level.setBlock(blocked,Blocks.GOLD_BLOCK.defaultBlockState(),2);
        t.assertTrue(site.enter(other,7)==lord,"lower retreat reset roof");
        int salvagedGold=0;
        for (int gate:new int[]{7,0,1,2,3,4,5,6}) {
            var guard=site.enter(p,gate);
            t.assertTrue(guard!=null && guard!=retreat && site.enter(other,gate)==guard
                    && !guard.getPersistentData().getBoolean(Elites.ELITE) && GearPolicy.generated(guard.getMainHandItem())
                    && TrialSpire.isLord(guard)==(gate==7),"shared defender "+gate);
            if (gate==2) level.destroyBlock(SpireMasonry.cache(base,2),true);
            if (gate==7) {
                var saved=guard.saveWithoutId(new CompoundTag());
                guard.discard();
                site.reload();
                guard=EntityType.STRAY.create(level);
                guard.load(saved);
                t.assertTrue(level.addFreshEntity(guard) && site.enter(p,7)==guard && TrialSpire.isLord(guard),
                        "boss reload identity");
            }
            var source=level.damageSources().playerAttack(other);
            guard.hurt(source,10000);
            t.assertTrue(TrialSpire.cleared(site.chunk,gate),"death did not advance gate "+gate);
            if (gate==7) {
                // The issued golden helmet can salvage one gold ingot independently of the cache.
                salvagedGold=site.count(Items.GOLD_INGOT);
                t.assertTrue(salvagedGold<=1,"extra roof gold "+salvagedGold);
                site.reload();
                var challenge=SpireBattle.local(other);
                t.assertTrue(challenge.objectives()==8 && challenge.cleared() && challenge.mask()==128
                        && site.count(Items.DIAMOND)==2 && !TrialSpire.cleared(site.chunk,0) && site.enter(other,7)==null,
                        "roof paid twice or completed lower floors");
            } else if (gate!=2) {
                var box=(BarrelBlockEntity)level.getBlockEntity(SpireMasonry.cache(base,gate));
                var spoils=SpireBattle.spoils(gate,2);
                t.assertTrue(box!=null && !box.isEmpty() && !box.getPersistentData().contains(SpireMasonry.CACHE),
                        "missing cache "+gate);
                for (int i=0;i<spoils.size();i++)
                    t.assertTrue(net.minecraft.world.item.ItemStack.matches(spoils.get(i),box.getItem(i)),"payout "+gate);
            }
            var replay=new LivingDropsEvent(guard,source,new ArrayList<>(),true);
            SpireBattle.reward(replay);
            t.assertTrue(replay.getDrops().isEmpty(),"replayed gate "+gate);
            if (gate==1) t.assertTrue(cache.getItem(0).is(Items.IRON_INGOT)
                    && level.getBlockState(blocked).is(Blocks.GOLD_BLOCK)
                    && level.getBlockState(blocked.above()).is(Blocks.LADDER),"guard cache or shortcut");
        }
        site.reload();
        t.assertTrue(site.enter(p,7)==null && TrialSpire.cleared(site.chunk,7)
                && site.count(ExpeditionItems.SPIRE_SEAL.get())==1 && site.count(Materials.FROST_FLUX.get())==2
                && site.count(Materials.FROST_IRON_INGOT.get())==0
                && site.count(Items.GOLD_INGOT)-salvagedGold==4 && site.count(Items.LEATHER)>=4
                && TrialSpire.mask(TrialSpire.record(site.chunk))==255
                && level.getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(7,43,7))
                    .stream().noneMatch(i->Equipment.isEquipment(i.getItem())),"final loot or cache fallback: "
                    +level.getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(7,43,7))
                        .stream().map(ItemEntity::getItem).toList());
        t.succeed();
    }

    @GameTest(template="den_site",batch="trial_spire",skyAccess=true)
    public static void legacyGuardianAndRoofClaim(GameTestHelper t) {
        var site=plot(t);
        var level=site.level;
        t.assertTrue(TrialSpire.build(level,site.base,1),"legacy tower");
        var data=TrialSpire.record(site.chunk);
        data.remove("Floors");
        level.setBlock(site.base.above(15),SpireMasonry.ALTAR.defaultBlockState(),2);
        data.putInt("Gates",2);
        var lower=site.player("returning");
        var upper=site.player("glider");
        var guard=site.enter(lower,2);
        t.assertTrue(guard!=null && data.hasUUID("Defender"),"old deployed defender");
        guard.getPersistentData().remove(MOD_ID+":spire_floor");
        site.reload();
        var lord=site.enter(upper,3);
        t.assertTrue(lord!=null && TrialSpire.isLord(lord) && site.enter(lower,2)==guard
                && !guard.hurt(level.damageSources().playerAttack(upper),10000),"parallel claims or cross-floor damage");
        lord.hurt(level.damageSources().playerAttack(upper),10000);
        site.reload();
        t.assertTrue(TrialSpire.mask(TrialSpire.record(site.chunk))==11 && site.enter(upper,3)==null
                && site.enter(lower,2)==guard,"old claim lost after roof payment");
        guard.hurt(level.damageSources().playerAttack(lower),10000);
        site.reload();
        t.assertTrue(TrialSpire.mask(TrialSpire.record(site.chunk))==15 && site.enter(lower,2)==null
                && site.enter(upper,3)==null,"legacy tower replay");
        t.assertTrue(SpireBattle.local(upper).objectives()==4 && !SpireBattle.rekindle(upper,site.chunk),
                "legacy cooldown lost");
        var old=TrialSpire.record(site.chunk);
        t.assertTrue(old.getLong("RekindleAt")==level.getGameTime()+SpireBattle.COOLDOWN,"cooldown duration");
        old.remove("RekindleAt");
        t.assertTrue(SpireBattle.rekindle(upper,site.chunk) && !SpireBattle.rekindle(upper,site.chunk),
                "altar did not produce exactly one challenger");
        var second=site.enter(upper,3);
        site.reload();
        t.assertTrue(second!=null && second.getMaxHealth()>lord.getMaxHealth() && TrialSpire.isLord(second)
                && TrialSpire.cleared(site.chunk,3) && !SpireBattle.local(upper).cleared(),"rematch identity");
        second.hurt(level.damageSources().playerAttack(upper),10000);
        t.assertTrue(site.count(Items.DIAMOND)==1 && site.count(ExpeditionItems.SPIRE_SEAL.get())==2
                && !SpireBattle.rekindle(upper,site.chunk) && TrialSpire.mask(TrialSpire.record(site.chunk))==15,
                "repeat first-win loot or stale cooldown");
        t.succeed();
    }

    @GameTest(template="den_site",batch="trial_spire",skyAccess=true)
    public static void swappedWorkshopAndBarracks(GameTestHelper t) {
        var level=t.getLevel();
        for (int workshop=1;workshop<=2;workshop++) {
            int shift=workshop==1?8:24;
            var base=t.absolutePos(new BlockPos(shift,5,shift));
            new SpireMasonry(level,base).build(workshop,3,workshop-1);
            var stock=(BarrelBlockEntity)level.getBlockEntity(SpireMasonry.stores(base,workshop));
            var rations=(BarrelBlockEntity)level.getBlockEntity(SpireMasonry.stores(base,3-workshop));
            t.assertTrue(stock!=null && rations!=null && stock.getItem(0).is(Equipment.guard("steel").getItem())
                    && stock.countItem(Materials.STEEL_INGOT.get())==3
                    && rations.getItem(0).is(Items.ARROW) && stock.getLootTable()==null
                    && level.getBlockState(base.offset(-3,1+5*workshop,3)).is(Blocks.SMITHING_TABLE)
                    && level.getBlockState(base.offset(-3,1+5*(3-workshop),3)).is(Blocks.FLETCHING_TABLE),
                    "workshop swap or part");
            for (int y=1;y<=35;y++) t.assertTrue(level.getBlockState(base.offset(0,y,-4)).is(Blocks.LADDER)
                    && level.getBlockState(base.offset(0,y,-6)).is(Blocks.LADDER),
                    "blocked main ladder");
            for (int y:new int[]{1,6,11,16,21,26,31,36}) t.assertTrue(level.getBlockState(base.above(y)).isAir()
                    && level.getBlockState(base.above(y+1)).isAir(),"blocked centre");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="trial_spire")
    public static void spireSpacingAndDrillPatterns(GameTestHelper t) {
        int count=0;
        for (int x=-100;x<100;x++) for (int z=50;z<150;z++) if (TrialSpire.candidate(5291,x,z)) {
            count++;
            for (int dx=-2;dx<=2;dx++) for (int dz=-2;dz<=2;dz++) if (dx!=0 || dz!=0)
                t.assertTrue(!TrialSpire.candidate(5291,x+dx,z+dz),"clustered sites");
        }
        t.assertTrue(count==800 && !TrialSpire.candidate(5291,2,3),"candidate density");
        var patterns=new java.util.HashSet<String>();
        for (int floor=0;floor<7;floor++) {
            var drill=SpireDrill.of(floor,1);
            var points=new StringBuilder();
            for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++)
                if (drill.hit(x,z,0,0,0,3,false)) points.append(x).append('/').append(z).append(',');
            t.assertTrue(!points.isEmpty() && patterns.add(points.toString()),"duplicate drill "+floor);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="trial_spire",skyAccess=true)
    public static void terraceOnSlope(GameTestHelper t) {
        var site=plot(t);
        for (int x=-6;x<=6;x++) for (int z=-6;z<=6;z++) for (int y=1;y<=Math.max(0,2-z);y++)
            site.level.setBlock(site.base.offset(x,y,z),Blocks.DIRT.defaultBlockState(),2);
        t.assertTrue(TrialSpire.build(site.level,site.base.above(2),1)
                && site.base.above(8).equals(TrialSpire.center(site.chunk)),"slope refused");
        for (int y=1;y<=8;y++) t.assertTrue(site.level.getBlockState(site.base.offset(0,y,6)).is(Blocks.LADDER)
                && site.level.getBlockState(site.base.offset(0,y,5)).isSolid(),"front approach");
        t.succeed();
    }

    @GameTest(template="empty",batch="trial_spire")
    public static void wheelSafeLanes(GameTestHelper t) {
        t.assertTrue(CinderWheel.hit(0,false,3,0) && !CinderWheel.hit(1,false,3,0)
                && CinderWheel.hit(1,false,2,2) && !CinderWheel.hit(0,false,2,2)
                && !CinderWheel.hit(0,false,4,2) && CinderWheel.hit(0,true,4,2)
                && !CinderWheel.hit(1,false,2,0) && CinderWheel.hit(1,true,2,0)
                && !CinderWheel.hit(0,true,2,2) && !CinderWheel.hit(1,true,4,2),"unsafe phase geometry");
        t.succeed();
    }

    @GameTest(template="den_site",batch="trial_spire",skyAccess=true)
    public static void spireNoLootStillAdvancesWorld(GameTestHelper t) {
        var site=plot(t);
        var level=site.level;
        var server=level.getServer();
        var store=server.overworld().getDataStorage();
        var original=WorldPressure.data(level);
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean wasEnabled=rule.get();
        var profile=new GameProfile(UUID.randomUUID(),"SpireTester");
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player=new ServerPlayer(server,level,profile,cookie.clientInformation());
        server.getPlayerList().placeNewPlayer(connection,player,cookie);
        try {
            rule.set(false,server);
            var pressure=new PressureData();
            pressure.visit(net.minecraft.world.level.Level.NETHER);
            store.set(WorldPressure.KEY,pressure);
            WorldPressure.refresh(level);
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
            double before=WorldPressure.points(level);
            t.assertTrue(TrialSpire.build(level,site.base,1),"no-loot fixture");
            for (int gate=0;gate<8;gate++) {
                var mob=site.enter(player,gate);
                t.assertTrue(mob!=null,"guard missing "+gate);
                if (gate==7) t.assertTrue(WorldPressure.points(level)==before,"ordinary guard raised pressure");
                mob.hurt(level.damageSources().playerAttack(player),10000);
                t.assertTrue(TrialSpire.cleared(site.chunk,gate),"no-loot gate stuck "+gate);
            }
            for (int gate=0;gate<7;gate++) {
                var cache=(BarrelBlockEntity)level.getBlockEntity(SpireMasonry.cache(site.base,gate));
                t.assertTrue(cache!=null && cache.isEmpty() && cache.getLootTable()==null,"missing or paid cache "+gate);
            }
            t.assertTrue(WorldPressure.points(level)>before+16
                    && !WorldPressure.record(level,"boss","spire_cinder_warden",3)
                    && !PlayerState.permanent(player).getBoolean("hunt_boss_spire_cinder_warden")
                    && player.getInventory().countItem(Items.EMERALD)==0
                    && player.getInventory().countItem(ExpeditionItems.ECHO_SHARD.get())==0
                    && site.count(ExpeditionItems.SPIRE_SEAL.get())==0 && site.count(Items.DIAMOND)==0
                    && site.count(Materials.FROST_IRON_INGOT.get())==0 && site.count(Materials.FROST_FLUX.get())==0
                    && level.getBlockState(site.base.offset(-1,4,-6)).is(Blocks.LADDER),
                    "world credit or no-loot rule");
        } finally {
            rule.set(wasEnabled,server);
            store.set(WorldPressure.KEY,original);
            WorldPressure.refresh(level);
            player.disconnect();
            server.getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }
}
