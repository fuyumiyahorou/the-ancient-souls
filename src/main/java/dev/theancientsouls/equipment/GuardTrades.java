package dev.theancientsouls.equipment;

import java.util.Optional;
import java.util.function.Supplier;
import dev.theancientsouls.materials.Materials;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class GuardTrades {
    private GuardTrades() {}

    static final VillagerTrades.ItemListing GUARD = (seller, random) -> new MerchantOffer(
            new ItemCost(Items.EMERALD, 3), Optional.empty(), Equipment.guard("iron"), 12, 5, .05F);
    static final VillagerTrades.ItemListing SPEAR = sell(5, () -> Equipment.head("spear", "iron"));
    static final VillagerTrades.ItemListing KNIFE = sell(4, () -> Equipment.head("dagger", "bronze"));
    static final VillagerTrades.ItemListing LIGHT = sell(2, () -> new ItemStack(Items.BAMBOO, 4));
    static final VillagerTrades.ItemListing HEAVY = sell(6, () -> WeaponGrip.create("steel_grip"));
    static final VillagerTrades.ItemListing SINEW = sell(3, () -> Materials.SINEW.toStack());
    static final VillagerTrades.ItemListing BOOK = (seller, random) -> {
        var book = GearPolicy.advanced(seller.level(), "efficiency", ItemStack.EMPTY);
        return book.isEmpty() ? null : new MerchantOffer(new ItemCost(Items.EMERALD, 28),
                Optional.of(new ItemCost(Items.BOOK)), book, 2, 15, .2F);
    };

    private static VillagerTrades.ItemListing sell(int cost, Supplier<ItemStack> item) {
        return (seller, random) -> new MerchantOffer(new ItemCost(Items.EMERALD, cost),
                Optional.empty(), item.get(), 6, 5, .05F);
    }

    @SubscribeEvent
    public static void weaponsmith(VillagerTradesEvent event) {
        var pool = event.getTrades();
        if (event.getType() == VillagerProfession.WEAPONSMITH) {
            pool.get(2).add(GUARD);
            pool.get(2).add(KNIFE);
            pool.get(3).add(SPEAR);
        } else if (event.getType() == VillagerProfession.ARMORER) {
            pool.get(1).add(LIGHT);
            pool.get(3).add(HEAVY);
        } else if (event.getType() == VillagerProfession.LEATHERWORKER) {
            pool.get(2).add(SINEW);
        } else if (event.getType() == VillagerProfession.LIBRARIAN) {
            pool.get(5).add(BOOK);
        }
    }
}
