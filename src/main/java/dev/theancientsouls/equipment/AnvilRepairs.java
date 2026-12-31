package dev.theancientsouls.equipment;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Repair quotes are computed from copies of the two input slots. Taking the output pays for one quote. */
public final class AnvilRepairs {
    private AnvilRepairs() {}

    /** index is the stored part slot. Durability excludes the assembly's reserved last point. */
    public record Quote(int index, ItemStack part, ItemStack result, int units,
                        int before, int after, int max, ItemStack material, WorkshopRules rules, int percent) {
        public boolean current(Player player) {
            // A client can receive a fresh copy of identical rules on a no-op reload.
            return rules.equals(Workshop.current()) && percent == rate(player,part);
        }
    }

    static int rate(Player player, ItemStack part) {
        int base=player == null ? 50 :
            SkillEffects.repairPercent(PlayerState.skill(player, "crafting"), PlayerState.perk(player, "crafting"));
        return Math.min(100,base+(Specialization.of(part)==Specialization.REPAIR ? 8*Honing.specialty(part) : 0));
    }

    public static boolean accepts(ItemStack input) {
        return Equipment.isEquipment(input) || Equipment.isHead(input) || FittingWear.detached(input);
    }

    private static boolean matches(ItemStack part, ItemStack supply) {
        if (FittingWear.detached(part)) return FittingWear.canRepair(part, supply);
        // Some parts share an item id with their raw material. Never consume a modified stack.
        if (!supply.is(Honing.supply(part)) && !supply.is(Items.IRON_INGOT) && !supply.is(Items.COPPER_INGOT)
                && !supply.is(Items.FLINT) && !supply.is(Items.COBBLESTONE)) return false;
        return ItemStack.isSameItemSameComponents(supply, supply.getItem().getDefaultInstance());
    }

    private static int priority(Quote quote) {
        if (quote.before() == 0 && quote.index() <= 1) return quote.index();
        return quote.index() == 0 ? 2 : 3;
    }

    /** Without supplies, show damaged parts and their usual ingredient without offering an output. */
    public static List<Quote> options(ItemStack input, ItemStack supply) {
        return options(null, input, supply);
    }

    /** Determine the exact cost and restored durability once, for the selected part only. */
    public static List<Quote> options(Player player, ItemStack input, ItemStack supply) {
        if (input.getCount() != 1 || !accepts(input) || supply.getCount() > supply.getMaxStackSize()) return List.of();
        boolean assembled = Equipment.isEquipment(input);
        List<ItemStack> parts = assembled ? Equipment.parts(input) : List.of(input.copy());
        if (parts.isEmpty() || parts.stream().anyMatch(p -> p.getCount() != 1)) return List.of();
        var rules = Workshop.current();

        var quotes = new ArrayList<Quote>();
        for (int i = 0; i < parts.size(); i++) {
            ItemStack part = parts.get(i);
            if (!part.isDamaged()) continue;
            int percent=rate(player,part);
            int max = part.getMaxDamage();
            int damage = part.getDamageValue();
            if (damage <= 0 || damage > max) continue;
            int before = max - damage;
            if (supply.isEmpty()) {
                quotes.add(new Quote(i, part, ItemStack.EMPTY, 0, before, before, max,
                        Honing.supply(part).getDefaultInstance(), rules, percent));
                continue;
            }
            if (!matches(part, supply)) continue;
            int perUnit = (int) Math.ceilDiv((long) max * percent, 100);
            int units = Math.min(supply.getCount(), Math.ceilDiv(damage, perUnit));
            ItemStack fixed = part.copy();
            fixed.setDamageValue(units >= 2 ? 0 : Math.max(0, damage - perUnit));
            fixed.remove(DataComponents.REPAIR_COST);
            ItemStack result = fixed;
            if (assembled) {
                var updated = new ArrayList<>(parts);
                updated.set(i, fixed);
                result = Equipment.withParts(input, updated);
                if (result.isEmpty()) continue;
                result.remove(DataComponents.REPAIR_COST);
            }
            quotes.add(new Quote(i, part, result, units, before, max - fixed.getDamageValue(), max,
                    supply.copyWithCount(1), rules, percent));
        }
        quotes.sort(Comparator.comparingInt(AnvilRepairs::priority));
        return List.copyOf(quotes);
    }
}
