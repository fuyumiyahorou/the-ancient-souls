package dev.theancientsouls.enchant;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.equipment.RepairSelection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/** A preview for one input pair. Repositioning only edits the quoted result. */
public final class BookPlan {
    public interface Access {
        BookPlan ancient$book();
        int ancient$version();
    }

    public record Change(Holder<Enchantment> key, int before, int after, int fee) {}
    private final ItemStack part, book;
    private final int anvilPercent;
    private final dev.theancientsouls.workshop.WorkshopRules ruleset = dev.theancientsouls.workshop.Workshop.current();
    private final List<Change> changes = new ArrayList<>();
    private final List<Holder<Enchantment>> additions = new ArrayList<>();
    private final List<Holder<Enchantment>> movable = new ArrayList<>();
    private boolean repacked;
    private ItemStack result = ItemStack.EMPTY;
    private Component issue;
    private int cost;
    private boolean capped;
    private Map<Holder<Enchantment>,Integer> board = Map.of();

    public static boolean accepts(ItemStack left, ItemStack right) {
        return right.is(Items.ENCHANTED_BOOK) && (left.is(Items.ENCHANTED_BOOK) || Enchanting.isPart(left));
    }

    public BookPlan(ItemStack left, ItemStack right, Rules rules) {
        part = left.copy();
        book = right.copy();
        anvilPercent = rules.anvilPercent();
        if (part.getCount() != 1 || book.getCount() != 1) {
            issue = Enchanting.text("one_part");
            return;
        }
        boolean books = part.is(Items.ENCHANTED_BOOK);
        var original = EnchantmentHelper.getEnchantmentsForCrafting(part);
        var merged = new ItemEnchantments.Mutable(original);
        var incoming = EnchantmentHelper.getEnchantmentsForCrafting(book);
        var ordered = incoming.keySet().stream().sorted(Comparator.comparing(k -> k.getRegisteredName())).toList();
        for (var key : ordered) {
            int prior = original.getLevel(key);
            int level = incoming.getLevel(key);
            if (level < prior) continue;
            int next = prior == level ? prior + 1 : level;
            int cap = RuneTiers.limit(key,books);
            Component name = key.value().description();
            if (next > cap) {
                issue = Enchanting.text("forge_limit", name, cap);
                return;
            }
            if (!books && !Enchanting.supported(part,key)) {
                issue = Enchanting.text("forge_type", name);
                return;
            }
            for (var other : merged.keySet()) {
                if (!other.equals(key) && !RuneTiers.compatible(other,key)) {
                    issue = Enchanting.text("forge_conflict", name, other.value().description());
                    return;
                }
            }
            merged.set(key,next);
            // Round each changed rune separately, before applying the menu's total limit.
            changes.add(new Change(key,prior,next,rules.anvilFee(next,key.value().getAnvilCost())));
            if (prior == 0 && !books) additions.add(key);
        }
        long subtotal = changes.stream().mapToLong(Change::fee).sum();
        if (subtotal == 0) {
            issue = Enchanting.text("forge_unchanged");
            return;
        }
        var updated = merged.toImmutable();
        var output = part.copy();
        EnchantmentHelper.setEnchantments(output,updated);
        if (!books) {
            if (!additions.isEmpty()) {
                movable.addAll(additions);
                original.keySet().stream()
                        .filter(key -> updated.getLevel(key) == original.getLevel(key))
                        .sorted(Comparator.comparing(Holder::getRegisteredName))
                        .forEach(movable::add);
            }
            var layout = EnchantmentGrid.layout(part,updated);
            if (layout == null && movable.size() > additions.size()) {
                layout = EnchantmentGrid.repack(part,movable);
                repacked = layout != null;
            }
            if (layout == null || !EnchantmentGrid.save(output,layout)) {
                issue = Enchanting.text("forge_space");
                return;
            }
            board = layout;
        }
        result = output;
        capped = subtotal > Short.MAX_VALUE;
        cost = (int)Math.min(Short.MAX_VALUE, subtotal);
        result.remove(DataComponents.REPAIR_COST);
    }

    public boolean matches(ItemStack left, ItemStack right, Rules rules) {
        return ruleset == dev.theancientsouls.workshop.Workshop.current() && anvilPercent == rules.anvilPercent() && ItemStack.matches(left,part) && ItemStack.matches(right,book);
    }

    public int cost() { return cost; }
    boolean capped() { return capped; }
    public Component issue() { return issue; }
    public ItemStack output(String name) {
        if (result.isEmpty()) return ItemStack.EMPTY;
        var copy = result.copy();
        RepairSelection.rename(part,copy,name);
        return copy;
    }

    List<Change> changes() { return changes; }
    List<Holder<Enchantment>> additions() { return additions; }
    List<Holder<Enchantment>> movable() { return movable; }
    boolean repacked() { return repacked; }
    boolean grid() { return !part.is(Items.ENCHANTED_BOOK); }

    // Menu ids are reused. A fresh menu must not start with the previous menu's first quote.
    private static final java.util.concurrent.atomic.AtomicInteger NEXT = new java.util.concurrent.atomic.AtomicInteger();

    public static int nextRevision() {
        return NEXT.updateAndGet(n -> n == 0x7fff ? 1 : n + 1);
    }

    // Eight three-cell pieces at most. Encode only a choice, never client-supplied components.
    public static int request(int version, int piece, int turns, int cell) {
        if (version < 0 || version > 0x7fff || piece < 0 || piece >= 8
                || turns < 0 || turns >= 4 || cell < 0 || cell >= 25) return -1;
        return version << 12 | (1024 + piece * 100 + turns * 25 + cell);
    }

    public boolean move(int version, int action) {
        if (issue != null || action >>> 12 != version) return false;
        int move = (action & 4095) - 1024;
        if (move < 0 || move / 100 >= movable.size()) return false;
        var key = movable.get(move / 100);
        int mask = EnchantmentGrid.mask(EnchantmentGrid.existing(key,board.get(key)), move / 25 % 4, move % 5, move % 25 / 5,
                EnchantmentGrid.width(part),EnchantmentGrid.height(part));
        if (mask == 0 || board.get(key) == mask) return false;
        var changed = new LinkedHashMap<>(board);
        changed.put(key,mask);
        if (!EnchantmentGrid.save(result,changed)) return false;
        board = changed;
        return true;
    }

    public static void update(AnvilUpdateEvent event) {
        var left = event.getLeft();
        var right = event.getRight();
        if (!accepts(left,right)) return;
        Rules rules = Rules.forPlayer(event.getPlayer());
        BookPlan plan;
        if (event.getPlayer().containerMenu instanceof AnvilMenu menu && menu instanceof Access access
                && menu.getSlot(0).getItem() == left && menu.getSlot(1).getItem() == right) {
            plan = access.ancient$book();
        } else {
            // Standalone recipe queries have no active menu or cached quote.
            plan = new BookPlan(left,right,rules);
        }
        if (plan == null || plan.issue != null || !plan.matches(left,right,rules)) {
            event.setCanceled(true);
            return;
        }
        event.setCost(plan.cost);
        event.setMaterialCost(1);
        event.setOutput(plan.output(event.getName()));
    }
}
