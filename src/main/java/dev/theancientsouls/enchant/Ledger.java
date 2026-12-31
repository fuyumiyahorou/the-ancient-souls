package dev.theancientsouls.enchant;

import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.enchant.Enchanting.text;

@EventBusSubscriber(modid = MOD_ID)
public final class Ledger extends ChestMenu {
    private static final String KEY = MOD_ID + ":runes";
    private static final AtomicLong QUOTES = new AtomicLong();
    // Reserve the high two bits of the signed vanilla button VarInt for the
    // action. Keep the original 16-bit catalog index and never emit -1.
    private static final int QUOTE_COUNT = 0x3ffe;
    public enum Action {
        TAKE(0), MERGE(0x80000000), SPLIT(0xc0000000);

        final int flag;
        Action(int flag) { this.flag = flag; }
    }
    private long openedAt = -1;
    private final Player owner;
    private final Level world;
    private final int selected;
    private final ItemStack source;
    private final WorkshopRules ruleset = Workshop.current();
    private final DataSlot revision = DataSlot.standalone();
    // Compare the full persistent revision on the server. Only a per-menu change token crosses
    // the signed-short data slot. Learning must not invalidate an outstanding ledger payment.
    private final DataSlot knowledge = DataSlot.standalone();
    private long observedKnowledge;
    private boolean closed;
    private CompoundTag snapshot;
    private List<Entry> entries = List.of();
    record Entry(String id, Holder<Enchantment> key, int level, int count) {
        String tier() { return RuneTiers.tier(key); }
    }

    static CompoundTag read(ItemStack ledger) {
        return ledger.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(KEY);
    }

    // Validate the stored form independently of the current registry: a temporarily missing
    // mod must not remove its entries when a different enchantment is deposited or withdrawn.
    @Nullable
    static CompoundTag checked(ItemStack ledger) {
        if (!ledger.is(Enchanting.LEDGER.get()) || ledger.getCount() != 1) return null;
        var root = ledger.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (root.contains(KEY) && !root.contains(KEY, Tag.TAG_COMPOUND)) return null;
        var data = root.getCompound(KEY);
        for (var id : data.getAllKeys()) {
            if (!data.contains(id, Tag.TAG_INT) || data.getInt(id) <= 0 || parse(id) == null) return null;
        }
        return data;
    }

    private record Rune(ResourceLocation name, int level) {}

    @Nullable
    private static Rune parse(String id) {
        int split = id.lastIndexOf('#');
        if (split <= 0 || id.length() - split > 4) return null;
        var name = ResourceLocation.tryParse(id.substring(0, split));
        if (name == null || name.getPath().isEmpty()) return null;
        try {
            int level = Integer.parseInt(id.substring(split + 1));
            if (level >= 1 && level <= 255 && id.equals(name + "#" + level)) return new Rune(name, level);
        } catch (NumberFormatException ignored) {}
        return null;
    }

    private static void write(ItemStack ledger, CompoundTag runes) {
        CustomData.update(DataComponents.CUSTOM_DATA, ledger, tag -> tag.put(KEY, runes));
    }

    private static boolean increment(CompoundTag entries, Holder<Enchantment> key, int level) {
        if (!key.isBound() || key.unwrapKey().isEmpty() || level < 1 || level > 255) return false;
        String id = key.getRegisteredName() + "#" + level;
        int count = entries.getInt(id);
        if (count == Integer.MAX_VALUE) return false;
        entries.putInt(id, count+1);
        return true;
    }

    static boolean add(ItemStack ledger, Holder<Enchantment> key, int level) {
        var entries = checked(ledger);
        if (entries == null || !increment(entries,key,level)) return false;
        write(ledger,entries);
        return true;
    }

    /** Both the preview and the authoritative commit use the same counts and rule checks. */
    record Conversion(String target, int level, int prior, int cost, int gain, @Nullable Component reason) {}

    static Conversion conversion(Entry entry, CompoundTag data, Action action) {
        if (action == Action.TAKE) throw new IllegalArgumentException("Book withdrawals are not conversions");
        boolean merge = action == Action.MERGE;
        int cost = merge ? 2 : 1, gain = merge ? 1 : 2;
        int level = entry.level + (merge ? 1 : -1);
        int cap = Math.min(255, Enchanting.cap(entry.key));
        // Never use family here. Other grades in the family pay for neither a merge nor a split.
        String target = entry.key.getRegisteredName() + "#" + level;
        int prior = data.getInt(target);
        Component reason = level < 1 ? text("at_floor")
                : level > cap ? text("at_cap", cap)
                : entry.count < cost ? text("need_pair")
                : prior > Integer.MAX_VALUE - gain ? text("overflow") : null;
        return new Conversion(target, level, prior, cost, gain, reason);
    }

    @SubscribeEvent
    public static void use(PlayerInteractEvent.RightClickItem event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND
                || !event.getItemStack().is(Enchanting.LEDGER.get())) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        event.setCanceled(true);
        if (!(event.getEntity() instanceof ServerPlayer player) || !active(player)
                || player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) return;
        var ledger = player.getMainHandItem();
        var entries = checked(ledger);
        if (entries == null) {
            player.displayClientMessage(text("invalid_ledger"), true);
            return;
        }
        var book = player.getOffhandItem();
        if (book.is(Items.ENCHANTED_BOOK)) {
            if (book.getCount() != 1) return;
            var stored = EnchantmentHelper.getEnchantmentsForCrafting(book);
            if (!stored.isEmpty()) {
                // Stage all increases on the same detached tag. No partial multi-rune deposits.
                for (var entry : stored.entrySet()) {
                    if (!increment(entries,entry.getKey(),entry.getIntValue())) {
                        player.displayClientMessage(text("overflow"),true);
                        return;
                    }
                }
                write(ledger,entries);
                RealmRunes.observe(player,book);
                book.shrink(1);
                player.getInventory().setChanged();
            }
        }
        player.openMenu(new SimpleMenuProvider((id, inv, user) -> new Ledger(id, inv), Enchanting.LEDGER.get().getDescription()));
    }

    Ledger(int id, Inventory inventory) {
        super(Enchanting.LEDGER_MENU.get(),id,inventory,new SimpleContainer(9),1);
        owner = inventory.player;
        world = owner.level();
        selected = inventory.selected;
        source = owner.getMainHandItem();
        addSlot(new Slot(inventory, Inventory.SLOT_OFFHAND, 0, 0));
        addDataSlot(revision);
        addDataSlot(knowledge);
        if (!owner.level().isClientSide) {
            observedKnowledge = RealmRunes.revision(owner);
            knowledge.set(1);
            refresh(checked(source));
        }
    }

    int knowledgeVersion() { return knowledge.get(); }

    @Override public void broadcastChanges() {
        if (!closed && owner instanceof ServerPlayer && owner.containerMenu == this) {
            long current = RealmRunes.revision(owner);
            if (current != observedKnowledge) {
                observedKnowledge = current;
                knowledge.set(knowledge.get() == Short.MAX_VALUE ? 1 : knowledge.get()+1);
            }
        }
        super.broadcastChanges();
    }

    static ItemStack icon(Item item, Component name) {
        var stack = item.getDefaultInstance();
        stack.set(DataComponents.CUSTOM_NAME, name);
        return stack;
    }

    // Both sides use this canonical order. Filtering and localized sorting never change the server index.
    static List<Entry> catalog(Player player, CompoundTag data) {
        var registry = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var result = new ArrayList<Entry>();
        for (String id : data.getAllKeys()) {
            var rune = parse(id);
            if (rune == null || !data.contains(id, Tag.TAG_INT) || data.getInt(id) < 1) continue;
            registry.getHolder(rune.name).ifPresent(key -> result.add(new Entry(id,key,rune.level,data.getInt(id))));
        }
        result.sort(Comparator.comparing((Entry e) -> e.key.getRegisteredName()).thenComparingInt(Entry::level)
                .thenComparing(Entry::id));
        return result;
    }

    private void refresh(@Nullable CompoundTag data) {
        snapshot = data;
        entries = data == null ? List.of() : catalog(owner, data);
        getContainer().clearContent();
        for (int i=0; i<Math.min(9,entries.size()); i++) {
            var e = entries.get(i);
            var name = Enchantment.getFullname(e.key,e.level).copy().append(" ×" + e.count);
            getContainer().setItem(i,icon(Items.ENCHANTED_BOOK,name));
        }
        // Reopening a ledger or switching players must not immediately reuse the previous quote.
        // The other 16 button bits address the catalog. Expire before a revision repeats here.
        long quote = QUOTES.getAndIncrement();
        if (openedAt < 0) openedAt = quote;
        revision.set(quote - openedAt >= QUOTE_COUNT ? 0 : (int)(quote % QUOTE_COUNT) + 1);
    }

    public int revision() { return revision.get(); }
    public int request(int index) {
        return request(index, Action.TAKE);
    }
    public int request(int index, Action action) {
        return index < 0 || index > 0xffff || revision() == 0 ? -1 : action.flag | revision() << 16 | index;
    }

    static boolean active(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isSleeping()
            && (!(player instanceof ServerPlayer server) || !server.hasDisconnected());
    }

    public static int books(Player player) {
        var payment = player.getOffhandItem();
        return payment.getCount() <= Items.BOOK.getDefaultMaxStackSize()
            && ItemStack.isSameItemSameComponents(payment, Items.BOOK.getDefaultInstance()) ? payment.getCount() : 0;
    }

    public static boolean full(Player player) {
        return books(player) > 1 && player.getInventory().getFreeSlot() < 0;
    }

    @Override public boolean stillValid(Player player) {
        if (closed || player != owner || player.level() != world || !active(player)) return false;
        if (player.level().isClientSide) return true;
        return ruleset == Workshop.current() && revision() != 0 && snapshot != null && player.getInventory().selected == selected
                && player.getMainHandItem() == source && source.is(Enchanting.LEDGER.get()) && source.getCount() == 1;
    }

    @Override public void removed(Player player) {
        if (player != owner || closed) return;
        closed = true;
        super.removed(player);
    }

    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }

    @Override public void clicked(int slot, int button, ClickType type, Player player) {
        // Display slots and inventory are read-only. A normal click has no client revision.
        if (!player.level().isClientSide && player == owner && player.containerMenu == this && !closed)
            broadcastFullState();
    }

    @Override public boolean clickMenuButton(Player player, int action) {
        if (player.level().isClientSide || player.containerMenu != this || !stillValid(player) || !getCarried().isEmpty())
            return false;
        int index = action & 0xffff;
        Action kind = action >= 0 ? Action.TAKE : (action & 0x40000000) == 0 ? Action.MERGE : Action.SPLIT;
        if (action == -1 || action != request(index, kind) || index >= entries.size()) return false;
        var data = checked(source);
        if (!snapshot.equals(data)) {
            refresh(data);
            if (data == null) player.displayClientMessage(text("invalid_ledger"), true);
            broadcastChanges();
            return false;
        }
        var entry = entries.get(index);
        if (kind != Action.TAKE) {
            var plan = conversion(entry, data, kind);
            if (plan.reason != null) {
                player.displayClientMessage(plan.reason, true);
                return false;
            }
            // The tag is detached. Publish both count changes together, including
            // when the source row disappears or the destination did not exist.
            data.putInt(plan.target, plan.prior + plan.gain);
            debit(entry, data, plan.cost);
            player.getInventory().setChanged();
            refresh(data);
            return true;
        }
        var payment = player.getOffhandItem();
        if (books(player) == 0) { player.displayClientMessage(text("book"),true); return false; }
        int target = player.getInventory().getFreeSlot();
        if (payment.getCount() > 1 && target < 0) {
            player.displayClientMessage(text("full"),true);
            return false;
        }
        var enchanted = Items.ENCHANTED_BOOK.getDefaultInstance();
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(entry.key,entry.level);
        EnchantmentHelper.setEnchantments(enchanted,runes.toImmutable());
        debit(entry, data, 1);
        if (target < 0) player.setItemInHand(InteractionHand.OFF_HAND, enchanted);
        else {
            payment.shrink(1);
            player.getInventory().setItem(target,enchanted);
        }
        player.getInventory().setChanged();
        RealmRunes.observe(player,enchanted);
        refresh(data);
        return true;
    }

    private void debit(Entry entry, CompoundTag data, int cost) {
        if (entry.count == cost) data.remove(entry.id);
        else data.putInt(entry.id, entry.count - cost);
        write(source, data);
    }
}
