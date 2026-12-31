package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Shared between encounter rewards and the expedition accessory recipes. */
public final class ExpeditionItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> ECHO_SHARD = ITEMS.registerSimpleItem("echo_shard");
    public static final DeferredItem<Item> SPIRE_SEAL = ITEMS.registerSimpleItem("spire_seal", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> EARTH_SOUL_SEAL = ITEMS.registerSimpleItem("earth_soul_seal", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> INFERNAL_SOUL_SEAL = ITEMS.registerSimpleItem("infernal_soul_seal", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> VOID_SOUL_SEAL = ITEMS.registerSimpleItem("void_soul_seal", new Item.Properties().fireResistant());

    private ExpeditionItems() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                event.accept(ECHO_SHARD.get());
                event.accept(SPIRE_SEAL.get());
                event.accept(EARTH_SOUL_SEAL.get());
                event.accept(INFERNAL_SOUL_SEAL.get());
                event.accept(VOID_SOUL_SEAL.get());
            }
        });
    }
}
