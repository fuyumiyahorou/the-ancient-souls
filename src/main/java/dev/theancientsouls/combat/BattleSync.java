package dev.theancientsouls.combat;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** Private server-to-owner snapshots. Expiries are relative to the player's tick, never wall time. */
@EventBusSubscriber(modid=MOD_ID)
public final class BattleSync {
    private BattleSync() {}
    enum Timer {
        BROKEN("broken",24), TIRED("tired",16), PARRY("parry",20), HEAVY("heavy",20), DODGE("dodge",14),
        RELIEF("pain",400,"pain_relief"), PAIN("pain",1200,"pain_cooldown"),
        RIME("charm",160,"ready_rime_charm"), PYRE("charm",240,"ready_pyre_charm"),
        CHIME("charm",200,"ready_chime_charm"), SPIRE("charm",240,"ready_spire_charm"),
        VAULT("charm",400,"delve_vault"), BRACE("lining",160,"delve_brace"),
        KINDLE("grip",120,"delve_kindle"), DRIVE("shaft",160,MOD_ID+":rime_drive_ready"),
        CURRENT("lining",240,"realm_current"), QUENCH("shaft",320,"realm_quench"),
        ANCHOR("anchor",2400,"realm_anchor"), DETOX("ring",1200,"antidote_ring_ready");

        final String icon, key;
        final int duration;
        Timer(String icon,int duration) { this(icon,duration,null); }
        Timer(String icon,int duration,String key) { this.icon=icon; this.duration=duration; this.key=key; }
    }
    static final Timer[] TIMERS=Timer.values();
    private static final BattleSight.Move[] MOVES=BattleSight.Move.values();
    private static final Map<ServerPlayer,Session> SESSIONS=new com.google.common.collect.MapMaker().weakKeys().makeMap();
    static BiConsumer<Player,Snapshot> receiver;
    static final int LIFE=60;

    record Snapshot(ResourceLocation dimension,int owner,BattleSight sight,int dodgeDuration,int[] ticks)
            implements CustomPacketPayload {
        static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"battle_hud"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    static final StreamCodec<ByteBuf,Snapshot> CODEC=StreamCodec.of((buf,s)->{
        ResourceLocation.STREAM_CODEC.encode(buf,s.dimension);
        VAR_INT.encode(buf,s.owner);
        var focus=s.sight;
        VAR_INT.encode(buf,focus.subject());
        if (focus.subject()!=0) {
            buf.writeByte(focus.affixes()).writeByte(focus.stars()).writeByte(focus.phase())
                    .writeByte(focus.move().ordinal()).writeByte(focus.left()).writeByte(focus.total());
        }
        int mask=0;
        for (int i=0;i<TIMERS.length;i++) {
            int duration=TIMERS[i]==Timer.DODGE ? s.dodgeDuration : TIMERS[i].duration;
            if (s.ticks[i]>0 && s.ticks[i]<=duration && duration<=TIMERS[i].duration) mask|=1<<i;
        }
        VAR_INT.encode(buf,mask);
        for (int i=0;i<TIMERS.length;i++) if ((mask&(1<<i))!=0) VAR_INT.encode(buf,s.ticks[i]);
        if ((mask&(1<<Timer.DODGE.ordinal()))!=0) buf.writeByte(s.dodgeDuration);
    },buf->{
        var dimension=ResourceLocation.STREAM_CODEC.decode(buf);
        int owner=VAR_INT.decode(buf), id=VAR_INT.decode(buf);
        var focus=BattleSight.NONE;
        if (id!=0) {
            int flags=buf.readUnsignedByte(), stars=buf.readUnsignedByte(), phase=buf.readUnsignedByte(),
                    move=buf.readUnsignedByte(), left=buf.readUnsignedByte(), total=buf.readUnsignedByte();
            if (flags>31 || stars>5 || phase>2 || move>=MOVES.length || left>total || total>100)
                throw new DecoderException("Invalid battle observation");
            focus=new BattleSight(id,flags,stars,phase,MOVES[move],left,total);
        }
        int mask=VAR_INT.decode(buf);
        if (mask>>>TIMERS.length!=0) throw new DecoderException("Invalid feedback mask");
        var ticks=new int[TIMERS.length];
        for (int i=0;i<TIMERS.length;i++) if ((mask&(1<<i))!=0) {
            int tick=VAR_INT.decode(buf);
            if (tick<1 || tick>TIMERS[i].duration) throw new DecoderException("Invalid timer");
            ticks[i]=tick;
        }
        int duration=ticks[Timer.DODGE.ordinal()]>0 ? buf.readUnsignedByte() : 0;
        if (duration>Timer.DODGE.duration || duration<ticks[Timer.DODGE.ordinal()]) throw new DecoderException("Invalid dodge");
        return new Snapshot(dimension,owner,focus,duration,ticks);
    });

    public static void register(IEventBus bus) { bus.addListener(BattleSync::network); }

    private static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Snapshot.TYPE,CODEC,(s,ctx)->{
            if (!dev.theancientsouls.core.StateSync.current(ctx)) return;
            var p=ctx.player();
            if (receiver!=null && p.getId()==s.owner && p.level().dimension().location().equals(s.dimension))
                receiver.accept(p,s);
        });
    }

    static void readTimers(ServerPlayer p,int[] ticks) {
        var permanent=PlayerState.permanent(p);
        var vitals=PlayerState.vitals(p);
        long now=p.serverLevel().getGameTime();
        for (var timer:TIMERS) {
            if (timer.key==null) {
                ticks[timer.ordinal()]=Combat.cooldown(p,timer);
                continue;
            }
            var state=timer==Timer.RELIEF || timer==Timer.PAIN ? vitals : permanent;
            long clock=timer==Timer.DETOX ? p.serverLevel().getServer().overworld().getGameTime() : now;
            long left=state.getLong(timer.key)-clock;
            ticks[timer.ordinal()]=left>0 && left<=timer.duration ? (int)left : 0;
        }
    }

    private static final class Session {
        final int[] ticks=new int[TIMERS.length];
        Snapshot last;
        int sentAt;

        Snapshot update(ServerPlayer p) {
            if (last!=null && !last.dimension.equals(p.level().dimension().location())) last=null;
            readTimers(p,ticks);
            int age=p.tickCount-sentAt;
            boolean active=false, changed=false;
            for (int i=0;i<ticks.length;i++) {
                active|=ticks[i]>0;
                changed|=ticks[i]!=(last==null ? 0 : Math.max(0,last.ticks[i]-age));
            }
            // Stagger observations; never replay a stale subject on an independent timer change.
            if (!changed && ((p.tickCount+p.getId())&3)!=0) return null;
            var sight=BattleSight.observe(p);
            if (sight.subject()==0 && !active && !changed && (last==null || last.sight.subject()==0)) {
                last=null;
                return null;
            }
            if (!changed && last!=null && age<(sight.subject()==0 ? 40 : 12)) {
                var old=last.sight;
                if (sight.subject()==old.subject() && sight.move()==old.move() && sight.phase()==old.phase()
                        && sight.affixes()==old.affixes() && sight.stars()==old.stars()
                        && sight.total()==old.total() && sight.left()==Math.max(0,old.left()-age)) return null;
            }
            sentAt=p.tickCount;
            return last=new Snapshot(p.level().dimension().location(),p.getId(),sight,Combat.dodgeDuration(p),ticks.clone());
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.connection==null) return;
        if (!p.isAlive() || p.isSpectator() || p.isRemoved()) {
            SESSIONS.remove(p);
            return;
        }
        if (!p.connection.hasChannel(Snapshot.TYPE)) return;
        var next=SESSIONS.computeIfAbsent(p,k->new Session()).update(p);
        if (next!=null) PacketDistributor.sendToPlayer(p,next);
    }

    private static void release(Player body) {
        if (body instanceof ServerPlayer p) {
            Combat.forget(p);
            SESSIONS.remove(p);
        }
    }
    @SubscribeEvent public static void clonePlayer(PlayerEvent.Clone e) { release(e.getOriginal()); }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) { release(e.getEntity()); }
    @SubscribeEvent public static void change(PlayerEvent.PlayerChangedDimensionEvent e) { SESSIONS.remove(e.getEntity()); }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && Equipment.broken(p.getMainHandItem())) Combat.broken(p);
    }

    private static void use(PlayerInteractEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !Equipment.broken(e.getItemStack())) return;
        if (e instanceof PlayerInteractEvent.LeftClickBlock || !Equipment.canSwap(p,e.getItemStack())) Combat.broken(p);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void mine(PlayerInteractEvent.LeftClickBlock e) { use(e); }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract e) { use(e); }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void air(PlayerInteractEvent.RightClickItem e) { use(e); }
}
