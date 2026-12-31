package dev.theancientsouls.trauma;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Shared by the item tooltips, the body panel and server-side settlement. */
public final class MedicalSupplies {
    static final int SPLINT_BASE = 2, SPLINT_PERCENT = 10;
    private record Dose(int base, int percent) {}
    private static final Dose BASIC = new Dose(4, 10), HERBAL = new Dose(7, 15),
            ADVANCED = new Dose(9, 20), EMERGENCY = new Dose(12, 30),
            SPLINT = new Dose(SPLINT_BASE, SPLINT_PERCENT);

    private MedicalSupplies() {}

    private static Dose dose(Item item) {
        if (item == Trauma.BANDAGE.get()) return BASIC;
        if (item == FieldMedicine.DRESSING.get()) return HERBAL;
        if (item == FieldMedicine.ADVANCED_BANDAGE.get()) return ADVANCED;
        if (item == FieldMedicine.EMERGENCY_BANDAGE.get()) return EMERGENCY;
        if (item == FieldMedicine.SPLINT.get()) return SPLINT;
        return null;
    }

    public static boolean isBandage(Item item) {
        Dose d = dose(item);
        return d != null && d != SPLINT;
    }

    public static boolean isBandage(ItemStack stack) {
        return !stack.isEmpty() && isBandage(stack.getItem());
    }

    public static int points(Item item, float partMax) {
        Dose d = dose(item);
        if (d == null || !(partMax > 0) || !Float.isFinite(partMax)) return 0;
        return Math.clamp(Math.round(d.base + (double) partMax * d.percent / 100), 0, Integer.MAX_VALUE);
    }

    // Old saves may contain stacks of 2..16 dressings, splints or patches, including
    // nested storage with strict NBT round trips. Do not mutate anything during decode.
    static int stackLimit(ItemStack stack, int normal) {
        int count = stack.getCount();
        return count > 1 && count <= 16 && stack.getDamageValue() == 0 && stack.getMaxDamage() == 3
                ? count : normal;
    }

    public static int usesLeft(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        if (stack.is(Trauma.BANDAGE.get())) return stack.getCount();
        if (!isBandage(stack) && !stack.is(FieldMedicine.SPLINT.get()) && !stack.is(FieldMedicine.PAIN_PATCH.get())) return 0;
        return Math.max(0, stack.getMaxDamage() - stack.getDamageValue()) * stack.getCount();
    }

    /** Spend exactly once at success. Never damage a stack of items as a unit. */
    static void spend(ServerPlayer player, ItemStack stack) {
        if (player.hasInfiniteMaterials() || stack.isEmpty()) return;
        if (stack.is(Trauma.BANDAGE.get())) {
            stack.shrink(1);
            return;
        }
        // Consolidate an old stack into a single pack with all remaining uses on its first
        // successful use. This needs no spare inventory slot and cannot overflow a belt.
        int uses = usesLeft(stack);
        if (stack.getCount() > 1) {
            stack.setCount(1);
            stack.set(DataComponents.MAX_DAMAGE, uses);
            stack.setDamageValue(0);
        }
        if (uses <= 1) stack.shrink(1);
        else stack.setDamageValue(stack.getDamageValue() + 1);
        player.getInventory().setChanged();
    }

    static void tooltip(ItemStack stack, List<Component> lines) {
        var d = dose(stack.getItem());
        if (d == null) return;
        lines.add(Trauma.message("use", Component.keybind("key.sneak"), Component.keybind("key.use"))
                .copy().withStyle(ChatFormatting.GRAY));
        lines.add(Trauma.message("formula", d.base, d.percent).copy().withStyle(ChatFormatting.AQUA));
        lines.add(Trauma.message("course").copy().withStyle(ChatFormatting.DARK_GRAY));
        if (d != BASIC) usesTooltip(stack, lines);
    }

    static void usesTooltip(ItemStack stack, List<Component> lines) {
        lines.add(Trauma.message("uses", usesLeft(stack), stack.getMaxDamage() * stack.getCount())
                .copy().withStyle(ChatFormatting.GOLD));
    }
}
