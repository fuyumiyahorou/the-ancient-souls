package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.enchant.Ledger.Action;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class LedgerConversionTests {
    private static final String BATCH = "ledger_transactions";
    private static final String SHARP = "minecraft:sharpness#";
    private static final String OTHER = "compat_test:sharpness#";

    private static ServerPlayer join(GameTestHelper test, CompoundTag stock) {
        var level = test.getLevel();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "rune-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        var ledger = Enchanting.LEDGER.toStack();
        CustomData.update(DataComponents.CUSTOM_DATA, ledger, tag -> {
            tag.put(MOD_ID + ":runes", stock.copy());
            tag.putString("other_data", "preserve");
        });
        player.setItemInHand(InteractionHand.MAIN_HAND, ledger);
        Ledger.use(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        return player;
    }

    private static void leave(ServerPlayer p) {
        p.closeContainer();
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static int index(ServerPlayer p, String id) {
        var entries = Ledger.catalog(p, Ledger.read(p.getMainHandItem()));
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).id().equals(id)) return i;
        throw new AssertionError("missing ledger entry " + id);
    }

    // Exercise the signed VarInt and the normal server-side container check.
    private static void send(ServerPlayer p, int action) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var codec = ServerboundContainerButtonClickPacket.STREAM_CODEC;
            codec.encode(buf, new ServerboundContainerButtonClickPacket(p.containerMenu.containerId, action));
            codec.decode(buf).handle(p.connection);
        } finally {
            buf.release();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fullBagFreeRoundTrip(GameTestHelper test) {
        var stock = new CompoundTag();
        stock.putInt(SHARP + 5, 3);
        stock.putInt(SHARP + 6, 9);
        stock.putInt(OTHER + 2, 1);
        stock.putInt("missing_mod:retired#255", 27);
        var p = join(test, stock);
        try {
            var menu = (Ledger) p.containerMenu;
            var ledger = p.getMainHandItem();
            var before = ledger.copy();
            for (int i = 1; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Items.LAPIS_LAZULI, 2));
            p.experienceLevel = 7;
            p.totalExperience = 91;
            var row = index(p, SHARP + 5);
            var plan = Ledger.conversion(Ledger.catalog(p, stock).get(row), stock, Action.MERGE);
            test.assertTrue(plan.reason() == null && plan.cost() == 2 && plan.prior() == 9 && plan.gain() == 1
                    && plan.level() == 6 && ItemStack.matches(ledger, before), "preview changed inventory or counts");
            int merge = menu.request(row, Action.MERGE);
            send(p, merge);
            send(p, merge);
            var merged = stock.copy();
            merged.putInt(SHARP + 5, 1);
            merged.putInt(SHARP + 6, 10);
            test.assertTrue(Ledger.read(ledger).equals(merged), "merge ignored workshop cap or ran twice");
            int split = menu.request(index(p, SHARP + 6), Action.SPLIT);
            send(p, split);
            send(p, split);
            send(p, merge);
            test.assertTrue(ItemStack.matches(ledger, before) && p.getOffhandItem().isEmpty()
                    && p.getInventory().countItem(Items.LAPIS_LAZULI) == 70 && p.experienceLevel == 7
                    && p.totalExperience == 91, "round trip spent resources, changed unknown data or revived a quote");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    private static void reject(GameTestHelper test, ServerPlayer p, String id, Action action) {
        var menu = (Ledger) p.containerMenu;
        int row = index(p, id), revision = menu.revision();
        var before = p.getMainHandItem().copy();
        var data = Ledger.read(before);
        var preview = Ledger.conversion(Ledger.catalog(p, data).get(row), data, action);
        test.assertTrue(preview.reason() != null && !menu.clickMenuButton(p, menu.request(row, action))
                && ItemStack.matches(p.getMainHandItem(), before) && menu.revision() == revision,
                "non-atomic rejection or missing reason for " + action + " " + id);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void conversionBoundsAndOverflow(GameTestHelper test) {
        var stock = new CompoundTag();
        stock.putInt(OTHER + 1, 1);
        stock.putInt(OTHER + 2, 1);
        stock.putInt(OTHER + 3, 2);
        stock.putInt(SHARP + 1, 2);
        stock.putInt(SHARP + 2, Integer.MAX_VALUE);
        stock.putInt(SHARP + 3, 1);
        stock.putInt(SHARP + 4, Integer.MAX_VALUE - 1);
        stock.putInt(SHARP + 5, 1);
        stock.putInt(SHARP + 6, Integer.MAX_VALUE - 2);
        stock.putInt(SHARP + 7, 1);
        stock.putInt(SHARP + 10, 2);
        stock.putInt(SHARP + 255, 2);
        var p = join(test, stock);
        try {
            reject(test, p, OTHER + 1, Action.SPLIT);
            reject(test, p, OTHER + 2, Action.MERGE);
            reject(test, p, OTHER + 3, Action.MERGE);
            reject(test, p, SHARP + 10, Action.MERGE);
            reject(test, p, SHARP + 255, Action.MERGE);
            reject(test, p, SHARP + 255, Action.SPLIT);
            reject(test, p, SHARP + 1, Action.MERGE);
            reject(test, p, SHARP + 3, Action.SPLIT);
            reject(test, p, SHARP + 5, Action.SPLIT);
            var menu = (Ledger) p.containerMenu;
            send(p, menu.request(index(p, SHARP + 7), Action.SPLIT));
            stock.remove(SHARP + 7);
            stock.putInt(SHARP + 6, Integer.MAX_VALUE);
            test.assertTrue(Ledger.read(p.getMainHandItem()).equals(stock), "exact-limit split failed");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void quoteBelongsToPlayerAndSnapshot(GameTestHelper test) {
        var stock = new CompoundTag();
        stock.putInt(SHARP + 2, 2);
        var p = join(test, stock);
        var other = join(test, stock);
        try {
            var menu = (Ledger) p.containerMenu;
            int quote = menu.request(0, Action.MERGE);
            send(other, quote);
            test.assertTrue(!menu.clickMenuButton(other, quote) && Ledger.read(other.getMainHandItem()).equals(stock),
                    "another player converted this quote");
            var ledger = p.getMainHandItem();
            p.setItemInHand(InteractionHand.MAIN_HAND, ledger.copy());
            test.assertTrue(!menu.clickMenuButton(p, quote), "identical replacement accepted");
            p.setItemInHand(InteractionHand.MAIN_HAND, ledger);
            menu.setCarried(new ItemStack(Items.BOOK));
            test.assertTrue(!menu.clickMenuButton(p, quote), "occupied cursor accepted");
            menu.setCarried(ItemStack.EMPTY);
            var sharp = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            Ledger.add(ledger, sharp, 1);
            stock.putInt(SHARP + 1, 1);
            test.assertTrue(!menu.clickMenuButton(p, quote) && !menu.clickMenuButton(p, quote)
                    && Ledger.read(ledger).equals(stock), "old index converted the wrong row");
            int refreshed = menu.request(index(p, SHARP + 2), Action.MERGE);
            p.closeContainer();
            var reopened = new Ledger(menu.containerId, p.getInventory());
            p.containerMenu = reopened;
            test.assertTrue(!reopened.clickMenuButton(p, refreshed) && !menu.clickMenuButton(p, refreshed)
                    && !reopened.clickMenuButton(p, -1) && !reopened.clickMenuButton(p, reopened.request(0xffff, Action.SPLIT))
                    && Ledger.read(ledger).equals(stock), "reopened or invalid action mutated ledger");
        } finally {
            leave(other);
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void convertThenUseLegacyWithdrawal(GameTestHelper test) {
        var stock = new CompoundTag();
        stock.putInt(SHARP + 2, 2);
        var p = join(test, stock);
        try {
            var menu = (Ledger) p.containerMenu;
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK, 2));
            int stale = menu.request(0);
            send(p, menu.request(0, Action.MERGE));
            send(p, stale);
            test.assertTrue(Ledger.read(p.getMainHandItem()).getInt(SHARP + 3) == 1
                    && p.getOffhandItem().getCount() == 2, "conversion spent a book or allowed a stale withdrawal");
            send(p, menu.request(0, Action.SPLIT));
            test.assertTrue(Ledger.read(p.getMainHandItem()).equals(stock) && p.getOffhandItem().getCount() == 2,
                    "split failed to restore level II");
            int take = menu.request(0);
            send(p, take);
            send(p, take);
            var sharp = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            test.assertTrue(EnchantmentHelper.getEnchantmentsForCrafting(p.getInventory().getItem(1)).getLevel(sharp) == 2
                    && Ledger.read(p.getMainHandItem()).getInt(SHARP + 2) == 1 && p.getOffhandItem().getCount() == 1,
                    "legacy withdrawal no longer charges one book for one rune");
        } finally {
            leave(p);
        }
        test.succeed();
    }
}
