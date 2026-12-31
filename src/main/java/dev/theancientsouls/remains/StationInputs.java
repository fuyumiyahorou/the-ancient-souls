package dev.theancientsouls.remains;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;

/** Real stacks held by a player's temporary menu. Exclude previews, player slots and the cursor. */
public interface StationInputs {
    /** Up to four inputs, indexed from zero. Death drains them with removeItemNoUpdate after saving. */
    Container stationInputs();

    // Only include slots whose contents are returned on close. Never include a
    // shared block inventory, merchant result, or the player's personal grid.
    record View(Container container, int size) {
        public boolean empty() {
            for (int i = 0; i < size; i++) if (!container.getItem(i).isEmpty()) return false;
            return true;
        }
    }

    static View of(AbstractContainerMenu menu) {
        Container inputs;
        // An addon can subclass a vanilla menu while persisting its inputs in
        // the world. Only drain known vanilla layouts or explicit opt-ins.
        var type = menu.getClass();
        if (menu instanceof StationInputs station) inputs = station.stationInputs();
        else if (type == CraftingMenu.class) inputs = menu.getSlot(CraftingMenu.RESULT_SLOT + 1).container;
        else if (type == MerchantMenu.class) return new View(menu.getSlot(0).container, 2);
        else if (type == AnvilMenu.class || type == SmithingMenu.class || type == GrindstoneMenu.class
                || type == EnchantmentMenu.class || type == StonecutterMenu.class
                || type == LoomMenu.class || type == CartographyTableMenu.class || type == BeaconMenu.class)
            inputs = menu.getSlot(0).container;
        else return null;
        return inputs.getContainerSize() <= 9 ? new View(inputs, inputs.getContainerSize()) : null;
    }
}
