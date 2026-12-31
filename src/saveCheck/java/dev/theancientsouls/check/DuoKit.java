package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Detached expectations for the two loadouts, including component data and cargo slot order. */
record DuoKit(ListTag inventory, CompoundTag accessories, int selected) {
    private static ItemStack named(ItemStack stack, String label) {
        expect(!stack.isEmpty(), "invalid equipment in duo fixture");
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(label));
        return stack;
    }

    private static ItemStack pack(ItemStack stack, ItemStack first, ItemStack last) {
        var contents = NonNullList.withSize(Accessories.capacity(stack), ItemStack.EMPTY);
        contents.set(0, first);
        contents.set(contents.size() - 1, last);
        stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(contents));
        return stack;
    }

    static DuoKit read(ServerPlayer p) {
        return new DuoKit(p.getInventory().save(new ListTag()), Accessories.saved(p), p.getInventory().selected);
    }

    static DuoKit issue(ServerPlayer player, boolean original) {
        expect(blank(player), "death kit issued over existing items");
        var inv = player.getInventory();
        inv.selected = 0;
        ItemStack weapon;
        if (original) {
            var blade = Equipment.parts(Equipment.create("sword", "ember_steel")).getFirst();
            weapon = EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.BONE),
                    Equipment.guard("iron"), new ItemStack(Items.STRING)));
        } else weapon = Equipment.create("axe", "stone");
        inv.setItem(0, named(weapon, original ? "赤焰 · I" : "石斧 · II"));
        inv.setItem(11, new ItemStack(original ? Items.QUARTZ : Items.APPLE, original ? 13 : 6));
        inv.setItem(38, named(EquipmentTemplate.CHESTPLATE.assemble(List.of(
                Fittings.core(original ? "iron_chestplate" : "copper_chestplate"),
                new ItemStack(Items.STICK), new ItemStack(Items.LEATHER))), original ? "铁甲 · I" : "铜甲 · II"));
        inv.setItem(40, new ItemStack(Items.TORCH, original ? 21 : 8));
        var rack = List.of(
                pack(original ? Accessories.FRAME_PACK.toStack() : Accessories.TRAVEL_PACK.toStack(),
                        new ItemStack(original ? Items.DIAMOND : Items.IRON_INGOT, original ? 3 : 8),
                        new ItemStack(Items.BREAD, original ? 9 : 4)),
                pack(Accessories.POUCH_BELT.toStack(), new ItemStack(Items.PAPER, original ? 2 : 3),
                        new ItemStack(Items.FLINT, original ? 4 : 5)),
                original ? Accessories.AETHER_AMULET.toStack() : Accessories.WIND_AMULET.toStack(),
                original ? Accessories.MINER_RING.toStack() : Accessories.GUARD_RING.toStack(),
                original ? Accessories.GUARD_RING.toStack() : Accessories.MINER_RING.toStack());
        var record = Accessories.encode(player, rack);
        expect(Accessories.decode(player, record) != null, "unexpected pack payload");
        Accessories.replace(player, record);
        Accessories.refresh(player);
        PlayerState.setSouls(player, original ? 20 : 5);
        inv.setChanged();
        player.inventoryMenu.broadcastChanges();
        return read(player);
    }

    static boolean blank(ServerPlayer p) {
        return p.getInventory().isEmpty() && p.inventoryMenu.getCarried().isEmpty()
                && Accessories.saved(p).isEmpty() && PlayerState.souls(p) == 0;
    }

    void checkPlayer(ServerPlayer p, int souls) {
        var current = read(p);
        expect(current.inventory.equals(inventory), "inventory or cargo changed in transit");
        expect(current.accessories.equals(accessories), "equipped accessories or their contents changed in transit");
        expect(current.selected == selected && p.containerMenu.getCarried().isEmpty(), "wrong hand or cursor");
        expect(PlayerState.souls(p) == souls, "expected " + souls + " souls, got " + PlayerState.souls(p));
    }

    void checkGrave(CompoundTag record, int souls, int revision) {
        expect(record.getInt("Revision") == revision && record.getInt("Souls") == souls
                && record.getInt("Selected") == selected && !record.contains("Cursor"), "grave metadata changed");
        expect(inventory.equals(record.get("Items")) && accessories.equals(record.getCompound("Accessories")),
                "stored kit or cargo changed at revision " + revision);
    }

    DuoKit withoutPack(ServerPlayer owner) {
        var rack = Accessories.decode(owner, accessories);
        rack.set(0, ItemStack.EMPTY);
        return new DuoKit(inventory, Accessories.encode(owner, rack), selected);
    }

    // The four occupied slots in each initial kit are 0, 11, 38 and 40. The pack
    // takes slot 1 on a single claim. Gather fills 2..9, leaving slot 11 intact.
    DuoKit combined(ServerPlayer owner, DuoKit spare, boolean all) {
        var expected = new Inventory(owner);
        expected.load(inventory.copy());
        var rack = Accessories.decode(owner, spare.accessories);
        expected.setItem(1, rack.get(0));
        if (all) {
            var other = new Inventory(owner);
            other.load(spare.inventory.copy());
            int i = 2;
            for (int slot : new int[]{0, 11, 38, 40}) expected.setItem(i++, other.getItem(slot));
            for (int slot = 1; slot < rack.size(); slot++) expected.setItem(i++, rack.get(slot));
            for (int amount=1; amount<=4; amount++)
                expected.setItem(expected.getFreeSlot(), new ItemStack(Items.OAK_PLANKS, amount));
        }
        return new DuoKit(expected.save(new ListTag()), accessories, selected);
    }
}
