package dev.theancientsouls.curse.host;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.curse.host.CursedHost.Kind;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.DelveBattlePressure;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Set;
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
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CursedHostTests {
    private static CursedHost create(GameTestHelper t,Kind kind) {
        var pos=t.absolutePos(new BlockPos(2,1,2));
        return CursedHost.create(t.getLevel(),pos,kind.id);
    }

    @GameTest(template="empty",batch="host_expiry")
    public static void hostAffinitiesAndLimitedEffects(GameTestHelper t) {
        for (var kind:Kind.values()) {
            var host=create(t,kind);
            var identity=BossIdentities.of(host);
            t.assertTrue(Affinity.CURSE.matches(host) && (kind.boss?identity!=null && !identity.apex()
                    && kind.id.equals(identity.id()):identity==null),"identity "+kind);
            var copy=kind.type().create(t.getLevel());
            host.setHealth(8);
            copy.load(host.saveWithoutId(new CompoundTag()));
            t.assertTrue(CursedHost.home(host).equals(CursedHost.home(copy)) && copy.getHealth()==8,"home "+kind);
            var victim=EntityType.COW.create(t.getLevel());
            victim.setPos(host.position());
            victim.setNoAi(true);
            copy.arts.contact(copy,victim,4);
            var effect=switch(kind.faction) {
                case 0 -> MobEffects.WEAKNESS;
                case 1 -> MobEffects.MOVEMENT_SLOWDOWN;
                default -> MobEffects.DIG_SLOWDOWN;
            };
            int ticks=kind.boss?80:40;
            t.assertTrue(copy.getHealth()==(kind.faction==0?10:8) && victim.hasEffect(effect)
                    && victim.getEffect(effect).getDuration()==ticks,"contact "+kind);
            for (int i=0;i<ticks-1;i++) victim.baseTick();
            t.assertTrue(victim.hasEffect(effect),"ended early");
            victim.baseTick();
            t.assertTrue(victim.getActiveEffects().isEmpty(),"permanent "+kind);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="host_duel")
    public static void laneJumpAndPounce(GameTestHelper t) {
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        var vampire=create(t,Kind.VAMPIRE_LORD);
        var origin=vampire.position();
        player.setPos(origin.add(0,0,3));
        vampire.arts.cooldown=0;
        vampire.arts.step(vampire,player);
        t.assertTrue(vampire.windup()==19 && vampire.arts.inLane(player),"blood line not locked windup="+vampire.windup()
                +" los="+vampire.hasLineOfSight(player)+" enemy="+vampire.canAttack(player));
        player.setPos(origin.add(2,0,3));
        t.assertTrue(!vampire.arts.inLane(player),"line tracked dodge");
        for(int i=0;i<19;i++) vampire.arts.step(vampire,player);
        t.assertTrue(vampire.windup()==0 && !player.hasEffect(MobEffects.WEAKNESS),"line dodge");
        var knight=create(t,Kind.HOLLOW_KNIGHT);
        player.setOnGround(true);
        t.assertTrue(HostArts.grounded(knight,player),"slam missed");
        player.setOnGround(false);
        t.assertTrue(!HostArts.grounded(knight,player),"jump did not clear shockwave");
        var wolf=create(t,Kind.MOON_WOLF);
        wolf.arts.cooldown=0;
        for(int i=0;i<20;i++) wolf.arts.step(wolf,player);
        t.assertTrue(wolf.getDeltaMovement().horizontalDistanceSqr()>.7 && wolf.getDeltaMovement().y>0,"pounce");
        wolf.setPos(origin.add(0,0,13));
        t.assertTrue(!wolf.canAttack(player),"left crypt");
        wolf.arts.step(wolf,player);
        t.assertTrue(wolf.windup()==0,"carried attack out of arena");
        t.succeed();
    }

    @GameTest(template="empty",batch="host_rewards")
    public static void distinctVerifiedRegalia(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(2,1,2));
        var region=new AABB(pos).inflate(5);
        var old=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,region));
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous=rule.get();
        var profile=new GameProfile(UUID.randomUUID(),"CryptVisitor");
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var conn=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(conn);
        NetworkRegistry.configureMockConnection(conn);
        var hunter=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(conn,hunter,cookie);
        try(var ledger=new DelveBattlePressure(level)) {
            hunter.setGameMode(GameType.SURVIVAL);
            hunter.setPos(pos.north(2).getBottomCenter());
            rule.set(true,level.getServer());
            var prizes=Set.of(CursedHost.BLOOD_FANG.get(),CursedHost.HOLLOW_PLATE.get(),CursedHost.LUNAR_HEART.get());
            for (var kind:Kind.values()) {
                var mob=create(t,kind);
                t.assertTrue(level.addFreshEntity(mob),"join "+kind);
                mob.hurt(level.damageSources().playerAttack(hunter),10000);
                var drops=level.getEntitiesOfClass(ItemEntity.class,region,e->!old.contains(e));
                var items=drops.stream().map(ItemEntity::getItem).filter(s->prizes.contains(s.getItem())).toList();
                t.assertTrue(mob.isDeadOrDying() && (kind.boss?items.size()==1 && items.getFirst().is(kind.prize())
                        && items.getFirst().getCount()==1:items.isEmpty()),"wrong material "+kind+" "+items);
                drops.forEach(ItemEntity::discard);
                mob.discard();
            }
        } finally {
            rule.set(previous,level.getServer());
            hunter.disconnect();
            level.getServer().getPlayerList().remove(hunter);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }
}
