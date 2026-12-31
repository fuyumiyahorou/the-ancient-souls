package dev.theancientsouls.materials;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/** One material combination per template. Only registry names survive closing the menu. */
final class AssemblyPlan {
    private static final String PLANS = "assembly_plans";
    static int limit(ServerPlayer player) {
        return SkillEffects.batchLimit(PlayerState.skill(player, "crafting"));
    }

    private static String key(EquipmentTemplate template) {
        String prefix = template.armor() && template.coreTemplate() == template ? "light_" : "";
        return prefix + template.name().toLowerCase(Locale.ROOT);
    }

    /** Old plans used one key per body part. Move a valid plan only, never overwrite a newer one. */
    private static void migrate(ServerPlayer player, EquipmentTemplate template) {
        if (!template.armor()) return;
        var plans = PlayerState.permanent(player).getCompound(PLANS);
        var base = template.coreTemplate();
        String old = base.name().toLowerCase(Locale.ROOT);
        var ids = plans.getList(old, Tag.TAG_STRING);
        if (ids.size() != 3) return;
        var id = ResourceLocation.tryParse(ids.getString(1));
        if (id == null) return;
        var item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null) return;
        var frame = new ItemStack(item);
        if (!base.accepts(1, frame)) return;
        String target = key(dev.theancientsouls.equipment.ArmorSets.legacyHeavy(frame) ? base.heavyTemplate() : base);
        if (plans.contains(target)) return;
        plans.put(target, ids);
        plans.remove(old);
    }

    static Tag recipeTag(ServerPlayer player, EquipmentTemplate template) {
        migrate(player, template);
        return PlayerState.permanent(player).getCompound(PLANS).get(key(template));
    }

    /** A preview is priced against both the inventory and the survival / creative consumption rule. */
    record Stock(GameType mode, List<ItemStack> items) {
        Stock(ServerPlayer player) {
            this(player.gameMode.getGameModeForPlayer(), player.getInventory().items.stream().map(ItemStack::copy).toList());
        }

        boolean current(ServerPlayer player) {
            var live = player.getInventory().items;
            if (player.gameMode.getGameModeForPlayer() != mode || live.size() != items.size()) return false;
            for (int i = 0; i < items.size(); i++)
                if (!ItemStack.matches(items.get(i), live.get(i))) return false;
            return true;
        }
    }

    static boolean save(ServerPlayer player, EquipmentTemplate template, List<ItemStack> inputs) {
        migrate(player, template);
        if (inputs.size() != template.size()) return false;
        for (var part : inputs) if (part == null || part.getCount() > part.getMaxStackSize()) return false;
        if (template.assemble(inputs).isEmpty()) return false;
        var ids = new ListTag();
        for (var part : inputs) {
            var id = BuiltInRegistries.ITEM.getKey(part.getItem());
            if (id == null || BuiltInRegistries.ITEM.get(id) != part.getItem()) return false;
            ids.add(StringTag.valueOf(id.toString()));
        }
        var state = PlayerState.permanent(player);
        if (!state.contains(PLANS, Tag.TAG_COMPOUND)) state.put(PLANS, new CompoundTag());
        state.getCompound(PLANS).put(key(template), ids);
        return true;
    }

    static void forget(ServerPlayer player, EquipmentTemplate template) {
        migrate(player, template);
        var state = PlayerState.permanent(player);
        if (!(state.get(PLANS) instanceof CompoundTag plans)) return;
        plans.remove(key(template));
        if (plans.isEmpty()) state.remove(PLANS);
    }

    static List<ItemStack> load(ServerPlayer player, EquipmentTemplate template) {
        migrate(player, template);
        var ids = PlayerState.permanent(player).getCompound(PLANS).getList(key(template), Tag.TAG_STRING);
        if (ids.size() != template.size()) return List.of();
        var pattern = new ArrayList<ItemStack>(template.size());
        for (int i = 0; i < ids.size(); i++) {
            String name = ids.getString(i);
            var id = ResourceLocation.tryParse(name);
            if (id == null || !name.equals(id.toString())) return List.of();
            var item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (item == null || !id.equals(BuiltInRegistries.ITEM.getKey(item))) return List.of();
            var part = item.getDefaultInstance();
            if (!template.accepts(i, part)) return List.of();
            pattern.add(part);
        }
        return List.copyOf(pattern);
    }

    private final ServerPlayer owner;
    private final WorkshopRules rules = Workshop.current();
    private final Stock stock;
    private final String key;
    private final ListTag saved;
    private final int[] first;
    // Each entry is a complete inventory after exactly one more unit. Unchanged stacks
    // are shared between drafts, never mutated. No intermediate state reaches the player.
    private final int batchLimit;
    private final List<List<ItemStack>> batches;
    private int missing;
    private boolean active;

    private AssemblyPlan(ServerPlayer player, EquipmentTemplate template) {
        owner = player;
        batchLimit = limit(player);
        batches = new ArrayList<>(batchLimit);
        stock = new Stock(player);
        key = key(template);
        saved = PlayerState.permanent(player).getCompound(PLANS).getList(key, Tag.TAG_STRING).copy();
        first = new int[template.size()];
        Arrays.fill(first, -1);
        missing = (1 << template.size()) - 1;
    }

    static AssemblyPlan prepare(ServerPlayer player, EquipmentTemplate template, List<ItemStack> pattern) {
        var plan = new AssemblyPlan(player, template);
        if (plan.stock.items.size() != Inventory.INVENTORY_SIZE || !player.isAlive() || player.isSpectator()
                || pattern.size() != template.size() || plan.saved.size() != template.size()) return plan;
        for (int i = 0; i < pattern.size(); i++) {
            var part = pattern.get(i);
            if (part == null || part.getCount() != 1 || !ItemStack.isSameItemSameComponents(part,part.getItem().getDefaultInstance())
                    || !plan.saved.getString(i).equals(BuiltInRegistries.ITEM.getKey(part.getItem()).toString()))
                return plan;
        }
        var product = template.assemble(pattern);
        if (product.isEmpty()) return plan;
        plan.active = true;
        plan.simulate(pattern, product);
        return plan;
    }

    private void simulate(List<ItemStack> pattern, ItemStack product) {
        List<ItemStack> previous = stock.items;
        for (int unit = 0; unit < batchLimit; unit++) {
            var draft = new ArrayList<>(previous);
            int head = -1;
            for (int column = 0; column < pattern.size(); column++) {
                int slot = find(draft, pattern.get(column));
                if (slot == -1) {
                    if (unit != 0) return;
                    continue; // Report all missing roles even if the first one is absent.
                }
                if (unit == 0) {
                    first[column] = slot;
                    missing &= ~(1 << column);
                }
                if (column == 0) head = slot;
                // Reserve one per role, including two blades for a matching double axe.
                var stack = draft.get(slot);
                draft.set(slot, stack.getCount() == 1 ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - 1));
            }
            if (missing != 0) return;
            // A creative player must show a complete set, but keeps it just as in manual assembly.
            if (stock.mode == GameType.CREATIVE) draft = new ArrayList<>(previous);
            int output = draft.get(head).isEmpty() ? head : draft.indexOf(ItemStack.EMPTY);
            if (output < 0) return;
            draft.set(output, product.copy());
            batches.add(draft);
            previous = draft;
        }
    }

    private static int find(List<ItemStack> inventory, ItemStack sample) {
        for (int slot = 0; slot < inventory.size(); slot++) {
            var stack = inventory.get(slot);
            // Rebalanced parts carry a max-damage delta even when freshly crafted. Old unsullied
            // stacks may still carry the previous registry default, but never consume custom parts.
            if (stack.is(sample.getItem()) && (stack.isComponentsPatchEmpty() || ItemStack.isSameItemSameComponents(stack,sample))
                    && stack.getCount() <= stack.getMaxStackSize()) return slot;
        }
        return -1;
    }

    int count() { return batches.size(); }
    int missingMask() { return missing; }
    int source(int column) { return column >= 0 && column < first.length ? first[column] : -1; }

    boolean current(ServerPlayer player) {
        return active && player == owner && player.isAlive() && !player.isSpectator() && rules == Workshop.current()
                && limit(player) == batchLimit && saved.equals(PlayerState.permanent(player).getCompound(PLANS).get(key))
                && stock.current(player);
    }

    boolean commit(ServerPlayer player, int amount) {
        if (amount < 1 || amount > count() || !current(player)) return false;
        active = false;
        var inventory = player.getInventory();
        var after = batches.get(amount - 1);
        for (int i = 0; i < stock.items.size(); i++)
            if (stock.items.get(i) != after.get(i)) inventory.setItem(i, after.get(i));
        inventory.setChanged();
        return true;
    }
}
