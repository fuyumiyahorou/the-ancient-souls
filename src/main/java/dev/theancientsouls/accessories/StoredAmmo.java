package dev.theancientsouls.accessories;

import dev.theancientsouls.core.StateSync;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the equipped arrow is mirrored to the owner. Storage and all debits stay on the server. */
@EventBusSubscriber(modid=MOD_ID)
public final class StoredAmmo {
    private StoredAmmo() {}

    record Hint(ItemStack stack) implements CustomPacketPayload {
        static final Type<Hint> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"stored_arrow"));
        @Override public Type<Hint> type() { return TYPE; }
    }
    private record Sent(Object revision, ItemStack stack) {}
    private static final Map<Player,ItemStack> CLIENT = new WeakHashMap<>();
    private static final Map<ServerPlayer,Sent> SENT = new WeakHashMap<>();
    // ItemStack uses identity equality. A superseded reference must still fail validation,
    // never fall through as an ordinary loose arrow. Let abandoned nock previews be collected.
    private static final Set<ItemStack> QUOTED = Collections.newSetFromMap(new WeakHashMap<>());

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Hint.TYPE, StreamCodec.composite(
                ItemStack.OPTIONAL_STREAM_CODEC, Hint::stack, Hint::new), (packet, context) -> {
            if (StateSync.current(context)) CLIENT.put(context.player(), packet.stack());
        });
    }

    /** Reached only after vanilla checked both hands and all inventory slots. */
    public static ItemStack fallback(Player player, ItemStack weapon, ItemStack original) {
        if (!(weapon.getItem() instanceof ProjectileWeaponItem ranged)
                || !(ranged instanceof BowItem || ranged instanceof CrossbowItem)
                || !player.isAlive() || player.isSpectator()) return original;
        var permitted = ranged.getAllSupportedProjectiles(weapon);
        if (player instanceof ServerPlayer owner) {
            var arrow = StoredProjectiles.find(owner, permitted);
            if (arrow.isEmpty()) return original;
            QUOTED.add(arrow);
            return arrow;
        }
        var arrow = CLIENT.getOrDefault(player, ItemStack.EMPTY);
        return !arrow.isEmpty() && permitted.test(arrow) ? arrow.copy() : original;
    }

    public static boolean quoted(ItemStack ammo) {
        return QUOTED.contains(ammo);
    }

    public static boolean consume(ServerPlayer player, ItemStack quoted, int count) {
        if (!StoredProjectiles.consume(player, quoted, count)) return false;
        if (count > 0) sync(player);
        return true;
    }

    private static void sync(ServerPlayer player) {
        if (player instanceof FakePlayer || !BeltUse.online(player)) return;
        Object revision = StoredProjectiles.revision(player);
        var previous = SENT.get(player);
        if (previous != null && previous.revision == revision) return;
        var stack = StoredProjectiles.preview(player);
        if (previous == null || !ItemStack.matches(previous.stack, stack))
            PacketDistributor.sendToPlayer(player, new Hint(stack));
        SENT.put(player, new Sent(revision, stack));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SENT.remove(player);
    }

    @SubscribeEvent
    public static void transfer(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SENT.remove(player);
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) SENT.remove(player);
    }
}
