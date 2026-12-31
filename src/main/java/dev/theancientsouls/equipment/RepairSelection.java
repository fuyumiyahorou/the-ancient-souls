package dev.theancientsouls.equipment;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/** A quote is local to the two input stacks of one vanilla anvil menu. Never stored on the item. */
public interface RepairSelection {
    int BUTTON = 84;

    int ancient$target();
    List<AnvilRepairs.Quote> ancient$quotes();

    static int selected(AnvilMenu menu) {
        return menu instanceof RepairSelection repair ? repair.ancient$target() : -1;
    }

    static List<AnvilRepairs.Quote> options(AnvilMenu menu) {
        return menu instanceof RepairSelection repair ? repair.ancient$quotes() : List.of();
    }

    static boolean repairPair(ItemStack input, ItemStack supply) {
        return !supply.isEmpty() && AnvilRepairs.accepts(input)
            && (!supply.is(Items.ENCHANTED_BOOK) || Equipment.isEquipment(input));
    }

    /** Match vanilla's text field. An untouched named item retains its styled component. */
    static int rename(ItemStack input, ItemStack result, String name) {
        if (name == null || name.equals(input.getHoverName().getString())) return 0;
        if (StringUtil.isBlank(name)) {
            if (!input.has(DataComponents.CUSTOM_NAME)) return 0;
            result.remove(DataComponents.CUSTOM_NAME);
        } else {
            result.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        }
        return 1;
    }

    /** NeoForge also allows standalone anvil recipe queries without a currently open menu. */
    static void update(AnvilUpdateEvent event) {
        ItemStack left = event.getLeft(), right = event.getRight();
        if (!repairPair(left, right)) return;
        AnvilRepairs.Quote quote = null;
        if (event.getPlayer().containerMenu instanceof AnvilMenu menu
                && menu.getSlot(0).getItem() == left && menu.getSlot(1).getItem() == right) {
            for (var q : options(menu)) if (q.index() == selected(menu)) quote = q;
        } else {
            var quotes = AnvilRepairs.options(event.getPlayer(), left, right);
            if (!quotes.isEmpty()) quote = quotes.getFirst();
        }
        if (quote == null || !quote.current(event.getPlayer()) || quote.units() <= 0 || quote.result().isEmpty()) {
            event.setCanceled(true);
            return;
        }
        ItemStack result = quote.result().copy();
        event.setCost(rename(left, result, event.getName()));
        event.setOutput(result);
        event.setMaterialCost(quote.units());
    }
}
