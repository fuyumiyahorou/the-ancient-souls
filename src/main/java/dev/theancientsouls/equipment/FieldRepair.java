package dev.theancientsouls.equipment;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** One field patch restores one part. All validation and reassembly precede payment. */
public final class FieldRepair {
    // Only suppress duplicate uses of the exact output stack within one server tick.
    private static final Map<ItemStack, Long> REPAIRED = new WeakHashMap<>();

    private FieldRepair() {}

    /** The index is the stored slot, or zero for a detached part. The result is an independent stack. */
    public record Preview(ItemStack result, int index, int limit, int max) {}

    private static boolean supply(ItemStack patch) {
        return !patch.isEmpty() && patch.getCount() <= patch.getMaxStackSize()
            && ItemStack.isSameItemSameComponents(patch, Equipment.FIELD_PATCH.toStack());
    }

    private static boolean supported(ItemStack held) {
        return Equipment.isEquipment(held) || Equipment.isHead(held) || FittingWear.detached(held);
    }

    /** No player, inventory mutation or timing checks. A null preview cannot be committed. */
    @Nullable
    public static Preview preview(ItemStack held, ItemStack patch) {
        if (!supply(patch) || held.getCount() != 1 || !supported(held)) return null;
        return plan(held);
    }

    @Nullable
    private static Preview plan(ItemStack held) {
        boolean assembled = Equipment.isEquipment(held);
        List<ItemStack> parts = assembled ? Equipment.parts(held) : List.of(held.copy());
        if (parts.isEmpty() || assembled && !Equipment.isHead(parts.getFirst())) return null;
        // withParts normalises counts to one. Reject malformed stacks before it could discard extras.
        for (ItemStack part : parts) if (part.getCount() != 1) return null;
        // Persistent order is head, grip/frame, tie/lining, then guard or second axe blade.
        // Restore a snapped load-bearing grip before topping up a still usable blade.
        int first = assembled && !Equipment.inactive(parts.getFirst())
            && Equipment.brokenGrip(held, held.get(Equipment.PARTS.get())) ? 1 : 0;
        for (int index = first; index < parts.size(); index++) {
            var part = parts.get(index);
            if (!part.isDamageableItem()) continue;
            int max = part.getMaxDamage();
            int limit = max / 5;
            if (limit == 0 || max - part.getDamageValue() >= limit) continue;
            part.setDamageValue(max - limit);
            var result = assembled ? Equipment.withParts(held, parts) : part;
            return result.isEmpty() ? null : new Preview(result, index, limit, max);
        }
        return null;
    }

    public static void patch(PlayerInteractEvent.RightClickItem event) {
        var user = event.getEntity();
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND || !user.isShiftKeyDown()) return;
        var patch = user.getOffhandItem();
        var held = user.getMainHandItem();
        if (!patch.is(Equipment.FIELD_PATCH.get()) || !supported(held)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (!(user instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()
                || held.getCount() != 1 || !supply(patch)) return;
        long tick = player.level().getGameTime();
        Long previous = REPAIRED.get(held);
        if (previous != null && previous == tick) return;
        Preview repair = plan(held);
        if (repair == null) {
            player.displayClientMessage(Component.translatable("patch.the_ancient_souls.limit"), true);
            return;
        }
        var result = repair.result();
        player.setItemInHand(InteractionHand.MAIN_HAND, result);
        REPAIRED.put(result, tick);
        patch.consume(1, player);
        player.getInventory().setChanged();
        player.displayClientMessage(Component.translatable("patch.the_ancient_souls.repaired",
            EquipmentTemplate.partName(held, repair.index()), repair.limit(), repair.max()), true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, .7f, 1.2f);
    }
}
