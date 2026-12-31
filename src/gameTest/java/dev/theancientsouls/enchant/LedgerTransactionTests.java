package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.core.Holder;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LedgerTransactionTests {
    private static final String BATCH = "ledger_transactions";
    private static final String DATA = TheAncientSouls.MOD_ID + ":runes";

    private static ServerPlayer player(GameTestHelper test) {
        var server = test.getLevel().getServer();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-ld-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        return player;
    }

    private static void finish(ServerPlayer player) {
        if (!player.hasDisconnected()) {
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
            player.disconnect();
        }
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static Holder<Enchantment> key(GameTestHelper test, net.minecraft.resources.ResourceKey<Enchantment> id) {
        return test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(id);
    }

    private static ItemStack book(Holder<Enchantment> first, int firstLevel,
                                  Holder<Enchantment> second, int secondLevel) {
        var stack = new ItemStack(Items.ENCHANTED_BOOK);
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(first, firstLevel);
        if (second != null) runes.set(second, secondLevel);
        EnchantmentHelper.setEnchantments(stack, runes.toImmutable());
        return stack;
    }

    private static Ledger open(ServerPlayer player) {
        Ledger.use(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        return (Ledger) player.containerMenu;
    }

    private static void write(ItemStack ledger, CompoundTag entries) {
        CustomData.update(DataComponents.CUSTOM_DATA, ledger, tag -> tag.put(DATA, entries));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void splitsBookAndKeepsSameRuneAtDifferentLevels(GameTestHelper test) {
        var player = player(test);
        try {
            var sharp = key(test, Enchantments.SHARPNESS);
            var unbreaking = key(test, Enchantments.UNBREAKING);
            var ledger = Enchanting.LEDGER.toStack();
            player.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            player.setItemInHand(InteractionHand.OFF_HAND, book(sharp, 3, unbreaking, 2));
            var menu = open(player);
            test.assertTrue(player.getOffhandItem().isEmpty() && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#3") == 1
                && Ledger.read(ledger).getInt(unbreaking.getRegisteredName() + "#2") == 1,
                "multi-rune book did not split into exact levelled entries");
            test.assertTrue(Ledger.add(ledger, sharp, 2), "second level of the same rune was rejected");
            int stale = menu.request(0);
            var beforeRefresh = Ledger.read(ledger);
            menu.clickMenuButton(player, stale);
            test.assertTrue(beforeRefresh.equals(Ledger.read(ledger)) && menu.revision() != stale >>> 16,
                "changed ledger paid out a stale catalog entry or failed to refresh");
            test.assertTrue(Ledger.catalog(player, Ledger.read(ledger)).size() == 3,
                "rune identity collapsed distinct enchantment levels");
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK));
            test.assertTrue(menu.clickMenuButton(player, menu.request(0)), "level two page could not be withdrawn");
            var output = player.getInventory().getItem(1);
            test.assertTrue(output.is(Items.ENCHANTED_BOOK)
                && EnchantmentHelper.getEnchantmentsForCrafting(output).getLevel(sharp) == 2
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#3") == 1,
                "withdrawal took the wrong level or touched the other page");
        } finally {
            finish(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void mixedNamespaceBookNeverUpgradesInStorageOrReplaysAfterReopening(GameTestHelper test) {
        var player = player(test);
        try {
            var vanilla = key(test,Enchantments.SHARPNESS);
            var custom = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("compat_test","sharpness")).orElseThrow();
            var ledger = Enchanting.LEDGER.toStack();
            Ledger.add(ledger,custom,2);
            player.setItemInHand(InteractionHand.MAIN_HAND,ledger);
            player.setItemInHand(InteractionHand.OFF_HAND,book(custom,2,vanilla,2));
            var original = open(player);
            var inventory = Ledger.read(ledger);
            test.assertTrue(player.getOffhandItem().isEmpty() && inventory.size()==2
                && inventory.getInt("compat_test:sharpness#2")==2 && inventory.getInt("minecraft:sharpness#2")==1,
                "mixed namespaces merged, gained a rank, or the source book survived");
            int old = original.request(0);
            player.closeContainer();
            player.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.BOOK,2));
            // Force the same container id vanilla will eventually reuse, with identical page ordering.
            var next = new Ledger(original.containerId,player.getInventory());
            player.containerMenu = next;
            test.assertTrue(!next.clickMenuButton(player,old) && player.getOffhandItem().getCount()==2
                && Ledger.read(ledger).equals(inventory), "delayed request escaped its original menu");
            int current = next.request(0);
            test.assertTrue(next.clickMenuButton(player,current) && !next.clickMenuButton(player,current)
                && player.getOffhandItem().getCount()==1, "withdrawal charged more than one ordinary book");
            var result = EnchantmentHelper.getEnchantmentsForCrafting(player.getInventory().getItem(1));
            test.assertTrue(result.size()==1 && result.getLevel(custom)==2
                && Ledger.read(ledger).getInt("compat_test:sharpness#2")==1
                && Ledger.read(ledger).getInt("minecraft:sharpness#2")==1, "wrong namespace or level withdrawn");
        } finally {
            finish(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void overflowOrCorruptLedgerRejectsEntireDeposit(GameTestHelper test) {
        var player = player(test);
        try {
            var sharp = key(test, Enchantments.SHARPNESS);
            var unbreaking = key(test, Enchantments.UNBREAKING);
            var ledger = Enchanting.LEDGER.toStack();
            player.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            var incoming = book(sharp, 3, unbreaking, 2);
            player.setItemInHand(InteractionHand.OFF_HAND, incoming);
            var data = new CompoundTag();
            data.putInt(sharp.getRegisteredName() + "#3", Integer.MAX_VALUE);
            data.putInt("missing_mod:retired#5", 7);
            write(ledger, data);
            var before = ledger.copy();
            var paid = incoming.copy();
            Ledger.use(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
            test.assertTrue(ItemStack.matches(ledger, before) && ItemStack.matches(player.getOffhandItem(), paid)
                && Ledger.read(ledger).getInt("missing_mod:retired#5") == 7,
                "overflow deposited one rune, consumed the book or erased unknown inventory");
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
            data.putInt(sharp.getRegisteredName() + "#3", -1);
            write(ledger, data);
            before = ledger.copy();
            Ledger.use(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
            test.assertTrue(ItemStack.matches(ledger, before) && ItemStack.matches(player.getOffhandItem(), paid),
                "damaged count permitted a partial deposit");
        } finally {
            finish(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fullInventoryAndOldVersionNeverSpendASecondBook(GameTestHelper test) {
        var player = player(test);
        try {
            var sharp = key(test, Enchantments.SHARPNESS);
            var ledger = Enchanting.LEDGER.toStack();
            test.assertTrue(Ledger.add(ledger, sharp, 4) && Ledger.add(ledger, sharp, 4), "setup pages failed");
            var entries = Ledger.read(ledger);
            entries.putInt("missing_mod:retired#5", 7);
            write(ledger, entries);
            player.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            for (int i = 1; i < 36; i++) player.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK, 2));
            var menu = open(player);
            int old = menu.request(0);
            menu.clicked(0, 0, ClickType.PICKUP, player);
            test.assertTrue(Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#4") == 2
                && player.getOffhandItem().getCount() == 2,
                "legacy display-slot click bypassed the versioned request");
            test.assertTrue(!menu.clickMenuButton(player, old)
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#4") == 2
                && player.getOffhandItem().getCount() == 2,
                "full bag spent a book or a stored rune");
            player.getInventory().setItem(1, ItemStack.EMPTY);
            test.assertTrue(menu.clickMenuButton(player, menu.request(0))
                && player.getInventory().getItem(1).is(Items.ENCHANTED_BOOK)
                && player.getOffhandItem().getCount() == 1,
                "open inventory slot did not receive exactly one page");
            test.assertTrue(!menu.clickMenuButton(player, old)
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#4") == 1,
                "replayed old version spent a second page");
            test.assertTrue(menu.clickMenuButton(player, menu.request(0))
                && player.getOffhandItem().is(Items.ENCHANTED_BOOK)
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#4") == 0
                && Ledger.read(ledger).getInt("missing_mod:retired#5") == 7,
                "one remaining payment book could not be replaced in the offhand");
        } finally {
            finish(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectsNamedPaymentCustomDataAndCarriedCursor(GameTestHelper test) {
        var player = player(test);
        try {
            var sharp = key(test, Enchantments.SHARPNESS);
            var ledger = Enchanting.LEDGER.toStack();
            Ledger.add(ledger, sharp, 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            var menu = open(player);
            var named = new ItemStack(Items.BOOK);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Keep"));
            player.setItemInHand(InteractionHand.OFF_HAND, named);
            test.assertTrue(!menu.clickMenuButton(player, menu.request(0))
                && ItemStack.matches(player.getOffhandItem(), named), "named payment book was consumed");
            var tagged = new ItemStack(Items.BOOK);
            CustomData.update(DataComponents.CUSTOM_DATA, tagged, tag -> tag.putInt("owner", 1));
            player.setItemInHand(InteractionHand.OFF_HAND, tagged);
            test.assertTrue(!menu.clickMenuButton(player, menu.request(0))
                && ItemStack.matches(player.getOffhandItem(), tagged), "custom-data book was consumed");
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK));
            menu.setCarried(new ItemStack(Items.DIRT));
            test.assertTrue(!menu.clickMenuButton(player, menu.request(0))
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#3") == 1,
                "occupied cursor allowed a withdrawal");
            menu.setCarried(ItemStack.EMPTY);
            menu.clicked(0, 0, ClickType.PICKUP, player);
            test.assertTrue(Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#3") == 1
                && player.getOffhandItem().is(Items.BOOK), "unversioned click took a page");
        } finally {
            finish(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void malformedRootAndCountRemainByteForByteUntouched(GameTestHelper test) {
        var player = player(test);
        try {
            var sharp = key(test, Enchantments.SHARPNESS);
            var ledger = Enchanting.LEDGER.toStack();
            player.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            player.setItemInHand(InteractionHand.OFF_HAND, book(sharp, 3, null, 0));
            CustomData.update(DataComponents.CUSTOM_DATA, ledger, tag -> tag.putString(DATA, "not a compound"));
            var old = ledger.copy();
            var book = player.getOffhandItem().copy();
            test.assertTrue(!Ledger.add(ledger, sharp, 3), "malformed root was silently repaired");
            Ledger.use(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
            test.assertTrue(ItemStack.matches(ledger, old) && ItemStack.matches(player.getOffhandItem(), book),
                "malformed root changed during failed deposit");
            var entries = new CompoundTag();
            entries.putLong(sharp.getRegisteredName() + "#3", 2L);
            write(ledger, entries);
            old = ledger.copy();
            test.assertTrue(!Ledger.add(ledger, sharp, 3), "long-valued count was truncated to int");
            Ledger.use(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
            test.assertTrue(ItemStack.matches(ledger, old) && ItemStack.matches(player.getOffhandItem(), book),
                "malformed count changed during failed deposit");
        } finally {
            finish(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void foreignClosedOrReplacedMenuCannotWithdraw(GameTestHelper test) {
        var owner = player(test);
        var other = player(test);
        try {
            var sharp = key(test, Enchantments.SHARPNESS);
            var ledger = Enchanting.LEDGER.toStack();
            Ledger.add(ledger, sharp, 3);
            owner.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK));
            var menu = open(owner);
            int action = menu.request(0);
            other.setItemInHand(InteractionHand.MAIN_HAND, Enchanting.LEDGER.toStack());
            other.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK));
            test.assertTrue(!menu.clickMenuButton(other, action)
                && other.getOffhandItem().is(Items.BOOK), "another player withdrew the owner's rune");
            var replacement = Enchanting.LEDGER.toStack();
            owner.setItemInHand(InteractionHand.MAIN_HAND, replacement);
            test.assertTrue(!menu.clickMenuButton(owner, action)
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#3") == 1,
                "replacing the held ledger let an old menu pay out");
            owner.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            owner.closeContainer();
            test.assertTrue(!menu.clickMenuButton(owner, action) && owner.getOffhandItem().is(Items.BOOK),
                "closed menu paid out a page");
            menu = open(owner);
            action = menu.request(0);
            owner.disconnect();
            test.assertTrue(!menu.clickMenuButton(owner, action)
                && Ledger.read(ledger).getInt(sharp.getRegisteredName() + "#3") == 1,
                "disconnected player withdrew from an abandoned menu");
        } finally {
            finish(other);
            finish(owner);
        }
        test.succeed();
    }
}
