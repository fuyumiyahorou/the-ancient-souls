package dev.theancientsouls.combat;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.combat.BattleSync.Timer;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.BossArts;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.realms.RealmArts;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.trauma.FieldMedicine;
import dev.theancientsouls.trauma.MedicalSupplies;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BattleFeedbackTests {
    private static final class Fighter extends FakePlayer {
        Fighter(GameTestHelper t) {
            super(t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-feedback"));
            setGameMode(GameType.SURVIVAL);
            setPos(t.absolutePos(new BlockPos(2,1,1)).getBottomCenter());
            setYRot(0);
            setXRot(16);
            setOnGround(true);
            tickCount=80;
            attackStrengthTicker=60;
        }
    }

    @GameTest(template="empty")
    public static void attackDodgeFailureAndCore(GameTestHelper t) {
        var p=new Fighter(t);
        var sword=Equipment.create("sword","iron");
        PlayerState.setSkill(p,"attack",Equipment.level(sword));
        p.setItemInHand(InteractionHand.MAIN_HAND,sword);
        sword.forEachModifier(EquipmentSlot.MAINHAND,(attr,mod)->p.getAttribute(attr).addOrUpdateTransientModifier(mod));
        var cow=t.spawn(EntityType.COW,2,1,3);
        float health=cow.getHealth();
        Combat.action(p,0);
        t.assertTrue(health>cow.getHealth() && Combat.cooldown(p,Timer.HEAVY)==20,"no real heavy hit feedback");
        PlayerState.vitals(p).putFloat("stamina",0);
        Combat.action(p,1);
        t.assertTrue(Combat.cooldown(p,Timer.DODGE)==0 && Combat.cooldown(p,Timer.TIRED)==16,"failed dodge started cooldown");
        PlayerState.vitals(p).putFloat("stamina",100);
        Combat.action(p,1);
        t.assertTrue(Combat.cooldown(p,Timer.DODGE)==SkillEffects.dodgeCooldown(PlayerState.skill(p,"agility")),"dodge duration");
        for (int i=0;i<8 && !Equipment.broken(sword);i++) sword.hurtAndBreak(4000,p,EquipmentSlot.MAINHAND);
        t.assertTrue(Equipment.broken(sword) && Combat.cooldown(p,Timer.BROKEN)==24,"core break not reported");
        var other=new Fighter(t);
        for (var timer:BattleSync.TIMERS) t.assertTrue(Combat.cooldown(other,timer)==0,"foreign timer "+timer);
        p.tickCount+=24;
        for (var timer:BattleSync.TIMERS) t.assertTrue(Combat.cooldown(p,timer)==0,"expired timer "+timer);
        t.succeed();
    }

    @GameTest(template="empty")
    public static void sameIdRespawnDropsRhythmButKeepsInputSequence(GameTestHelper t) {
        var level=t.getLevel();
        var players=level.getServer().getPlayerList();
        var profile=new GameProfile(UUID.randomUUID(),"tas-life");
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var old=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation()) {
            void ready() { attackStrengthTicker=60; }
        };
        players.placeNewPlayer(connection,old,cookie);
        try {
            old.setGameMode(GameType.SURVIVAL);
            old.setPos(t.absolutePos(new BlockPos(2,1,1)).getBottomCenter());
            old.setYRot(0);
            old.setXRot(16);
            old.setOnGround(true);
            old.tickCount=32000;
            var sword=Equipment.create("sword","iron");
            PlayerState.setSkill(old,"attack",Equipment.level(sword));
            old.setItemInHand(InteractionHand.MAIN_HAND,sword);
            sword.forEachModifier(EquipmentSlot.MAINHAND,(attr,mod)->old.getAttribute(attr).addOrUpdateTransientModifier(mod));
            old.ready();
            var cow=t.spawn(EntityType.COW,2,1,3);
            float hp=cow.getHealth();
            Combat.receive(old,new Combat.Action(0,50));
            Combat.receive(old,new Combat.Action(1,51));
            t.assertTrue(cow.getHealth()<hp && Combat.cooldown(old,Timer.HEAVY)==20
                    && Combat.cooldown(old,Timer.DODGE)>0,"old player did not attack and dodge");
            var fresh=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
            fresh.setId(old.getId());
            fresh.connection=old.connection;
            fresh.setPos(old.position());
            fresh.setOnGround(true);
            fresh.tickCount=1;
            BattleSync.clonePlayer(new PlayerEvent.Clone(fresh,old,true));
            var timers=new int[BattleSync.TIMERS.length];
            BattleSync.readTimers(fresh,timers);
            t.assertTrue(Arrays.stream(timers).sum()==0 && Combat.dodgeDuration(fresh)==0
                    && Combat.cooldown(old,Timer.HEAVY)==0,"old rhythm persisted across clone");
            var buffer=Unpooled.buffer();
            try {
                var packet=new BattleSync.Snapshot(level.dimension().location(),fresh.getId(),BattleSight.NONE,0,timers);
                BattleSync.CODEC.encode(buffer,packet);
                t.assertTrue(Arrays.stream(BattleSync.CODEC.decode(buffer).ticks()).sum()==0 && !buffer.isReadable(),
                        "fresh packet retained old timers");
                timers[Timer.HEAVY.ordinal()]=32019;
                timers[Timer.DODGE.ordinal()]=32012;
                BattleSync.CODEC.encode(buffer,packet);
                t.assertTrue(Arrays.stream(BattleSync.CODEC.decode(buffer).ticks()).sum()==0 && !buffer.isReadable(),
                        "out-of-range cooldown reached the wire");
            } finally { buffer.release(); }
            Combat.receive(fresh,new Combat.Action(1,51));
            t.assertTrue(Combat.cooldown(fresh,Timer.DODGE)==0,"replayed input accepted");
            Combat.receive(fresh,new Combat.Action(1,52));
            t.assertTrue(Combat.cooldown(fresh,Timer.DODGE)>0,"fresh player could not dodge");
            BattleSync.logout(new PlayerEvent.PlayerLoggedOutEvent(fresh));
            t.assertTrue(Combat.cooldown(fresh,Timer.DODGE)==0,"old cooldown survived logout");
        } finally {
            old.disconnect();
            players.remove(old);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void observeBadgeThroughClearSightOnly(GameTestHelper t) {
        var p=new Fighter(t);
        var mob=t.spawn(EntityType.COW,2,1,3);
        var tag=mob.getPersistentData();
        tag.putBoolean(Elites.ELITE,true);
        tag.putString(Elites.ELITE+"_kind","VAMPIRE");
        tag.putLong(Elites.ELITE+"_regen_at",100);
        var focus=BattleSight.observe(p);
        t.assertTrue(focus.subject()==mob.getId() && focus.affixes()==5,"visible affixes lost "+focus);
        mob.setInvisible(true);
        t.assertTrue(BattleSight.observe(p).affixes()==0,"invisible mob revealed");
        mob.setInvisible(false);
        tag.putString(Elites.ELITE+"_kind","CHAMPION");
        tag.remove(Elites.ELITE+"_regen_at");
        tag.putInt(TheAncientSouls.MOD_ID+":stars",4);
        focus=BattleSight.observe(p);
        t.assertTrue(focus.affixes()==16 && focus.stars()==4,"champion stars "+focus);
        t.setBlock(2,1,2,Blocks.STONE);
        t.setBlock(2,2,2,Blocks.STONE);
        t.assertTrue(BattleSight.observe(p).subject()!=mob.getId(),"mob through a wall");
        p.setGameMode(GameType.SPECTATOR);
        t.assertTrue(BattleSight.observe(p).equals(BattleSight.NONE),"spectator observation");
        t.succeed();
    }

    @GameTest(template="empty")
    public static void committedCastsSurviveHalfHealthAndClearOnInterrupt(GameTestHelper t) {
        var level=t.getLevel();
        var profile=new GameProfile(UUID.randomUUID(),"tas-cast");
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var p=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        var players=level.getServer().getPlayerList();
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(connection);
        players.placeNewPlayer(connection,p,cookie);
        try {
            var home=t.absolutePos(new BlockPos(2,1,2));
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(home.getBottomCenter().add(0,0,2));
            var first=List.of(BattleSight.Move.FAULT,BattleSight.Move.BRAND,BattleSight.Move.THREAD,
                    BattleSight.Move.PRESSURE,BattleSight.Move.HEAT,BattleSight.Move.GRAVITY);
            for (int rank=1;rank<=6;rank++) {
                var boss=DelveBoss.create(level,rank);
                boss.setHome(home);
                boss.setPos(home.getBottomCenter());
                boss.setTarget(p);
                boolean realm=rank>=4;
                t.assertTrue(current(boss)==null,"preview before tell "+rank);
                if (realm) RealmArts.tick(boss); else BossArts.tick(boss);
                var move=first.get(rank-1);
                t.assertTrue(new BattleSight.Cast(move,36,36).equals(current(boss)),"initial cast "+rank+" "+current(boss));
                boss.setHealth(boss.getMaxHealth()*.4f);
                if (realm) RealmArts.tick(boss); else BossArts.tick(boss);
                t.assertTrue(boss.secondPhase() && new BattleSight.Cast(move,35,36).equals(current(boss)),
                        "mid-cast re-timing "+rank+" "+current(boss));
                boss.interrupt();
                t.assertTrue(current(boss)==null,"leaked interrupted attack "+rank);
            }
        } finally {
            p.disconnect();
            players.remove(p);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }

    private static BattleSight.Cast current(DelveBoss boss) {
        return boss.rank()>=4 ? RealmArts.current(boss) : BossArts.current(boss);
    }

    @GameTest(template="empty")
    public static void patchAndBoundedOwnerPacket(GameTestHelper t) {
        var p=new Fighter(t);
        PlayerState.vitals(p).putFloat("hp_left_leg",0);
        var patch=FieldMedicine.PAIN_PATCH.toStack();
        p.setItemInHand(InteractionHand.MAIN_HAND,patch);
        t.assertTrue(patch.use(t.getLevel(),p,InteractionHand.MAIN_HAND).getResult().consumesAction()
                && MedicalSupplies.usesLeft(patch)==2,"one dose from the three-use patch");
        var ticks=new int[BattleSync.TIMERS.length];
        BattleSync.readTimers(p,ticks);
        t.assertTrue(ticks[Timer.RELIEF.ordinal()]==400 && ticks[Timer.PAIN.ordinal()]==1200,"patch timers");
        long now=t.getLevel().getGameTime();
        for (var timer:BattleSync.TIMERS) if (timer.key!=null && timer!=Timer.PAIN && timer!=Timer.RELIEF)
            PlayerState.permanent(p).putLong(timer.key,now+timer.duration);
        PlayerState.permanent(p).putString("private","hidden marker".repeat(200));
        BattleSync.readTimers(p,ticks);
        for (var timer:BattleSync.TIMERS) if (timer.key!=null)
            t.assertTrue(ticks[timer.ordinal()]==timer.duration,"missing "+timer);
        var buffer=Unpooled.buffer();
        try {
            var sight=new BattleSight(11,0,0,2,BattleSight.Move.CURRENT,21,30);
            var packet=new BattleSync.Snapshot(t.getLevel().dimension().location(),p.getId(),sight,0,ticks);
            BattleSync.CODEC.encode(buffer,packet);
            t.assertTrue(buffer.readableBytes()<128,"oversized packet");
            var decoded=BattleSync.CODEC.decode(buffer);
            t.assertTrue(Arrays.equals(decoded.ticks(),ticks) && decoded.sight().equals(sight)
                    && decoded.owner()==p.getId() && decoded.dimension().equals(packet.dimension()) && !buffer.isReadable(),"wire mismatch");
        } finally { buffer.release(); }
        BattleSync.readTimers(new Fighter(t),ticks);
        t.assertTrue(Arrays.stream(ticks).sum()==0,"private cooldown crossed players");
        t.succeed();
    }
}
