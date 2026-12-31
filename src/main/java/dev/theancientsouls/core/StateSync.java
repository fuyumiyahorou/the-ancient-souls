package dev.theancientsouls.core;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = MOD_ID)
public final class StateSync {
    private static final Map<ServerPlayer, CompoundTag> SENT = new WeakHashMap<>();

    private record Snapshot(CompoundTag tag) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "state"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    /** Queued client work may run after a disconnect or listener replacement. */
    public static boolean current(net.neoforged.neoforge.network.handling.IPayloadContext context) {
        return context.listener().isAcceptingMessages() && context.connection().getPacketListener()==context.listener();
    }

    /** Only messages from the active play connection may act on a player's current inventory. */
    public static boolean owner(net.neoforged.neoforge.network.handling.IPayloadContext context, ServerPlayer player) {
        return current(context) && player.serverLevel().getServer().isSameThread() && player.connection==context.listener() && player.connection.player==player
                && !player.hasDisconnected() && !player.isRemoved() && !player.isChangingDimension()
                && player.serverLevel().getServer().getPlayerList().getPlayer(player.getUUID())==player;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playToClient(Snapshot.TYPE,
            ByteBufCodecs.COMPOUND_TAG.map(Snapshot::new, Snapshot::tag),
            (packet, context) -> {
                if (current(context)) PlayerState.receive(context.player(), packet.tag().copy());
            });
    }

    @SubscribeEvent
    public static void copyOnReturn(PlayerEvent.Clone event) {
        // Respawns reuse the entity id. A replacement client player needs a new owner snapshot even
        // when every displayed value, including the map identity, stayed the same.
        if (event.getOriginal() instanceof ServerPlayer old) SENT.remove(old);
        if (!event.isWasDeath()) PlayerState.vitals(event.getEntity()).merge(PlayerState.vitals(event.getOriginal()));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SENT.remove(player);
    }

    @SubscribeEvent
    public static void reset(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SENT.remove(player);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer) && p.tickCount % 5 == 0)
            send(p);
    }

    public static void send(ServerPlayer p) {
        // Reconcile includes legacy wound migration before projecting owner-visible fields.
        dev.theancientsouls.trauma.Trauma.reconcile(p);
        CompoundTag current = PlayerState.snapshot(p);
        current.putUUID("mapWorld", MapIdentity.id(p));
        if (!current.equals(SENT.get(p))) {
            PacketDistributor.sendToPlayer(p, new Snapshot(current));
            SENT.put(p, current);
        }
    }
}
