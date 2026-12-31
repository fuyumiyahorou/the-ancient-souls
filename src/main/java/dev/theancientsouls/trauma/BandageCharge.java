package dev.theancientsouls.trauma;

import dev.theancientsouls.core.StateSync;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A hold is transient. Only a completed course is ever written to player data. */
@EventBusSubscriber(modid = MOD_ID)
public final class BandageCharge {
    static final int TICKS = 32;
    private static final Map<ServerPlayer, BandageCharge> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerPlayer, Integer> LAST = new WeakHashMap<>();
    private final CareRequest quote;
    private final ItemStack source;
    private final InteractionHand hand;
    private final int selected;
    private final int started;
    private int ticks;

    private BandageCharge(ServerPlayer p, CareRequest quote, InteractionHand hand) {
        this.quote = quote;
        this.source = p.getInventory().getItem(quote.slot());
        this.hand = hand;
        this.selected = p.getInventory().selected;
        this.started = p.tickCount;
    }

    static boolean active(ServerPlayer p) { return ACTIVE.containsKey(p); }

    private boolean current(ServerPlayer p) {
        return p.getInventory().selected == selected && p.getInventory().getItem(quote.slot()) == source
                && (hand == null || p.getUsedItemHand() == hand && p.getItemInHand(hand) == source)
                && Care.ready(p, quote.part(), quote.slot(), quote.supply().item(), hand != null)
                && quote.valid(p);
    }

    private void start(ServerPlayer p) {
        ACTIVE.put(p, this);
        p.displayClientMessage(Trauma.message("charging", Care.name(quote.part())), true);
    }

    static void hold(ServerPlayer p, InteractionHand hand, CareRequest quote) {
        if (ACTIVE.containsKey(p)) return;
        var charge = new BandageCharge(p, quote, hand);
        p.startUsingItem(hand);
        if (p.isUsingItem() && p.getUseItem() == charge.source) charge.start(p);
    }

    static void progress(ServerPlayer p, ItemStack stack) {
        var charge = ACTIVE.get(p);
        if (charge == null || charge.hand == null || charge.source != stack || !charge.current(p)
                || p.getUseItemRemainingTicks() != TICKS - charge.ticks) {
            release(p);
            p.stopUsingItem();
        } else charge.ticks++;
    }

    static void release(ServerPlayer p) {
        var charge = ACTIVE.get(p);
        if (charge != null && charge.hand != null) ACTIVE.remove(p);
    }

    static void finish(ServerPlayer p, ItemStack stack) {
        var charge = ACTIVE.get(p);
        if (charge == null || charge.hand == null || charge.source != stack) return;
        ACTIVE.remove(p);
        if (p.getUseItemRemainingTicks() <= 0 && charge.ticks >= TICKS && charge.current(p))
            Care.pay(p, charge.quote.part(), charge.quote.slot(), charge.quote.supply().item(), true);
    }

    static void panel(ServerPlayer p, CareRequest quote) {
        var active = ACTIVE.get(p);
        if (quote.slot() == -1) {
            if (active != null && active.hand == null && active.quote.serial() == quote.serial()) ACTIVE.remove(p);
            return;
        }
        // A replay cannot resume a released, rejected or interrupted hold. Serial zero is
        // reserved for server-local calls and rejected by the network handler.
        if (quote.serial() != 0) {
            Integer last = LAST.get(p);
            if (last != null && quote.serial() - last <= 0) return;
            LAST.put(p, quote.serial());
        }
        if (active != null) {
            if (quote.serial() != active.quote.serial()) quote.end(p);
            return;
        }
        if (!quote.valid(p) || !Care.ready(p, quote.part(), quote.slot(), quote.supply().item(), false)) {
            quote.end(p);
            return;
        }
        new BandageCharge(p, quote, null).start(p);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var charge = ACTIVE.get(p);
        if (charge == null) return;
        if (charge.hand != null) {
            if (!p.isUsingItem() || p.getUseItem() != charge.source) ACTIVE.remove(p);
            return;
        }
        if (!charge.current(p)) {
            ACTIVE.remove(p);
            charge.quote.end(p);
            return;
        }
        if (p.tickCount - charge.started < TICKS) return;
        ACTIVE.remove(p);
        if (charge.quote.apply(p)) {
            p.inventoryMenu.broadcastChanges();
            StateSync.send(p);
        }
        charge.quote.end(p);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            ACTIVE.remove(p);
            LAST.remove(p);
        }
    }
}
