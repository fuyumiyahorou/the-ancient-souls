package dev.theancientsouls.traits;

import java.util.List;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Standalone, swappable armor linings. Their wear stays on the piece when removed. */
public final class Linings extends Item {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Linings> FUR = ITEMS.register("fur_lining", () -> new Linings(320));
    public static final DeferredItem<Linings> MESH = ITEMS.register("mesh_lining", () -> new Linings(160));
    public static final DeferredItem<Linings> ADAPTIVE = ITEMS.register("adaptive_lining", () -> new Linings(480));
    public static final DeferredItem<Linings> BASTION = ITEMS.register("bastion_lining", () -> new Linings(420));
    public static final DeferredItem<Linings> CURRENT = ITEMS.register("current_lining", () -> new Linings(380));

    private Linings(int durability) {
        super(new Item.Properties().durability(durability).setNoRepair());
    }

    public static boolean isLining(ItemStack stack) { return stack.getItem() instanceof Linings; }

    public static List<ItemStack> options() {
        return List.of(FUR.toStack(), MESH.toStack(), ADAPTIVE.toStack(), BASTION.toStack(), CURRENT.toStack());
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) options().forEach(stack -> event.accept(stack));
        });
    }

    @Override public boolean canGrindstoneRepair(ItemStack stack) { return false; }
}
