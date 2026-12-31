package dev.theancientsouls.adventure;

import dev.theancientsouls.delve.DelveBattle;
import dev.theancientsouls.events.EventBounty;
import dev.theancientsouls.events.EventBounty.Due;
import dev.theancientsouls.events.EventBounty.Rewards;
import dev.theancientsouls.events.EventBounty.Status;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.EventRules;
import dev.theancientsouls.expedition.SpireBattle;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One-way owner snapshots. No target selectors or requests, no saved state on the client. */
public final class AdventureSync {
    private AdventureSync() {}
    // Entity equality uses the numeric ID, which can survive a change of player instance.
    private static final Map<ServerPlayer,Snapshot> SENT=new IdentityHashMap<>();
    private record Received(Player owner,Snapshot snapshot) {}
    private static Received received;

    public record Snapshot(ResourceLocation dimension, Challenge challenge, Rewards rewards) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"adventure"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    private static Due read(FriendlyByteBuf buf) {
        int kind=buf.readUnsignedByte();
        if (kind>3) throw new IllegalArgumentException("Invalid event kind");
        return new Due(kind==0?null:EventKind.values()[kind-1],
                new EventRules.Reward(buf.readUtf(64),buf.readUnsignedByte()));
    }

    private static void write(FriendlyByteBuf buf,Due due) {
        buf.writeByte(due.kind()==null?0:due.kind().ordinal()+1);
        buf.writeUtf(due.reward().item(),64);
        buf.writeByte(due.reward().count());
    }

    static final StreamCodec<FriendlyByteBuf,Snapshot> CODEC=StreamCodec.of((buf,value)->{
        buf.writeResourceLocation(value.dimension);
        Challenge c=value.challenge;
        buf.writeByte(c.kind()).writeByte(c.floor()).writeByte(c.wing()).writeByte(c.mask())
                .writeByte(c.guards()).writeBoolean(c.locked());
        Rewards r=value.rewards;
        buf.writeByte(r.status().ordinal()).writeBoolean(r.loot()).writeBoolean(r.offer()!=null);
        if (r.offer()!=null) write(buf,r.offer());
        buf.writeByte(r.pending().size());
        for (var due:r.pending()) write(buf,due);
    },buf->{
        var dim=buf.readResourceLocation();
        var local=new Challenge(buf.readUnsignedByte(),buf.readUnsignedByte(),buf.readByte(),
                buf.readUnsignedByte(),buf.readUnsignedByte(),buf.readBoolean());
        int state=buf.readUnsignedByte();
        if (state>=Status.values().length) throw new IllegalArgumentException("Invalid event status");
        boolean loot=buf.readBoolean();
        Due offer=buf.readBoolean()?read(buf):null;
        int count=buf.readUnsignedByte();
        if (count>64) throw new IllegalArgumentException("Oversize event queue");
        var pending=new ArrayList<Due>(count);
        for(int i=0;i<count;i++) pending.add(read(buf));
        return new Snapshot(dim,local,new Rewards(Status.values()[state],loot,offer,pending));
    });

    public static void register(IEventBus bus) {
        bus.addListener(AdventureSync::network);
        NeoForge.EVENT_BUS.addListener(AdventureSync::tick);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e)->reset(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e)->reset(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone e)->{
            reset(e.getOriginal());
            reset(e.getEntity());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent e)->reset(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->SENT.clear());
    }

    private static void reset(Player p) {
        if (p instanceof ServerPlayer server) SENT.remove(server);
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(Snapshot.TYPE,CODEC,(message,ctx)->{
            if (!dev.theancientsouls.core.StateSync.current(ctx)) return;
            Player player=ctx.player();
            if (player.level().isClientSide() && player.level().dimension().location().equals(message.dimension))
                received=new Received(player,message);
        });
    }

    private static Snapshot empty(Player p) {
        return new Snapshot(p.level().dimension().location(),Challenge.NONE,Rewards.EMPTY);
    }

    public static Snapshot current(Player p) {
        if (p instanceof ServerPlayer owner) return local(owner);
        var value=received;
        return value!=null && value.owner==p && !p.isRemoved() && p.isAlive() && !p.isSpectator() && !p.isCreative()
                && value.snapshot.dimension.equals(p.level().dimension().location())?value.snapshot:empty(p);
    }

    static void clearClient() { received=null; }

    public static Snapshot local(ServerPlayer p) {
        if (!p.isAlive() || p.isRemoved() || p.isSpectator() || p.isCreative() || p instanceof FakePlayer
                || p.connection==null || p.hasDisconnected()
                || p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())!=p) return empty(p);
        Challenge chamber=SpireBattle.local(p);
        if (chamber.kind()==0) chamber=DelveBattle.local(p);
        return new Snapshot(p.level().dimension().location(),chamber,EventBounty.progress(p));
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer
                || p.tickCount%5!=0 || p.connection==null || p.hasDisconnected()
                || p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())!=p) return;
        var next=local(p);
        if (!next.equals(SENT.get(p))) {
            PacketDistributor.sendToPlayer(p,next);
            SENT.put(p,next);
        }
    }
}
