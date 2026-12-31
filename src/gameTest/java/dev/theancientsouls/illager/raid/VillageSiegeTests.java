package dev.theancientsouls.illager.raid;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.illager.raid.SiegeData.Outcome;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class VillageSiegeTests {
    private static final String BATCH="village_siege";

    @GameTest(template="empty",batch=BATCH)
    public static void warningsAndIndependentVillageCooldowns(GameTestHelper t) {
        var data=new SiegeData();
        var center=new BlockPos(101,75,-809);
        var resident=UUID.randomUUID();
        t.assertTrue(data.begin(center,true,0,Set.of())==null,"empty village received a warning");
        var b=data.begin(center,true,100,Set.of(resident));
        t.assertTrue(b!=null && !b.deployed() && b.warning==600
                && data.begin(center.east(3),false,101,Set.of(resident))==null,"duplicate or missing warning");
        b.warning=213;
        var access=t.getLevel().registryAccess();
        data=SiegeData.load(data.save(new CompoundTag(),access),access);
        b=data.active.get(b.id);
        t.assertTrue(b.warning==213 && !b.deployed() && b.natural,"warning did not resume");
        t.assertTrue(data.casualty(b,resident)==Outcome.DISMISSED,"warning counted as defeat");
        long end=100+SiegeData.COOLDOWN;
        t.assertTrue(!data.available(center.west(10),true,end-1) && data.available(center,true,end)
                && data.available(center,false,end-1) && data.available(center.east(160),true,end-1),
                "wrong cooldown, accidental suppression of a bottle or distant village");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void onlyTheLastResidentOrCommanderCanSettle(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        for (boolean lose:new boolean[]{false,true}) {
            var data=new SiegeData();
            var a=UUID.randomUUID();
            var b=UUID.randomUUID();
            var chief=UUID.randomUUID();
            var officer=UUID.randomUUID();
            var hero=UUID.randomUUID();
            var battle=data.begin(BlockPos.ZERO,false,99,Set.of(a,b));
            battle.deploy(4,new BlockPos(44,60,5),chief,Set.of(chief,officer));
            battle.heroes.add(hero);
            t.assertTrue(data.casualty(battle,officer)==Outcome.NONE && data.casualty(battle,a)==Outcome.NONE
                    && data.casualty(battle,UUID.randomUUID())==Outcome.NONE,"subordinate ended the raid");
            data=SiegeData.load(data.save(new CompoundTag(),access),access);
            battle=data.active.get(battle.id);
            data.expire(Long.MAX_VALUE);
            t.assertTrue(battle.deployed() && battle.army.equals(Set.of(chief)) && battle.command==4
                    && battle.heroes.equals(Set.of(hero)) && battle.last.equals(battle.rally)
                    && battle.villagers.equals(Set.of(b)) && !data.available(BlockPos.ZERO,true,Long.MAX_VALUE),
                    "timeout, roster change or missing commander after reload");
            t.assertTrue(data.casualty(battle,lose ? b : chief)==(lose ? Outcome.LOST : Outcome.VICTORY)
                    && data.casualty(battle,lose ? chief : b)==Outcome.NONE && data.active.isEmpty(),
                    "reversed first result after pursuit");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void dangerAndNoRemoteTickets(GameTestHelper t) {
        var random=RandomSource.create(4419L);
        int generals=0;
        for (int i=0;i<200;i++) {
            t.assertTrue(VillageSieges.command(0,random)==0,"early general");
            if (VillageSieges.command(75,random)==4) generals++;
        }
        t.assertTrue(generals>100 && VillageSieges.chance(0)==0 && VillageSieges.chance(65)>VillageSieges.chance(15),
                "danger did not change the army");
        var far=new BlockPos(14827211,66,-14573341);
        var pos=new ChunkPos(far);
        var level=t.getLevel();
        t.assertTrue(level.getChunkSource().getChunkNow(pos.x,pos.z)==null
                && SiegeGround.rally(level,far,0)==null && VillageSieges.village(level,far)==null
                && level.getChunkSource().getChunkNow(pos.x,pos.z)==null,"forced remote rally chunk");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void blockedMusterResumesThenDismissesWithoutVictory(GameTestHelper t) {
        var level=t.getLevel();
        var access=level.registryAccess();
        // A cliff village with no surface within 14 blocks of the village altitude.
        var center=t.absolutePos(new BlockPos(1,1,1)).above(100);
        var resident=UUID.randomUUID();
        var data=new SiegeData();
        var battle=data.begin(center,true,0,Set.of(resident));
        battle.warning=0;
        var legacy=battle.save();
        legacy.remove("Retry");
        legacy.remove("FailedMusters");
        var restored=SiegeData.Battle.load(legacy);
        t.assertTrue(restored!=null && restored.failedMusters==0 && restored.retry==0,"legacy warning stalled");
        VillageSieges.muster(level,data,battle);
        for (int i=0;i<13;i++) VillageSieges.muster(level,data,battle);
        data=SiegeData.load(data.save(new CompoundTag(),access),access);
        battle=data.active.get(battle.id);
        t.assertTrue(battle.failedMusters==1 && battle.retry==SiegeData.RETRY_TICKS-13
                && battle.army.isEmpty(),"reload reset a blocked deployment");
        int remaining=(SiegeData.MAX_MUSTERS-1)*SiegeData.RETRY_TICKS-13;
        for (int i=1;i<remaining;i++) VillageSieges.muster(level,data,battle);
        t.assertTrue(data.active.containsKey(battle.id) && battle.retry==1
                && battle.failedMusters==SiegeData.MAX_MUSTERS-1,"unexpected deployment deadline");
        VillageSieges.muster(level,data,battle);
        VillageSieges.muster(level,data,battle);
        t.assertTrue(data.active.isEmpty() && battle.failedMusters==SiegeData.MAX_MUSTERS
                && !battle.deployed() && battle.army.isEmpty() && battle.heroes.isEmpty()
                && data.casualty(battle,resident)==Outcome.NONE,"failed muster left a siege or a reward");
        data=SiegeData.load(data.save(new CompoundTag(),access),access);
        t.assertTrue(data.active.isEmpty() && !data.available(center,true,1000)
                && data.available(center,false,1000),"dismissal changed natural cooldown or blocked manual raid");
        t.succeed();
    }

    @GameTest(template="site",batch="village_muster")
    public static void generalCavalryAndImmediateRetreat(GameTestHelper t) {
        var level=t.getLevel();
        var store=level.getDataStorage();
        var previous=SiegeData.get(level);
        var data=new SiegeData();
        var origin=t.absolutePos(new BlockPos(12,4,12));
        var center=origin.west(48);
        var b=data.begin(center,false,0,Set.of(UUID.randomUUID()));
        var roots=IllagerArmy.raid(level,origin,4);
        try {
            store.set(SiegeData.KEY,data);
            for (int x=-9;x<=9;x++) for (int z=-9;z<=9;z++)
                level.setBlockAndUpdate(origin.offset(x,-1,z),Blocks.STONE.defaultBlockState());
            var point=SiegeGround.surface(level,origin.getX(),origin.getZ());
            t.assertTrue(point!=null,"rally surface unavailable at "+origin);
            // The GameTest enclosure may have a roof above the test floor. Flood the
            // exposed surface actually selected by the heightmap, then restore it.
            var dry=level.getBlockState(point);
            try {
                level.setBlockAndUpdate(point,Blocks.WATER.defaultBlockState());
                t.assertTrue(level.getBlockState(point).is(Blocks.WATER),"water fixture failed at "+point);
                var wet=SiegeGround.surface(level,point.getX(),point.getZ());
                t.assertTrue(wet==null && !SiegeGround.safe(level,point,1.5,3),
                        "flooded rally point accepted at "+point+"; heightmap candidate "+wet);
            } finally {
                level.setBlockAndUpdate(point,dry);
            }
            t.assertTrue(point.equals(SiegeGround.surface(level,point.getX(),point.getZ())),
                    "drained rally point unavailable at "+point);
            b.failedMusters=SiegeData.MAX_MUSTERS-1;
            t.assertTrue(SiegeTroops.muster(level,b,4,point,roots)
                    && !SiegeTroops.muster(level,b,4,point,roots),"army failed or spawned twice");
            VillageSieges.muster(level,data,b);
            t.assertTrue(b.failedMusters==0 && b.retry==0 && data.active.get(b.id)==b,
                    "deployment still subject to cancellation");
            var leader=roots.getFirst();
            var cells=new HashSet<BlockPos>();
            int riders=0;
            for (var root:roots) {
                t.assertTrue(cells.add(root.blockPosition()) && root.isAddedToLevel(),"stacked formation");
                for (var entity:root.getSelfAndPassengers().toList()) {
                    var mob=(Mob)entity;
                    if (mob.isPassenger()) riders++;
                    t.assertTrue(VillageSieges.member(mob) && VillageSieges.commander(mob)==(mob==leader)
                            && b.army.contains(mob.getUUID()) && mob.isPersistenceRequired()
                            && !(mob instanceof Raider raider && raider.canJoinRaid())
                            && !EventHooks.canEntityGrief(level,mob),"wrong member or destructive mob");
                }
            }
            t.assertTrue(riders>0 && roots.size()+riders==b.army.size(),"cavalry missing");
            leader.setHealth(leader.getMaxHealth()*.52f);
            leader.moveTo(leader.getX(),leader.getY()-7,leader.getZ(),0,0);
            SiegeTroops.locate(level,b,leader);
            t.assertTrue(leader.blockPosition().equals(point),"chief stuck underground");
            var savedChief=leader.saveWithoutId(new CompoundTag());
            var copy=(Mob)leader.getType().create(level);
            copy.load(savedChief);
            t.assertTrue(copy.getUUID().equals(b.leader) && VillageSieges.commander(copy)
                    && copy.getHealth()==leader.getHealth() && copy.blockPosition().equals(point),
                    "commander health, position or identity lost in entity save");
            var loaded=SiegeData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            store.set(SiegeData.KEY,loaded);
            var restored=loaded.active.get(b.id);
            VillageSieges.show(level,restored);
            t.assertTrue(restored.bar.getName().getContents() instanceof TranslatableContents title
                    && title.getKey().endsWith(".leader") && Math.abs(restored.bar.getProgress()-.52f)<.001f,
                    "lost position or health bar");
            roots.get(1).kill();
            t.assertTrue(loaded.active.containsKey(b.id),"subordinate settled a siege");
            leader.kill();
            t.assertTrue(loaded.active.isEmpty() && VillageSieges.retreating(roots.get(2))
                    && roots.get(2).isNoAi(),"waited for survivors or missed a confirmed death");
        } finally {
            for (var root:roots) for (var entity:root.getSelfAndPassengers().toList()) entity.discard();
            store.set(SiegeData.KEY,previous);
        }
        t.succeed();
    }

    @GameTest(template="site",batch="village_fall")
    public static void villageFallsWithoutLootingOrChangingResult(GameTestHelper t) {
        var level=t.getLevel();
        var previous=SiegeData.get(level);
        var data=new SiegeData();
        var villager=t.spawn(EntityType.VILLAGER,8,3,8);
        var chief=t.spawn(EntityType.PILLAGER,15,3,8);
        var guard=t.spawn(EntityType.VINDICATOR,16,3,10);
        var store=t.absolutePos(new BlockPos(7,3,8));
        level.setBlockAndUpdate(store,Blocks.BARREL.defaultBlockState());
        var barrel=(BarrelBlockEntity)level.getBlockEntity(store);
        barrel.setItem(0,new ItemStack(Items.DIAMOND,7));
        try {
            level.getDataStorage().set(SiegeData.KEY,data);
            var b=data.begin(villager.blockPosition(),false,0,Set.of(villager.getUUID()));
            SiegeTroops.enlist(chief,b,true);
            SiegeTroops.enlist(guard,b,false);
            b.deploy(0,chief.blockPosition(),chief.getUUID(),Set.of(chief.getUUID(),guard.getUUID()));
            villager.kill();
            t.assertTrue(data.active.isEmpty() && chief.isCelebrating() && guard.isCelebrating()
                    && VillageSieges.retreating(chief),"village did not fall immediately");
            for (int i=0;i<60;i++) SiegeTroops.tick(new EntityTickEvent.Post(guard));
            chief.kill();
            t.assertTrue(!guard.isCelebrating() && !guard.isRemoved() && guard.getTarget()==null
                    && data.active.isEmpty() && VillageSieges.retreating(guard),"pursuit reversed the loss");
            for (int i=0;i<140;i++) SiegeTroops.tick(new EntityTickEvent.Post(guard));
            t.assertTrue(guard.isRemoved() && level.getBlockEntity(store)==barrel && barrel.getItem(0).is(Items.DIAMOND)
                    && barrel.getItem(0).getCount()==7,"villagers lost goods or the garrison stayed");
        } finally {
            barrel.clearContent();
            level.removeBlock(store,false);
            villager.discard();
            chief.discard();
            guard.discard();
            level.getDataStorage().set(SiegeData.KEY,previous);
        }
        t.succeed();
    }

    private static ServerPlayer visitor(ServerLevel level) {
        var profile=new GameProfile(UUID.randomUUID(),"SiegeWitness");
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var player=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        var connection=new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    @GameTest(template="site",batch="village_omen")
    public static void occupiedVillageBottleAndNoVanillaWaves(GameTestHelper t) {
        var level=t.getLevel();
        var store=level.getDataStorage();
        var previous=SiegeData.get(level);
        var data=new SiegeData();
        var player=visitor(level);
        var bed=t.absolutePos(new BlockPos(11,3,11));
        var manager=level.getPoiManager();
        var villager=t.spawn(EntityType.VILLAGER,10,3,11);
        villager.setNoAi(true);
        try {
            store.set(SiegeData.KEY,data);
            player.moveTo(bed.getX()+.5,bed.getY(),bed.getZ()+.5,0,0);
            var home=level.registryAccess().registryOrThrow(Registries.POINT_OF_INTEREST_TYPE).getHolderOrThrow(PoiTypes.HOME);
            manager.add(bed,home);
            t.assertTrue(manager.take(h->h.is(PoiTypes.HOME),(h,p)->p.equals(bed),bed,1).isPresent(),"POI unavailable");
            t.assertTrue(VillageSieges.village(level,bed)!=null,"occupied village missing");
            var natural=VillageSieges.start(level,bed,true);
            t.assertTrue(natural!=null && natural.warning==600 && !natural.deployed()
                    && natural.bar.getPlayers().contains(player),"natural warning was invisible");
            data.finish(natural,Outcome.DISMISSED);
            t.assertTrue(VillageSieges.start(level,bed,true)==null,"natural cooldown bypassed");
            player.addEffect(new MobEffectInstance(MobEffects.BAD_OMEN,1200,0));
            MobEffects.BAD_OMEN.value().applyEffectTick(player,0);
            player.removeEffect(MobEffects.BAD_OMEN);
            t.assertTrue(player.hasEffect(MobEffects.RAID_OMEN) && player.getEffect(MobEffects.RAID_OMEN).getDuration()==600
                    && bed.equals(player.getRaidOmenPosition()),"bottle did not convert at the village");
            MobEffects.RAID_OMEN.value().applyEffectTick(player,0);
            t.assertTrue(player.getRaidOmenPosition()==null && level.getRaidAt(bed)==null
                    && data.active.size()==1,"vanilla waves survived or bottle failed");
            var b=data.active.values().iterator().next();
            t.assertTrue(!b.natural && b.warning==0 && b.villagers.contains(villager.getUUID()),
                    "manual siege got a second countdown");
            level.getRaids().createOrExtendRaid(player,bed);
            t.assertTrue(data.active.size()==1,"second player created another army");
        } finally {
            for (var b:data.active.values()) {
                b.bar.removeAllPlayers();
                for (var id:b.army) if (level.getEntity(id) instanceof Mob mob) mob.discard();
            }
            store.set(SiegeData.KEY,previous);
            manager.remove(bed);
            villager.discard();
            player.disconnect();
            level.getServer().getPlayerList().remove(player);
        }
        t.succeed();
    }
}
