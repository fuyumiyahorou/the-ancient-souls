package dev.theancientsouls.realms;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentEvents;
import dev.theancientsouls.guide.Milestone;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class RealmRunes {
    private static final ResourceKey<Enchantment> BRINE = rune("brine_echo");
    private static final ResourceKey<Enchantment> QUENCH = rune("quench_edge");
    private static final ResourceKey<Enchantment> RIFT = rune("rift_sight");
    private static final List<ResourceKey<Enchantment>> RUNES = List.of(BRINE, QUENCH, RIFT);
    private static final String KEY = "realm_runes";
    private static final String BOOKS = "pinnacle_books";
    private static final String REVISION = "pinnacle_revision";
    private static final String ADVANCED_BOOKS = "advanced_books", ADVANCED_REVISION = "advanced_revision";
    private static final String MIGRATED = "advanced_books_migrated";
    private static final List<ResourceKey<Enchantment>> PREVIOUS = List.of(rune("advanced_sharpness"),
            rune("advanced_power"),rune("advanced_efficiency"),rune("advanced_protection"),rune("advanced_unbreaking"));
    private static final int ALL = (1 << RUNES.size()) - 1;

    private RealmRunes() {}

    private static ResourceKey<Enchantment> rune(String name) {
        return ResourceKey.create(Registries.ENCHANTMENT, ResourceLocation.fromNamespaceAndPath(MOD_ID, name));
    }

    public static ItemStack book(ServerLevel level, int kind) {
        if (kind < 1 || kind > RUNES.size()) throw new IllegalArgumentException("Unknown realm " + kind);
        var key = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(RUNES.get(kind - 1));
        var contents = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        contents.set(key, 1);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, contents.toImmutable());
        return book;
    }

    public static int learned(Player player) {
        return PlayerState.permanent(player).getInt(KEY) & ALL;
    }

    public static long revision(Player player) {
        var data=PlayerState.permanent(player);
        return data.getLong(REVISION)+data.getLong(ADVANCED_REVISION);
    }

    private static int legacyBit(Holder<Enchantment> key) {
        for (int i=0; i<RUNES.size(); i++) {
            if (key.is(RUNES.get(i))) return 1 << i;
        }
        return 0;
    }

    public static boolean knows(Player player, Holder<Enchantment> key) {
        var data = PlayerState.permanent(player);
        String bookKey=RuneTiers.ADVANCED.equals(RuneTiers.tier(key)) ? ADVANCED_BOOKS : BOOKS;
        return (data.getInt(KEY) & legacyBit(key)) != 0 || (data.contains(bookKey, Tag.TAG_COMPOUND)
            && data.getCompound(bookKey).getBoolean(key.getRegisteredName()));
    }

    public static boolean candidate(Player player, Holder<Enchantment> key) {
        return candidate(player,key,15);
    }

    public static boolean candidate(Player player, Holder<Enchantment> key, int power) {
        return switch (RuneTiers.tier(key)) {
            case RuneTiers.PINNACLE -> knows(player,key);
            case RuneTiers.ADVANCED -> power >= RuneTiers.ADVANCED_POWER && knows(player,key);
            default -> key.is(EnchantmentTags.IN_ENCHANTING_TABLE);
        };
    }

    /** Call only after an actual transfer. A displayed offer, ledger or enchanted weapon is not a book. */
    public static void observe(Player player, ItemStack stack) {
        if (!(player instanceof ServerPlayer server) || !stack.is(Items.ENCHANTED_BOOK) || stack.getCount()!=1
                || !server.isAlive() || server.isSpectator()) return;
        var contents = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (var enchantment : contents.keySet()) {
            if (learn(server,enchantment)) server.displayClientMessage(Component.translatable("realm_runes." + MOD_ID + ".learned",
                enchantment.value().description()).withStyle(ChatFormatting.GOLD), false);
        }
    }

    private static boolean learn(ServerPlayer player,Holder<Enchantment> key) {
        String tier=RuneTiers.tier(key);
        boolean advanced=RuneTiers.ADVANCED.equals(tier);
        if ((!advanced && !RuneTiers.PINNACLE.equals(tier)) || knows(player,key)) return false;
        var data=PlayerState.permanent(player);
        String books=advanced ? ADVANCED_BOOKS : BOOKS;
        String revision=advanced ? ADVANCED_REVISION : REVISION;
        int bit=legacyBit(key);
        if (bit!=0) data.putInt(KEY,data.getInt(KEY)|bit);
        if (!data.contains(books,Tag.TAG_COMPOUND)) data.put(books,new CompoundTag());
        data.getCompound(books).putBoolean(key.getRegisteredName(),true);
        data.putLong(revision,data.getLong(revision)+1);
        return true;
    }

    /** Before per-book learning the guide recorded only that some Advanced book was held.
     * That evidence preserves the five formerly shelf-only entries, never later additions.
     * Otherwise recover just the old IDs on the owner's actual gear, including broken parts.
     * A ledger, a preview, or gear received after the first login is never a learning source. */
    private static void migrate(ServerPlayer player) {
        var data=PlayerState.permanent(player);
        if (data.getBoolean(MIGRATED)) return;
        if (Milestone.ADVANCED.done(player)) {
            var registry=player.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            for (var id:PREVIOUS) registry.getHolder(id).ifPresent(key->learn(player,key));
        } else {
            var inventory=player.getInventory();
            for (int i=0;i<inventory.getContainerSize();i++) {
                var stack=inventory.getItem(i);
                if (!Equipment.isEquipment(stack) && !Enchanting.isPart(stack)) continue;
                recover(player,stack);
                for (var part:EquipmentEvents.installedParts(stack).nonEmptyItems()) recover(player,part);
            }
        }
        data.putBoolean(MIGRATED,true);
    }

    private static void recover(ServerPlayer player,ItemStack item) {
        for (var key:item.getTagEnchantments().keySet())
            if (key.unwrapKey().filter(PREVIOUS::contains).isPresent()) learn(player,key);
    }

    @SubscribeEvent public static void pickup(ItemEntityPickupEvent.Post event) {
        if (event.getOriginalStack().getCount() > event.getCurrentStack().getCount())
            observe(event.getPlayer(), event.getOriginalStack());
    }

    @SubscribeEvent public static void trade(TradeWithVillagerEvent event) {
        observe(event.getEntity(), event.getMerchantOffer().getResult());
    }

    @SubscribeEvent public static void craft(PlayerEvent.ItemCraftedEvent event) {
        observe(event.getEntity(), event.getCrafting());
    }

    private record Possession(ServerPlayer player) implements ContainerListener {
        @Override public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
            if (stack.is(Items.ENCHANTED_BOOK) && menu.getSlot(slot).container == player.getInventory())
                observe(player, menu.getSlot(slot).getItem());
            // The cursor is already in the player's possession even if the next click
            // transfers the book straight into another container without using an inventory slot.
            if (menu==player.containerMenu && menu.getCarried().is(Items.ENCHANTED_BOOK))
                observe(player,menu.getCarried());
        }
        @Override public void dataChanged(AbstractContainerMenu menu, int index, int value) {}
    }

    @SubscribeEvent public static void opened(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer p)
            event.getContainer().addSlotListener(new Possession(p));
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            migrate(p);
            watch(p);
        }
    }

    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) watch(p);
    }

    private static void watch(ServerPlayer p) {
        scan(p);
        p.inventoryMenu.addSlotListener(new Possession(p));
    }

    // Stagger checks for direct mod inventory writes while another screen is open.
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && (p.tickCount+p.getId()) % 40 == 0) scan(p);
    }

    private static void scan(ServerPlayer p) {
        var inventory = p.getInventory();
        for (int i=0; i<inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (stack.is(Items.ENCHANTED_BOOK)) observe(p,stack);
        }
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var contents = stack.is(Items.ENCHANTED_BOOK)
            ? stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY) : stack.getTagEnchantments();
        if (contents.isEmpty()) return;
        for (var key : contents.keySet()) for (var rune : RUNES) {
            if (key.is(rune)) event.getToolTip().add(Component.translatable("realm_runes." + MOD_ID + "."
                + rune.location().getPath()).withStyle(ChatFormatting.AQUA));
        }
    }
}
