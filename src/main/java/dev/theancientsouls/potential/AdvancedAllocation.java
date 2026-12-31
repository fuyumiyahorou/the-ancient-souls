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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One material, six three-bit increments, one atomic ledger update. Never accept a partial allocation. */
public record AdvancedAllocation(int points, int plan, int slot, int count, int life, long revision)
        implements CustomPacketPayload {
    private static final Type<AdvancedAllocation> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "allocate_advanced_potential"));

    @Override public Type<AdvancedAllocation> type() { return TYPE; }

    public static Item material(int points) {
        return switch (points) {
            case 3 -> Potential.ESSENCE.get();
            case 6 -> Potential.CORE.get();
            default -> throw new IllegalArgumentException("Unknown allocation size " + points);
        };
    }

    public static int at(int plan, int part) { return (plan >>> (part * 3)) & 7; }

    public static int step(int plan, int part, int delta) {
        if (part < 0 || part >= Trauma.count() || delta != 1 && delta != -1) return plan;
        int next = at(plan, part) + delta;
        return next < 0 || next > 6 ? plan : plan + (delta << (part * 3));
    }

    public static int total(int plan) {
        int sum = 0;
        for (int i = 0; i < Trauma.count(); i++) sum += at(plan, i);
        return sum;
    }

    public static AdvancedAllocation capture(Player player, int points, int plan) {
        int slot = Potential.slot(player, material(points), 1);
        int count = slot < 0 ? 0 : player.getInventory().getItem(slot).getCount();
        return new AdvancedAllocation(points, plan, slot, count, PlayerState.vitals(player).getInt("care_life"),
                Potential.revision(player));
    }

    public boolean ready(Player player) {
        if (points != 3 && points != 6 || (plan >>> (3 * Trauma.count())) != 0 || total(plan) != points
                || !AllocationRequest.valid(slot) || !Potential.canSpend(player, points)) return false;
        var item = player.getInventory().getItem(slot);
        if (!item.is(material(points)) || count <= 0 || count > item.getMaxStackSize() || item.getCount() != count)
            return false;
        for (int i = 0; i < Trauma.count(); i++)
            if (Potential.permanent(player,i) + at(plan,i) > Potential.SAFE_PART) return false;
        return true;
    }

    public void send(Player player) {
        if (ready(player)) PacketDistributor.sendToServer(this);
    }

    public boolean handle(ServerPlayer player) {
        if (!AllocationRequest.current(player, slot, count, life, revision) || !ready(player)) return false;
        Trauma.reconcile(player);
        var inv = player.getInventory();
        inv.getItem(slot).shrink(1);
        inv.setChanged();
        player.getCooldowns().addCooldown(Potential.CRYSTAL.get(), 10);
        Potential.allocatePlan(player, plan);
        player.inventoryMenu.broadcastChanges();
        StateSync.send(player);
        return true;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, StreamCodec.composite(
                VAR_INT, AdvancedAllocation::points, VAR_INT, AdvancedAllocation::plan,
                VAR_INT, AdvancedAllocation::slot, VAR_INT, AdvancedAllocation::count,
                VAR_INT, AdvancedAllocation::life, VAR_LONG, AdvancedAllocation::revision,
                AdvancedAllocation::new), (request, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p)) request.handle(p);
        });
    }
}
