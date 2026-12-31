package dev.theancientsouls.trauma;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.core.StateSync;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** The sender always treats themselves. Versions only reject stale confirmations. */
public record CareRequest(int part, int slot, Supply supply, int life, int revision, int serial) implements CustomPacketPayload {
    public record Supply(Item item, int count, int damage, int uses) {
        private static final StreamCodec<RegistryFriendlyByteBuf, Supply> CODEC = StreamCodec.composite(
                ByteBufCodecs.registry(Registries.ITEM), Supply::item, VAR_INT, Supply::count,
                VAR_INT, Supply::damage, VAR_INT, Supply::uses, Supply::new);

        private boolean matches(ItemStack stack) {
            return count > 0 && uses > 0 && stack.is(item) && MedicalSupplies.isBandage(stack)
                    && stack.getCount() == count && stack.getDamageValue() == damage
                    && MedicalSupplies.usesLeft(stack) == uses;
        }
    }

    public int count() { return supply.count(); }

    // Count-only packets cannot identify a roll. Keep the original cancellation constructor.
    public CareRequest(int part, int slot, int count, int life, int revision, int serial) {
        this(part, slot, new Supply(Items.AIR, count, 0, 0), life, revision, serial);
    }

    CareRequest(int part, int slot, int count, int life, int revision) {
        this(part, slot, count, life, revision, 0);
    }

    // An interrupted older hold can arrive after the user has already pressed again.
    private record End(int serial) implements CustomPacketPayload {
        static final Type<End> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "bandage_end"));
        @Override public Type<End> type() { return TYPE; }
    }

    void end(ServerPlayer p) {
        if (serial != 0 && p.connection != null && p.connection.isAcceptingMessages())
            PacketDistributor.sendToPlayer(p, new End(serial));
    }

    private static final Type<CareRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "bandage"));

    @Override public Type<CareRequest> type() { return TYPE; }

    static CareRequest capture(Player p, int part, int slot) {
        var state = PlayerState.vitals(p);
        var stack = Care.supplySlot(slot) ? p.getInventory().getItem(slot) : ItemStack.EMPTY;
        var supply = new Supply(stack.getItem(), stack.getCount(), stack.getDamageValue(), MedicalSupplies.usesLeft(stack));
        return new CareRequest(part, slot, supply,
                state.getInt(Care.LIFE), Care.revision(state, part), 0);
    }

    public static void send(Player player, int part, int slot) {
        BandageInput.begin(capture(player, part, slot));
    }

    boolean valid(ServerPlayer p) {
        if (!Care.supplySlot(slot) || part < 0 || part >= Trauma.count()
                || !supply.matches(p.getInventory().getItem(slot))
                || p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID()) != p) return false;
        Trauma.reconcile(p);
        var state = PlayerState.vitals(p);
        return state.getInt(Care.LIFE) == life && Care.revision(state, part) == revision;
    }

    boolean apply(ServerPlayer p) {
        return valid(p) && Care.apply(p, part, slot);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("4").playToClient(End.TYPE, VAR_INT.map(End::new, End::serial), (reply, ctx) -> {
            if (StateSync.current(ctx)) BandageInput.end(reply.serial);
        });
        event.registrar("4").playToServer(TYPE, StreamCodec.composite(
                VAR_INT, CareRequest::part, VAR_INT, CareRequest::slot, Supply.CODEC, CareRequest::supply,
                VAR_INT, CareRequest::life, VAR_INT, CareRequest::revision, VAR_INT, CareRequest::serial,
                CareRequest::new), (request, ctx) -> {
            if (request.serial() != 0 && ctx.player() instanceof ServerPlayer p && StateSync.owner(ctx,p))
                BandageCharge.panel(p, request);
        });
    }
}
