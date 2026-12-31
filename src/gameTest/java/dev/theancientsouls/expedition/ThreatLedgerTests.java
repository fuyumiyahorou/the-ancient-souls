package dev.theancientsouls.expedition;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.ecology.RockBeast;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ThreatLedgerTests {
    private ThreatLedgerTests() {}

    private static <T extends Mob> T elite(T mob, String kind) {
        mob.getPersistentData().putBoolean(Elites.ELITE,true);
        mob.getPersistentData().putString(MOD_ID + ":elite_kind",kind);
        return mob;
    }

    private static void check(GameTestHelper test, Mob mob, String category, String id, int tier) {
        var actual = ThreatLedger.classify(mob);
        test.assertTrue(new ThreatLedger.Threat(category,id,tier).equals(actual),id + " got " + actual);
    }

    @GameTest(template = "empty", batch = "threat_ledger")
    public static void identityPrecedence(GameTestHelper test) {
        var level = test.getLevel();
        var stray = elite(EntityType.STRAY.create(level),"SENTINEL");
        check(test,stray,"special","sentinel",1);
        stray.addTag(MOD_ID + ":boss");
        check(test,stray,"boss","guardian_snow",1);
        var fire = EntityType.BLAZE.create(level);
        fire.addTag(MOD_ID + ":boss");
        check(test,fire,"boss","guardian_fire",2);
        var sky = EntityType.PHANTOM.create(level);
        sky.addTag(MOD_ID + ":boss");
        check(test,sky,"boss","guardian_sky",3);
        var beast = elite(RockBeast.TYPE.get().create(level),"FRENZY");
        check(test,beast,"special","rock_beast",2);
        var old = beast.saveWithoutId(new CompoundTag());
        old.putLong("GuardDen",test.absolutePos(BlockPos.ZERO).asLong());
        beast.load(old);
        check(test,beast,"boss","den_chief",1);
        var hunter = EntityType.SPIDER.create(level);
        Hunters.mark(hunter,Hunters.Kind.NIGHT);
        check(test,hunter,"special","hunter_nightweaver",1);
        var mob = elite(EntityType.ZOMBIE.create(level),"WEBBER");
        mob.getPersistentData().putLong(MOD_ID + ":elite_regen_at",33L);
        check(test,mob,"elite","webber_regenerator",2);
        mob.getPersistentData().remove(MOD_ID + ":elite_regen_at");
        mob.getPersistentData().putBoolean(MOD_ID + ":elite_vampire_webber",true);
        check(test,mob,"elite","vampire_webber",2);
        check(test,elite(mob,"VAMPIRE"),"elite","vampire_webber",2);
        test.assertTrue(ThreatLedger.classify(EntityType.EVOKER.create(level)) == null,"mansion evoker");
        var patrol = EntityType.PILLAGER.create(level);
        patrol.setPatrolLeader(true);
        test.assertTrue(ThreatLedger.classify(patrol) == null,"patrol counted as raid");
        test.succeed();
    }

    private static void add(GameTestHelper test, Mob mob) {
        mob.setPos(test.absolutePos(new BlockPos(1,1,1)).getCenter());
        test.assertTrue(test.getLevel().addFreshEntity(mob),"failed spawn");
    }

    private static void kill(GameTestHelper test, Mob mob, DamageSource cause) {
        add(test,mob);
        test.assertTrue(mob.hurt(cause,10000) && mob.isDeadOrDying(),"fixture damage rejected "+mob);
        mob.discard();
    }

    @GameTest(template = "den_site", batch = "threat_ledger")
    public static void creditAndReplay(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var previous = WorldPressure.data(level);
        var store = server.overworld().getDataStorage();
        var profile = new GameProfile(UUID.randomUUID(),"LedgerTester");
        var cookie = new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player = new ServerPlayer(server,level,profile,cookie.clientInformation());
        server.getPlayerList().placeNewPlayer(connection,player,cookie);
        try {
            store.set(WorldPressure.KEY,new PressureData());
            WorldPressure.refresh(level);
            player.setPos(test.absolutePos(new BlockPos(3,1,3)).getCenter());
            player.setGameMode(GameType.SURVIVAL);
            var inv = player.getInventory();
            inv.clearContent();
            var attack = player.damageSources().playerAttack(player);
            var shard = ExpeditionItems.ECHO_SHARD.get();

            kill(test,elite(EntityType.SKELETON.create(level),"WEBBER"),attack);
            kill(test,elite(EntityType.ZOMBIE.create(level),"WEBBER"),attack);
            test.assertTrue(inv.countItem(Items.COPPER_INGOT) == 2,"cross-species duplicate or missing elite");
            kill(test,elite(EntityType.STRAY.create(level),"SENTINEL"),level.damageSources().fall());
            test.assertTrue(inv.countItem(Items.IRON_INGOT) == 0 && !WorldPressure.data(level)
                    .save(new CompoundTag(),level.registryAccess()).getCompound("special").contains("sentinel"),
                    "environment alone earned credit");
            kill(test,elite(EntityType.STRAY.create(level),"SENTINEL"),attack);
            test.assertTrue(inv.countItem(Items.IRON_INGOT) == 2,"global and personal first after environment");

            player.setGameMode(GameType.CREATIVE);
            kill(test,elite(EntityType.SKELETON.create(level),"FRENZY"),attack);
            player.setGameMode(GameType.SURVIVAL);
            var egg = elite(EntityType.SKELETON.create(level),"FRENZY");
            var tag = egg.saveWithoutId(new CompoundTag());
            tag.putString("neoforge:spawn_type","SPAWN_EGG");
            egg.load(tag);
            kill(test,egg,attack);
            var retired = elite(EntityType.SKELETON.create(level),"FRENZY");
            add(test,retired);
            retired.discard();
            test.assertTrue(inv.countItem(Items.COPPER_INGOT) == 2 && WorldPressure.record(level,"elite","frenzy",2),
                    "creative, egg or removal claimed credit");

            test.assertTrue(WorldPressure.stage(level) == 0,"fixture must start below first threshold");
            kill(test,EntityType.WARDEN.create(level),attack);
            test.assertTrue(WorldPressure.stage(level) >= 1 && inv.countItem(Items.EMERALD) == 4
                    && inv.countItem(shard) == 0,"stage crossing leaked shards or boss reward missing");
            kill(test,elite(EntityType.ZOMBIE.create(level),"WEBBER"),attack);
            kill(test,elite(EntityType.SKELETON.create(level),"VAMPIRE"),attack);
            test.assertTrue(inv.countItem(shard) == 1 && inv.countItem(Items.COPPER_INGOT) == 4,
                    "category cooldown or personal credit");
            PlayerState.permanent(player).putLong("hunt_echo_elite",server.overworld().getGameTime() - 1200);
            kill(test,elite(EntityType.ZOMBIE.create(level),"WEBBER"),attack);
            test.assertTrue(inv.countItem(shard) == 2 && inv.countItem(Items.COPPER_INGOT) == 4,"renewable shards");

            var captain = EntityType.PILLAGER.create(level);
            add(test,captain);
            var raid = new Raid(42,level,captain.blockPosition());
            raid.joinRaid(1,captain,captain.blockPosition(),true);
            captain.setPatrolLeader(true);
            raid.setLeader(1,captain);
            test.assertTrue(captain.hurt(attack,2),"raid participant");
            captain.invulnerableTime=0;
            captain.hurt(level.damageSources().fall(),10000);
            test.assertTrue(captain.isDeadOrDying() && !WorldPressure.record(level,"boss","raid_captain",1),
                    "raid membership lost before death");
            captain.discard();
            raid.stop();
        } finally {
            store.set(WorldPressure.KEY,previous);
            WorldPressure.refresh(level);
            player.disconnect();
            server.getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
        test.succeed();
    }
}
