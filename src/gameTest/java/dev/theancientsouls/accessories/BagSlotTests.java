package dev.theancientsouls.accessories;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.expedition.Visitor;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BagSlotTests {
    private static ItemStack bag(boolean belt, int slots) {
        if (slots == 0) return ItemStack.EMPTY;
        var leather = new ItemStack(Items.LEATHER);
        var result = assemble(belt, leather);
        for (int i = capacity(result); i < slots; i++) result = upgrade(result, leather);
        if (capacity(result) != slots) throw new IllegalArgumentException("capacity " + slots);
        return result;
    }

    private static ItemStack named(int count) {
        var item = new ItemStack(Items.DIAMOND, count);
        item.set(DataComponents.CUSTOM_NAME, Component.literal("Keep me"));
        return item;
    }

    private static ItemStack loaded(ItemStack item, int slot, ItemStack cargo) {
        var items = NonNullList.withSize(capacity(item), ItemStack.EMPTY);
        items.set(slot, cargo.copy());
        item.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        return item;
    }

    private static void equip(ServerPlayer p, ItemStack pack, ItemStack belt) {
        replace(p, encode(p, List.of(pack, belt, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)));
        refresh(p);
    }

    private static AccessoriesMenu page(ServerPlayer p) {
        openPack(p);
        return (AccessoriesMenu)p.containerMenu;
    }

    private static void click(ServerPlayer p, AccessoriesMenu menu, int slot, int button, ClickType type) {
        p.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(),
                slot, button, type, ItemStack.EMPTY, Int2ObjectMaps.emptyMap()));
    }

    private static void check(GameTestHelper test, ServerPlayer p, AccessoriesMenu menu, int slot, ItemStack expected) {
        boolean belt = slot >= BELT;
        var serialized = contents(equipped(p, belt ? 1 : 0));
        int index = slot - (belt ? BELT : PACK);
        var live = menu.getSlot(slot).getItem();
        var stored = index >= serialized.getSlots() ? ItemStack.EMPTY : serialized.getStackInSlot(index);
        test.assertTrue(ItemStack.matches(live, expected) && ItemStack.matches(stored, expected),
                "slot " + slot + " expected " + expected + " saw " + live + " saved " + stored);
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void packetSplitPersistAndReopen(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagSplit")) {
            var p = visitor.p;
            equip(p, bag(false, 10), bag(true, 5));
            p.getInventory().setItem(9, named(9));
            var menu = page(p);
            int oldRevision = menu.quickRevision();
            click(p, menu, ITEMS + 9, 1, ClickType.PICKUP);
            t.assertTrue(ItemStack.matches(menu.getCarried(), named(5))
                    && ItemStack.matches(p.getInventory().getItem(9), named(4))
                    && menu.stillValid(p), "right pickup did not split 9 into 5 + 4");
            click(p, menu, BELT + 4, 1, ClickType.PICKUP);
            check(t, p, menu, BELT + 4, named(1));
            t.assertTrue(ItemStack.matches(menu.getCarried(), named(4)), "right placement not one");
            click(p, menu, PACK + 9, 0, ClickType.PICKUP);
            check(t, p, menu, PACK + 9, named(4));
            t.assertTrue(menu.getCarried().isEmpty() && oldRevision != menu.quickRevision(),
                    "deposit retained cursor or old revision");
            var snapshot = saved(p);
            p.closeContainer();
            t.assertTrue(snapshot.equals(saved(p)), "close overwrote committed contents");
            var rack = decode(p, snapshot);
            t.assertTrue(rack != null && ItemStack.matches(mainMaterial(rack.getFirst()), new ItemStack(Items.LEATHER)),
                    "lost storage material");
            replace(p, encode(p, rack));
            menu = page(p);
            check(t, p, menu, BELT + 4, named(1));
            check(t, p, menu, PACK + 9, named(4));
            click(p, menu, PACK + 9, 0, ClickType.PICKUP);
            check(t, p, menu, PACK + 9, ItemStack.EMPTY);
            click(p, menu, ITEMS + 9, 0, ClickType.PICKUP);
            t.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(p.getInventory().getItem(9), named(8)),
                    "withdraw did not merge on inventory slot");
            p.closeContainer();
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void refuseContainersAndHiddenSlots(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagReject")) {
            var p = visitor.p;
            equip(p, bag(false, 10), bag(true, 5));
            var inv = p.getInventory();
            var blocked = List.of(loaded(bag(false, 9), 1, named(5)), bag(true, 4),
                    new ItemStack(Items.BUNDLE), new ItemStack(Items.SHULKER_BOX),
                    loadedContainer(), MINER_RING.toStack());
            for (int i = 0; i < blocked.size(); i++) inv.setItem(9 + i, blocked.get(i).copy());
            inv.setItem(20, named(3));
            var menu = page(p);
            var before = saved(p);
            for (int i = 0; i < blocked.size(); i++) {
                var original = blocked.get(i);
                click(p, menu, ITEMS + 9 + i, 0, ClickType.QUICK_MOVE);
                t.assertTrue(ItemStack.matches(inv.getItem(9 + i), original), "shift nested " + i);
                click(p, menu, ITEMS + 9 + i, 0, ClickType.PICKUP);
                for (int slot : new int[]{PACK, BELT}) {
                    t.assertTrue(!menu.getSlot(slot).mayPlace(original), "accepted forbidden cargo " + i);
                    click(p, menu, slot, 0, ClickType.PICKUP);
                    t.assertTrue(before.equals(saved(p)) && ItemStack.matches(menu.getCarried(), original),
                            "nested item moved or duplicated " + i);
                }
                click(p, menu, ITEMS + 9 + i, 0, ClickType.PICKUP);
                t.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(inv.getItem(9 + i), original),
                        "blocked cargo did not return " + i);
            }
            click(p, menu, ITEMS + 20, 0, ClickType.PICKUP);
            for (int slot : new int[]{PACK + 10, PACK + 26, BELT + 5, BELT + 7, ITEMS + 36, 999}) {
                menu.clicked(slot, 0, ClickType.PICKUP, p);
                t.assertTrue(ItemStack.matches(menu.getCarried(), named(3)) && saved(p).equals(before),
                        "unavailable slot took cargo " + slot);
            }
            click(p, menu, ITEMS + 20, 0, ClickType.PICKUP);
            t.assertTrue(ItemStack.matches(inv.getItem(20), named(3)) && menu.getCarried().isEmpty(), "lost cursor");
            p.closeContainer();
        }
        t.succeed();
    }

    private static int playerStack(ServerPlayer p) {
        for (int i = 0; i < 36; i++) {
            if (ItemStack.isSameItemSameComponents(p.getInventory().getItem(i), named(1))) return i;
        }
        return -1;
    }

    private static ItemStack loadedContainer() {
        var hidden = new ItemStack(Items.PAPER);
        hidden.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(named(3))));
        return hidden;
    }

    private static ItemStack almostFull(boolean belt, int size, int lastCount) {
        var result = bag(belt, size);
        var cells = NonNullList.withSize(size, ItemStack.EMPTY);
        for (int i = 0; i < size - 1; i++) cells.set(i, new ItemStack(Items.STONE, 64));
        cells.set(size - 1, named(lastCount));
        result.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(cells));
        return result;
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void packShiftPriority(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagFirst")) {
            var p = visitor.p;
            var pack = bag(false, 10);
            var cells = NonNullList.withSize(10, ItemStack.EMPTY);
            cells.set(1, new ItemStack(Items.DIAMOND, 2));
            cells.set(9, named(61));
            pack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(cells));
            equip(p, pack, loaded(bag(true, 5), 4, named(20)));
            var inv = p.getInventory();
            inv.setItem(9, named(8));
            inv.setItem(8, named(62));
            var menu = page(p);
            click(p, menu, ITEMS + 9, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, PACK + 9, named(64));
            check(t, p, menu, PACK, named(5));
            check(t, p, menu, PACK + 1, new ItemStack(Items.DIAMOND, 2));
            check(t, p, menu, BELT + 4, named(20));
            t.assertTrue(inv.getItem(9).isEmpty(), "main stack was not exhausted");
            click(p, menu, ITEMS + 8, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, PACK, named(64));
            check(t, p, menu, PACK + 2, named(3));
            check(t, p, menu, BELT + 4, named(20));
            t.assertTrue(inv.countItem(Items.DIAMOND) == 0 && menu.getCarried().isEmpty(),
                    "hotbar transfer left a second copy");
            p.closeContainer();
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void beltShiftAndFullLimit(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagLimit")) {
            var p = visitor.p;
            equip(p, almostFull(false, 27, 62), almostFull(true, 8, 63));
            var inv = p.getInventory();
            inv.setItem(9, named(5));
            var menu = page(p);
            click(p, menu, ITEMS + 9, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, PACK + 26, named(64));
            check(t, p, menu, BELT + 7, named(64));
            t.assertTrue(ItemStack.matches(inv.getItem(9), named(2)), "overflow did not stay at source");
            var before = saved(p);
            click(p, menu, ITEMS + 9, 0, ClickType.QUICK_MOVE);
            t.assertTrue(before.equals(saved(p)) && ItemStack.matches(inv.getItem(9), named(2))
                    && menu.hint().equals("filled"), "retry into full pockets modified a stack");
            p.closeContainer();
            menu = page(p);
            click(p, menu, PACK + 26, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, PACK + 26, ItemStack.EMPTY);
            click(p, menu, BELT + 7, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, BELT + 7, ItemStack.EMPTY);
            t.assertTrue(inv.countItem(Items.DIAMOND) == 130 && menu.getCarried().isEmpty(),
                    "total changed after partial move, retry and both withdrawals");
            p.closeContainer();
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void shiftWithoutBothPockets(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagMissing")) {
            var p = visitor.p;
            var inv = p.getInventory();
            inv.setItem(0, named(5));
            equip(p, almostFull(false, 9, 63), ItemStack.EMPTY);
            var menu = page(p);
            click(p, menu, ITEMS, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, PACK + 8, named(64));
            t.assertTrue(ItemStack.matches(inv.getItem(0), named(4)) && menu.hint().equals("filled"),
                    "pack-only transfer lost hotbar remainder");
            p.closeContainer();
            equip(p, ItemStack.EMPTY, ItemStack.EMPTY);
            menu = page(p);
            click(p, menu, ITEMS, 0, ClickType.QUICK_MOVE);
            t.assertTrue(saved(p).isEmpty() && ItemStack.matches(inv.getItem(0), named(4))
                    && menu.hint().equals("no_bag"), "unequipped storage accepted cargo");
            p.closeContainer();
            equip(p, ItemStack.EMPTY, loaded(bag(true, 4), 3, named(63)));
            menu = page(p);
            click(p, menu, ITEMS, 0, ClickType.QUICK_MOVE);
            check(t, p, menu, BELT + 3, named(64));
            check(t, p, menu, BELT, named(3));
            t.assertTrue(inv.getItem(0).isEmpty(), "belt-only transfer duplicated the source");
            p.closeContainer();
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void dragAcrossPocketsAndInvalidate(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagDrag")) {
            var p = visitor.p;
            equip(p, bag(false, 11), bag(true, 5));
            p.getInventory().setItem(9, named(12));
            var menu = page(p);
            click(p, menu, ITEMS + 9, 0, ClickType.PICKUP);
            // Vanilla left-drag: header 0 starts, 1 adds slots, and 2 distributes.
            click(p, menu, -999, 0, ClickType.QUICK_CRAFT);
            for (int slot : new int[]{PACK, PACK + 10, BELT + 4})
                click(p, menu, slot, 1, ClickType.QUICK_CRAFT);
            click(p, menu, -999, 2, ClickType.QUICK_CRAFT);
            for (int slot : new int[]{PACK, PACK + 10, BELT + 4})
                check(t, p, menu, slot, named(4));
            t.assertTrue(menu.getCarried().isEmpty(), "drag left a phantom remainder");
            click(p, menu, BELT + 4, 0, ClickType.PICKUP);
            click(p, menu, -999, 0, ClickType.QUICK_CRAFT);
            click(p, menu, PACK + 1, 1, ClickType.QUICK_CRAFT);
            click(p, menu, PACK + 2, 1, ClickType.QUICK_CRAFT);
            var rack = decode(p, saved(p));
            rack.getFirst().set(DataComponents.CUSTOM_NAME, Component.literal("Restored"));
            var changed = encode(p, rack);
            replace(p, changed);
            click(p, menu, -999, 2, ClickType.QUICK_CRAFT);
            t.assertTrue(changed.equals(saved(p)) && ItemStack.matches(menu.getCarried(), named(4)),
                    "expired drag wrote into a replacement bag");
            p.closeContainer();
            t.assertTrue(p.getInventory().countItem(Items.DIAMOND) == 4 && changed.equals(saved(p)),
                    "interrupted drag lost or duplicated cursor");
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void serializationFailureRollsBackEveryDestination(GameTestHelper t) {
        try (var visitor = new Visitor(t.getLevel(), "BagCodec")) {
            var p = visitor.p;
            equip(p, loaded(bag(false, 9), 0, new ItemStack(Items.COAL, 8)), bag(true, 4));
            // Network-visible only. Dropping this component while encoding must reject the whole edit.
            var temporary = named(3);
            temporary.set(DataComponents.CREATIVE_SLOT_LOCK, net.minecraft.util.Unit.INSTANCE);
            p.getInventory().setItem(0, temporary.copy());
            var menu = page(p);
            var original = saved(p);
            click(p, menu, PACK, 0, ClickType.SWAP);
            t.assertTrue(original.equals(saved(p)) && ItemStack.matches(p.getInventory().getItem(0), temporary)
                    && menu.getCarried().isEmpty(), "failed hotbar exchange changed inventory");
            check(t, p, menu, PACK, new ItemStack(Items.COAL, 8));
            click(p, menu, ITEMS, 0, ClickType.QUICK_MOVE);
            t.assertTrue(original.equals(saved(p)) && ItemStack.matches(p.getInventory().getItem(0), temporary),
                    "failed shift placement charged the source");
            check(t, p, menu, PACK + 1, ItemStack.EMPTY);
            check(t, p, menu, BELT, ItemStack.EMPTY);
            click(p, menu, ITEMS, 0, ClickType.PICKUP);
            click(p, menu, PACK, 0, ClickType.PICKUP);
            t.assertTrue(original.equals(saved(p)) && p.getInventory().getItem(0).isEmpty()
                    && ItemStack.matches(menu.getCarried(), temporary), "failed exchange lost cursor components");
            check(t, p, menu, PACK, new ItemStack(Items.COAL, 8));
            click(p, menu, ITEMS, 0, ClickType.PICKUP);
            t.assertTrue(ItemStack.matches(p.getInventory().getItem(0), temporary) && menu.getCarried().isEmpty(),
                    "rollback duplicated cursor");
            p.closeContainer();
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="bag_slots")
    public static void foreignStaleAndCloseReturnOnce(GameTestHelper t) {
        try (var owner = new Visitor(t.getLevel(), "BagOwner"); var other = new Visitor(t.getLevel(), "BagOther")) {
            var p = owner.p;
            equip(p, loaded(bag(false, 9), 0, named(7)), bag(true, 4));
            var menu = page(p);
            var original = saved(p);
            menu.clicked(PACK, 0, ClickType.PICKUP, other.p);
            t.assertTrue(menu.getCarried().isEmpty() && original.equals(saved(p))
                    && other.p.getInventory().countItem(Items.DIAMOND) == 0, "foreign player reached cargo");
            var replacement = encode(p, List.of(loaded(bag(false, 9), 0, named(13)), bag(true, 4),
                    ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
            replace(p, replacement);
            menu.clicked(PACK, 0, ClickType.PICKUP, p);
            t.assertTrue(menu.getCarried().isEmpty() && saved(p).equals(replacement), "stale mirror wrote through");
            check(t, p, menu, PACK, named(13));
            click(p, menu, PACK, 0, ClickType.PICKUP);
            check(t, p, menu, PACK, ItemStack.EMPTY);
            t.assertTrue(ItemStack.matches(menu.getCarried(), named(13)), "new revision did not accept pickup");
            p.closeContainer();
            var after = saved(p);
            t.assertTrue(menu.getCarried().isEmpty() && p.getInventory().countItem(Items.DIAMOND) == 13,
                    "cursor not returned exactly once on close");
            var reopened = page(p);
            int returned = playerStack(p);
            t.assertTrue(returned >= 0, "close lost cursor components");
            menu.clicked(ITEMS + returned, 0, ClickType.PICKUP, p);
            click(p, menu, ITEMS + returned, 0, ClickType.QUICK_MOVE);
            t.assertTrue(p.containerMenu == reopened && saved(p).equals(after) && menu.getCarried().isEmpty()
                    && p.getInventory().countItem(Items.DIAMOND) == 13, "closed menu remained writable");
            check(t, p, reopened, PACK, ItemStack.EMPTY);
            p.closeContainer();
        }
        t.succeed();
    }
}
