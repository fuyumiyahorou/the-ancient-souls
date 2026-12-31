package dev.theancientsouls.trauma;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Shared by the body panel and the held bandage. All payment happens on the server. */
public final class Care {
    public static final int BANDAGE_POINTS = 5;
    private static final int LEGACY_LIMIT = Math.max(BANDAGE_POINTS,
            Math.max(FieldMedicine.HERBAL_POINTS, FieldMedicine.FIXATION_POINTS));
    static final String TARGET = "treat_target";
    static final String LIFE = "care_life";

    private Care() {}

    // Vitals are synced only to their owner. Changing a wound or starting a course
    // invalidates old clicks for that part, without affecting a different limb.
    static int revision(CompoundTag state, int part) {
        return state.getInt("dressing_" + part);
    }

    static void invalidate(CompoundTag state, int part) {
        state.putInt("dressing_" + part, revision(state, part) + 1);
        // A pending held selection must fail once, not fall through to another wound.
        if (state.contains(TARGET) && state.getInt(TARGET) == part) state.putInt(TARGET, -1);
    }

    static boolean supplySlot(int slot) {
        return slot >= 0 && slot < Inventory.INVENTORY_SIZE || slot == Inventory.SLOT_OFFHAND;
    }

    /** Inventory indices, not menu slot numbers. Never search armor, crafting slots or nested bags. */
    public static int find(Player player) {
        var inventory = player.getInventory();
        if (bandage(player.getMainHandItem())) return inventory.selected;
        if (bandage(player.getOffhandItem())) return Inventory.SLOT_OFFHAND;
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++)
            if (bandage(inventory.getItem(slot))) return slot;
        return -1;
    }

    private static boolean bandage(ItemStack stack) {
        return MedicalSupplies.isBandage(stack) && MedicalSupplies.usesLeft(stack) > 0;
    }

    private static int rate(int total) { return Math.ceilDiv(total, 8); }

    private static int courseTotal(CompoundTag state, int part) {
        String totalKey = "care_total_" + part, stepKey = "care_step_" + part;
        if (!state.contains(totalKey, Tag.TAG_INT) || !state.contains(stepKey, Tag.TAG_INT)) return 0;
        int total = state.getInt(totalKey);
        return total > 0 && state.getInt(stepKey) == rate(total) ? total : 0;
    }

    /** A paid course belongs to the supply used, independent of a limb's current HP ceiling. */
    static int paid(CompoundTag state, int part) {
        String key = "care_" + part;
        if (!state.contains(key, Tag.TAG_INT)) return 0;
        int total = courseTotal(state, part);
        return Math.clamp(state.getInt(key), 0, total > 0 ? total : LEGACY_LIMIT);
    }

    static int step(CompoundTag state, int part) {
        return Math.min(paid(state, part), Math.max(1, rate(courseTotal(state, part))));
    }

    static void clear(CompoundTag state, int part) {
        state.remove("care_" + part);
        state.remove("care_total_" + part);
        state.remove("care_step_" + part);
    }

    /** The HUD only previews doses that could fit under the current ceiling. */
    public static int remaining(Player player, int part) {
        if (part < 0 || part >= Trauma.count()) return 0;
        return remaining(player, part, Trauma.max(player, part));
    }

    static int remaining(Player player, int part, float limit) {
        if (Trauma.hp(player, part) >= limit) return 0;
        return Math.min(paid(PlayerState.vitals(player), part), (int) limit);
    }

    public static boolean canTreat(Player player, int part) {
        if (part < 0 || part >= Trauma.count()) return false;
        float limit = Trauma.max(player, part);
        return Trauma.hp(player, part) < limit && remaining(player, part, limit) == 0;
    }

    private static boolean available(ServerPlayer player, Item supply) {
        return player.isAlive() && !player.isSpectator() && !player.hasDisconnected()
                && player.connection != null && player.connection.player == player && player.connection.isAcceptingMessages()
                && !player.isChangingDimension() && !player.isSleeping()
                && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty()
                && !player.getCooldowns().isOnCooldown(supply);
    }

    /** Recheck both the wound and the exact source. A stale request must never spend a different roll. */
    public static boolean apply(ServerPlayer player, int part, int slot) {
        if (!supplySlot(slot)) return false;
        var stack = player.getInventory().getItem(slot);
        if (!bandage(stack)) return false;
        Trauma.reconcile(player);
        return apply(player, part, slot, stack.getItem());
    }

    private static boolean treats(Player player, int part, Item supply) {
        return canTreat(player, part) && (supply == FieldMedicine.SPLINT.get()
                ? part >= 2 && Trauma.hp(player, part) <= 0
                : MedicalSupplies.isBandage(supply));
    }

    static boolean ready(ServerPlayer player, int part, int slot, Item supply, boolean using) {
        return supplySlot(slot) && available(player, supply) && player.isUsingItem() == using
                && treats(player, part, supply) && Trauma.hp(player, 0) > 0 && Trauma.hp(player, 1) > 0
                && player.getInventory().getItem(slot).is(supply)
                && MedicalSupplies.usesLeft(player.getInventory().getItem(slot)) > 0;
    }

    private static boolean apply(ServerPlayer player, int part, int slot, Item supply) {
        return pay(player, part, slot, supply, false);
    }

    static boolean pay(ServerPlayer player, int part, int slot, Item supply, boolean using) {
        if (!ready(player, part, slot, supply, using)) return false;
        var inventory = player.getInventory();
        var bandage = inventory.getItem(slot);
        if (bandage.isEmpty() || !bandage.is(supply)) return false;

        int total = MedicalSupplies.points(supply, Trauma.max(player, part));
        if (total <= 0) return false;
        var state = PlayerState.vitals(player);
        state.remove(TARGET);
        boolean splint = supply == FieldMedicine.SPLINT.get();
        if (splint) Trauma.setLimb(player, part);
        else invalidate(state, part);
        state.putInt("care_" + part, total);
        state.putInt("care_total_" + part, total);
        state.putInt("care_step_" + part, rate(total));
        MedicalSupplies.spend(player, bandage);
        inventory.setChanged();
        Milestone.TREAT.mark(player);
        player.displayClientMessage(Trauma.message(splint ? "fixed" : "started", name(part)), true);
        return true;
    }

    static void use(ServerPlayer player, InteractionHand hand) {
        if (BandageCharge.active(player)) return;
        Trauma.reconcile(player);
        var state = PlayerState.vitals(player);
        var supply = player.getItemInHand(hand).getItem();
        if (player.isShiftKeyDown()) {
            if (!available(player, supply) || player.isUsingItem()) return;
            int last = state.contains(TARGET) ? state.getInt(TARGET) : -1;
            if (last < 0 || last >= Trauma.count()) last = -1;
            for (int n = 1; n <= Trauma.count(); n++) {
                int part = (last + n) % Trauma.count();
                if (!treats(player, part, supply)) continue;
                state.putInt(TARGET, part);
                player.displayClientMessage(Trauma.message("selected", name(part),
                        Component.keybind("key.sneak"), Component.keybind("key.use")), true);
                return;
            }
        } else {
            int part = state.contains(TARGET) ? state.getInt(TARGET) : firstWound(player, supply);
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
            if (MedicalSupplies.isBandage(supply)) {
                if (ready(player, part, slot, supply, false)) {
                    BandageCharge.hold(player, hand, CareRequest.capture(player, part, slot));
                    return;
                }
            } else if (apply(player, part, slot, supply)) return;
            if (treats(player, part, supply)) return; // Blocked interaction. Keep the selected wound for a retry.
        }
        // Never redirect a stale explicit selection to a different wound on this click.
        state.remove(TARGET);
        player.displayClientMessage(Trauma.message(supply == FieldMedicine.SPLINT.get() ? "no_fracture" : "none"), true);
    }

    private static int firstWound(ServerPlayer player, Item supply) {
        if (supply != FieldMedicine.SPLINT.get()) return Trauma.priority(player, true);
        for (int i = 2; i < Trauma.count(); i++) if (treats(player, i, supply)) return i;
        return -1;
    }

    static Component name(int part) {
        return Component.translatable("hud.the_ancient_souls.part." + part);
    }
}
