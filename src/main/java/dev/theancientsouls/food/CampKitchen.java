package dev.theancientsouls.food;

import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A modest vegetable meal for travel, made with ordinary crafting ingredients. */
public final class CampKitchen {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> SOUP = ITEMS.registerSimpleItem("pumpkin_soup",
            new Item.Properties().stacksTo(1).food(new FoodProperties.Builder()
                    .nutrition(6).saturationModifier(0.5f).usingConvertsTo(Items.BOWL).build()));

    private CampKitchen() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(CampKitchen::creative);
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) event.accept(SOUP.get());
    }
}
