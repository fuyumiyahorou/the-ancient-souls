package dev.theancientsouls.potential;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_LONG;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.core.StateSync;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Quote a crystal stack or a reserved meal credit against the same life and ledger version. */
public record AllocationRequest(int part, int slot, int count, int life, long revision, int cost) implements CustomPacketPayload {
    private static final Type<AllocationRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "allocate_potential"));

    @Override public Type<AllocationRequest> type() { return TYPE; }

    static boolean valid(int slot) {
        return slot >= 0 && slot < Inventory.INVENTORY_SIZE || slot == Inventory.SLOT_OFFHAND;
    }

    public static AllocationRequest capture(Player player, int part, int slot) {
        if (slot==Potential.MEAL_SLOT) return new AllocationRequest(part,slot,Potential.mealPoints(player),
                PlayerState.vitals(player).getInt("care_life"),Potential.revision(player),0);
        int count = valid(slot) ? player.getInventory().getItem(slot).getCount() : 0;
        return new AllocationRequest(part, slot, count, PlayerState.vitals(player).getInt("care_life"),
                Potential.revision(player),Potential.cost(player));
    }

    public static void send(Player player, int part, int slot) {
        if ((valid(slot) || slot==Potential.MEAL_SLOT) && Potential.canAllocate(player, part))
            PacketDistributor.sendToServer(capture(player, part, slot));
    }

    static boolean current(ServerPlayer player, int slot, int count, int life, long revision) {
        return valid(slot) && count>0 && currentLife(player,life,revision);
    }

    private static boolean currentLife(ServerPlayer player,int life,long revision) {
        var server = player.serverLevel().getServer();
        return server.isSameThread()
                && player.connection != null && player.connection.player == player && player.connection.isAcceptingMessages()
                && !player.hasDisconnected() && !player.isChangingDimension() && !player.isRemoved()
                && server.getPlayerList().getPlayer(player.getUUID()) == player
                && PlayerState.vitals(player).getInt("care_life") == life && revision == Potential.revision(player);
    }

    public boolean handle(ServerPlayer player) {
        if (!currentLife(player,life,revision) || part < 0 || part >= Trauma.count()
                || !Potential.canAllocate(player,part)) return false;
        var inv = player.getInventory();
        if (Potential.mealPoints(player)>0) {
            if (slot!=Potential.MEAL_SLOT || cost!=0 || count!=Potential.mealPoints(player)) return false;
            Trauma.reconcile(player);
        } else {
            if (!valid(slot) || cost<1 || cost>count || cost!=Potential.cost(player)) return false;
            var crystal=inv.getItem(slot);
            if (!crystal.is(Potential.CRYSTAL.get()) || crystal.getCount()!=count || count>crystal.getMaxStackSize()) return false;
            Trauma.reconcile(player);
            crystal.shrink(cost);
            inv.setChanged();
        }
        player.getCooldowns().addCooldown(Potential.CRYSTAL.get(), 10);
        Potential.allocate(player, part);
        player.inventoryMenu.broadcastChanges();
        StateSync.send(player);
        return true;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        AdvancedAllocation.register(event);
        event.registrar("2").playToServer(TYPE, StreamCodec.composite(
                VAR_INT, AllocationRequest::part, VAR_INT, AllocationRequest::slot, VAR_INT, AllocationRequest::count,
                VAR_INT, AllocationRequest::life, VAR_LONG, AllocationRequest::revision,
                VAR_INT, AllocationRequest::cost, AllocationRequest::new),
                (request, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p)) request.handle(p);
                });
    }
}
