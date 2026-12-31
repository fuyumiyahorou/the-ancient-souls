package dev.theancientsouls.bestiary;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.expedition.HuntCreditTests.Visitor;
import dev.theancientsouls.expedition.ThreatLedger;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.function.Consumer;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BestiaryTests {
    @GameTest(template="empty",batch="bestiary_catalog")
    public static void rosterAndCodec(GameTestHelper t) {
        var types=new HashSet<EntityType<?>>();
        var rows=new ArrayList<BestiarySync.Row>();
        for (var entry:Bestiary.entries()) {
            types.add(entry.type());
            t.assertTrue(entry.type().create(t.getLevel()) instanceof Mob,"not a mob "+entry.id());
            t.assertTrue(Bestiary.byId(entry.id())==entry && !entry.name().getString().isBlank()
                    && entry.drops().stream().noneMatch(s->s.isEmpty()),"invalid row "+entry.id());
            rows.add(new BestiarySync.Row(entry.id(),Integer.MAX_VALUE,63));
        }
        for (var key:BuiltInRegistries.ENTITY_TYPE.keySet()) {
            if (!key.getNamespace().equals(MOD_ID) || key.getPath().equals("grave_guard")) continue;
            var type=BuiltInRegistries.ENTITY_TYPE.get(key);
            if (!types.contains(type)) t.assertTrue(!(type.create(t.getLevel()) instanceof Mob),"missing "+key);
        }
        for (var id:List.of("zombie","ender_dragon","wither","wither_end","wither_nether","celos","iskar","volkar",
                "cinder_warden","sunmane_prime","bristleboar_prime","barkbeetle_relentless","sunfrill","deep_drake","rock_den_chief","soul_fragment"))
            t.assertTrue(Bestiary.byId(id)!=null,"variant missing "+id);
        t.assertTrue(Bestiary.byId("zombie").search().contains("僵尸") && Bestiary.byId("zombie").search().contains("zombie"),
                "cross-language search");
        var level=t.getLevel();
        var hound=IllagerArmy.create(level,t.absolutePos(new BlockPos(2,1,2)),IllagerArmy.Unit.HOUND);
        var wild=EntityType.WOLF.create(level);
        var enemy=EntityType.VEX.create(level);
        enemy.setOwner(EntityType.EVOKER.create(level));
        t.assertTrue(hound!=null && Bestiary.of(hound).id().equals("illager_hound")
                && Bestiary.of(hound).affinities().equals(Affinity.of(hound))
                && Bestiary.of(hound).search().contains("灾厄")
                && Bestiary.of(hound).search().contains("illager"),"hound origin and search");
        t.assertTrue(Bestiary.of(wild).id().equals("wolf") && Bestiary.of(wild).affinities().equals(Affinity.of(wild))
                && !Bestiary.of(wild).affinities().contains(Affinity.ILLAGER),"wild wolf lost Nature");
        t.assertTrue(Bestiary.of(enemy).affinities().equals(Affinity.of(enemy))
                && Bestiary.of(enemy).affinities().contains(Affinity.ILLAGER),"hostile vex origin");
        t.assertTrue(Bestiary.of(EntityType.VEX.create(level))!=null,"orphan vex excluded");
        var buffer=Unpooled.buffer();
        try {
            BestiarySync.ROWS.encode(buffer,rows);
            t.assertTrue(buffer.readableBytes()<32768 && BestiarySync.ROWS.decode(buffer).equals(rows)
                    && !buffer.isReadable(),"bestiary snapshot roundtrip");
        } finally { buffer.release(); }
        var book=new CompoundTag();
        BestiaryLedger.increment(book,"zombie",1);
        book.getCompound("zombie").putInt("kills",Integer.MAX_VALUE);
        var updated=BestiaryLedger.increment(book,"zombie",6);
        t.assertTrue(updated.kills()==Integer.MAX_VALUE && updated.variants()==7
                && book.getCompound("zombie").getBoolean("firstDefeated"),"saturation and cumulative variants");
        t.succeed();
    }

    private static Mob spawn(GameTestHelper t,EntityType<? extends Mob> type) {
        var mob=type.create(t.getLevel());
        mob.setPos(t.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
        mob.setNoAi(true);
        t.assertTrue(t.getLevel().addFreshEntity(mob),"spawn");
        return mob;
    }

    @GameTest(template="empty",batch="bestiary_credit")
    public static void personalAndSharedCredit(GameTestHelper t) {
        var level=t.getLevel();
        try (var one=new Visitor(level,"BookA");var two=new Visitor(level,"BookB")) {
            var a=one.p;
            var b=two.p;
            var at=t.absolutePos(new BlockPos(1,1,1));
            for (var p:List.of(a,b)) {
                p.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
                p.hasChangedDimension();
                t.assertTrue(BestiaryLedger.snapshot(p).isEmpty(),"fresh character");
            }
            var hit=level.damageSources().playerAttack(a);
            var other=level.damageSources().playerAttack(b);
            var mob=spawn(t,EntityType.ZOMBIE);
            mob.hurt(hit,10000);
            BestiaryLedger.drops(new LivingDropsEvent(mob,hit,new ArrayList<>(),true));
            t.assertTrue(BestiaryLedger.kills(a,"zombie")==1 && BestiaryLedger.snapshot(b).isEmpty(),"duplicate or shared normal kill");
            mob.discard();
            var fake=FakePlayerFactory.getMinecraft(level);
            for (var mode:List.of(GameType.CREATIVE,GameType.SPECTATOR,GameType.SURVIVAL)) {
                a.setGameMode(mode);
                mob=spawn(t,EntityType.ZOMBIE);
                mob.hurt(mode==GameType.SURVIVAL?level.damageSources().playerAttack(fake):hit,10000);
                mob.discard();
            }
            t.assertTrue(BestiaryLedger.kills(a,"zombie")==1 && BestiaryLedger.kills(fake,"zombie")==0,"invalid killer");
            mob=spawn(t,EntityType.WARDEN);
            mob.hurt(hit,12);
            mob.invulnerableTime=0;
            mob.hurt(other,10000);
            t.assertTrue(BestiaryLedger.kills(a,"warden")==1 && BestiaryLedger.kills(b,"warden")==1,"two contributors");
            mob.discard();
            mob=spawn(t,EntityType.WARDEN);
            mob.hurt(hit,12);
            ThreatLedger.resetEncounter(mob);
            mob.invulnerableTime=0;
            mob.hurt(other,10000);
            t.assertTrue(BestiaryLedger.kills(a,"warden")==1 && BestiaryLedger.kills(b,"warden")==2,"stale assist");
            mob.discard();
            var book=PlayerState.permanent(a).getCompound("bestiary");
            book.put("unknown_future_species",book.getCompound("zombie").copy());
            t.assertTrue(BestiaryLedger.snapshot(a).size()==2 && book.contains("unknown_future_species"),"future key leaked or erased");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="bestiary_cancel")
    public static void cancelledDeathCannotUnlock(GameTestHelper t) {
        var level=t.getLevel();
        try (var visitor=new Visitor(level,"BookCancel")) {
            var p=visitor.p;
            var at=t.absolutePos(new BlockPos(1,1,1));
            p.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
            p.hasChangedDimension();
            var hit=level.damageSources().playerAttack(p);
            for (var type:List.of(EntityType.ZOMBIE,EntityType.WARDEN)) {
                var victim=spawn(t,type);
                var id=Bestiary.of(victim).id();
                var before=BestiaryLedger.snapshot(p);
                int[] cancellations={0};
                Consumer<LivingDeathEvent> cancel=event->{
                    if (event.getEntity()!=victim) return;
                    cancellations[0]++;
                    event.setCanceled(true);
                    victim.setHealth(victim.getMaxHealth());
                };
                NeoForge.EVENT_BUS.addListener(LivingDeathEvent.class,cancel);
                try {
                    victim.hurt(hit,10000);
                    t.assertTrue(cancellations[0]==1 && victim.isAlive(),"death did not reach cancellation "+id);
                    t.assertTrue(BestiaryLedger.snapshot(p).equals(before)
                            && !PlayerState.permanent(p).getCompound("bestiary").contains(id),"cancelled death unlocked "+id);
                } finally { NeoForge.EVENT_BUS.unregister(cancel); }
                victim.invulnerableTime=0;
                victim.hurt(hit,10000);
                t.assertTrue(victim.isDeadOrDying() && BestiaryLedger.kills(p,id)==1,"confirmed retry not counted once "+id);
                victim.discard();
            }
        }
        t.succeed();
    }

    // Use the registered serverbound handler on one negotiated connection. Observe only real
    // clientbound snapshots after the normal ServerTickEvent.Post, never inspect or drain PENDING.
    @GameTest(template="empty",batch="bestiary_request")
    public static void burstCoalescesOnOneConnection(GameTestHelper t) {
        var visitor=new Visitor(t.getLevel(),"BookBurst");
        burstTick(t,visitor,0,new ArrayList<>());
    }

    private static void burstTick(GameTestHelper t,Visitor visitor,int tick,List<Integer> expected) {
        boolean continuing=false;
        try {
            var p=visitor.p;
            var connection=p.connection;
            var channel=(EmbeddedChannel)connection.getConnection().channel();
            channel.runPendingTasks();
            var replies=channel.outboundMessages().stream()
                    .filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(ClientboundCustomPayloadPacket.class::cast)
                    .map(ClientboundCustomPayloadPacket::payload)
                    .filter(BestiarySync.Snapshot.class::isInstance)
                    .map(BestiarySync.Snapshot.class::cast).toList();
            var tokens=replies.stream().map(BestiarySync.Snapshot::token).toList();
            t.assertTrue(tokens.equals(expected) && replies.stream().allMatch(r->r.entries().isEmpty()),
                    "burst tick "+tick+" expected "+expected+" got "+tokens);
            if (tick==15) {
                t.assertTrue(expected.size()==2 || expected.size()==3,"missing five-tick response windows");
                t.succeed();
                return;
            }
            if (tick<10) {
                int last=tick*512+512;
                for (int token=last-511;token<=last;token++) {
                    connection.handleCustomPayload(new ServerboundCustomPayloadPacket(new BestiarySync.Query(token)));
                }
                if (p.getServer().getTickCount()%5==0) expected.add(last);
                t.assertTrue(channel.isActive() && connection==p.connection,"request burst disconnected owner");
            } else if (p.getServer().getTickCount()%5==0 && expected.getLast()!=5120) {
                expected.add(5120);
            }
            t.runAfterDelay(1,()->burstTick(t,visitor,tick+1,expected));
            continuing=true;
        } finally {
            if (!continuing) visitor.close();
        }
    }
}
