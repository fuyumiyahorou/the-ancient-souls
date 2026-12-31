package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import javax.annotation.Nullable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class WitherSpoils {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> WITHER_MARROW=material("wither_marrow");
    public static final DeferredItem<Item> INFERNAL_HEART=material("infernal_heart");
    public static final DeferredItem<Item> VOID_LENS=material("void_lens");

    private WitherSpoils() {}

    private static DeferredItem<Item> material(String name) {
        return ITEMS.registerSimpleItem(name,new Item.Properties().fireResistant());
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS)
                for (var prize:Prize.values()) event.accept(prize.item.get());
        });
    }

    enum Prize {
        EARTH("wither",WITHER_MARROW,"advanced_curse_slayer"),
        INFERNAL("wither_nether",INFERNAL_HEART,"pinnacle_curse_slayer"),
        VOID("wither_end",VOID_LENS,"pinnacle_ender_slayer");

        final String origin;
        final DeferredItem<Item> item;
        final String enchantment;

        Prize(String origin,DeferredItem<Item> item,String enchantment) {
            this.origin=origin;
            this.item=item;
            this.enchantment=enchantment;
        }

        ItemStack book(ServerLevel level) {
            var key=ResourceKey.create(Registries.ENCHANTMENT,ResourceLocation.fromNamespaceAndPath(MOD_ID,enchantment));
            var holder=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(key);
            if (holder.isEmpty()) return ItemStack.EMPTY;
            var contents=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            contents.set(holder.get(),1);
            var book=new ItemStack(Items.ENCHANTED_BOOK);
            book.set(DataComponents.STORED_ENCHANTMENTS,contents.toImmutable());
            return book;
        }
    }

    /** Stable source for distinct-origin recipes. Counts and renamed items cannot change the source. */
    @Nullable
    public static String source(ItemStack stack) {
        for (var prize:Prize.values()) if (stack.is(prize.item.get())) return prize.origin;
        return null;
    }

    /** Called once by ThreatLedger after participation and loot checks, even on repeat kills. */
    public static void reward(LivingEntity defeated) {
        if (!(defeated instanceof WitherBoss boss) || !(boss.level() instanceof ServerLevel level)) return;
        var identity=BossIdentities.of(boss);
        if (identity==null) return;
        for (var prize:Prize.values()) {
            if (!prize.origin.equals(identity.id())) continue;
            SealDrop.place(level,boss,null,new ItemStack(prize.item.get(),2));
            var book=prize.book(level);
            if (!book.isEmpty()) SealDrop.place(level,boss,null,book);
            return;
        }
    }
}
