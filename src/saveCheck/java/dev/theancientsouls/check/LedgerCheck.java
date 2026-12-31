package dev.theancientsouls.check;

import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.Ledger;
import dev.theancientsouls.enchant.LedgerScreen;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import static dev.theancientsouls.check.SaveCheck.expect;

final class LedgerCheck {
    private static final List<ResourceKey<Enchantment>> CONTENT = List.of(Enchantments.SHARPNESS,
            Enchantments.FORTUNE, Enchantments.THORNS, Enchantments.LOOTING,
            Enchantments.FIRE_ASPECT, Enchantments.UNBREAKING, Enchantments.PROTECTION,
            Enchantments.MULTISHOT, Enchantments.QUICK_CHARGE, Enchantments.SILK_TOUCH,
            Enchantments.EFFICIENCY, Enchantments.AQUA_AFFINITY, Enchantments.FEATHER_FALLING,
            Enchantments.DEPTH_STRIDER, Enchantments.KNOCKBACK, Enchantments.PUNCH,
            Enchantments.MENDING, Enchantments.POWER, Enchantments.SMITE);
    private static int elapsed;
    private static CompletableFuture<Void> result;
    private static CompletableFuture<Void> probe;
    private static ItemStack main, off;
    private static int duplicateRequest;
    private static int confirmationWait;
    private static int conversionMenu, previousRevision, xpLevel, xpTotal, lapis;
    private static CompoundTag two, three;

    static void open(ServerPlayer p) {
        elapsed = 0;
        confirmationWait = 0;
        result = probe = null;
        var registry = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        main = p.getMainHandItem().copy();
        off = p.getOffhandItem().copy();
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (var key : CONTENT) {
            var holder = registry.getHolderOrThrow(key);
            enchantments.set(holder, holder.value().getMaxLevel());
        }
        EnchantmentHelper.setEnchantments(book, enchantments.toImmutable());
        p.setItemInHand(InteractionHand.MAIN_HAND, Enchanting.LEDGER.toStack());
        p.setItemInHand(InteractionHand.OFF_HAND, book);
        Ledger.use(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
        expect(p.getOffhandItem().isEmpty(), "multi-book not deposited");
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BOOK, 3));
        p.containerMenu.broadcastChanges();
    }

    private static List<Button> rows(LedgerScreen screen) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.visible && b.getWidth() == 94 && b.getHeight() == 31).toList();
    }

    private static Button action(LedgerScreen screen, String key) {
        String text = net.minecraft.network.chat.Component.translatable("runes.the_ancient_souls." + key).getString();
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b -> b.visible && b.getMessage().getString().equals(text)).findFirst().orElseThrow();
    }

    private static Button cancel(LedgerScreen screen) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b -> b.visible && b.getMessage().equals(CommonComponents.GUI_CANCEL))
            .findFirst().orElseThrow();
    }

    private static void click(LedgerScreen screen, Button button) {
        expect(button.visible && button.active, "ledger button was not actionable");
        int x = button.getX() + button.getWidth() / 2;
        int y = button.getY() + button.getHeight() / 2;
        expect(screen.mouseClicked(x, y, 0), "ledger coordinate click was ignored");
        screen.mouseReleased(x, y, 0);
    }

    private static int sharpnessIndex(net.minecraft.world.entity.player.Player player) {
        var registry = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        String sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS).getRegisteredName();
        return CONTENT.stream().map(key -> registry.getHolderOrThrow(key).getRegisteredName())
            .sorted().toList().indexOf(sharp);
    }

    private static CompoundTag stock(Player player) {
        return player.getMainHandItem().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
            .copyTag().getCompound("the_ancient_souls:runes");
    }

    private static void unchanged(ServerPlayer player) {
        var data = stock(player);
        expect(data.getAllKeys().size() == 19 && data.getInt("minecraft:sharpness#5") == 1
                && player.getOffhandItem().getCount() == 3, "selection or cancellation spent a book");
    }

    private static void confirmed(ServerPlayer player) {
        var sharpness = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.SHARPNESS);
        long books = player.getInventory().items.stream().filter(i -> i.is(Items.ENCHANTED_BOOK)
            && EnchantmentHelper.getEnchantmentsForCrafting(i).getLevel(sharpness) == 5).count();
        expect(player.getOffhandItem().getCount() == 2 && books == 1
                && stock(player).getInt("minecraft:sharpness#5") == 0
                && stock(player).getAllKeys().size() == 18, "confirmation did not settle exactly once");
    }

    private static void depositPair(ServerPlayer p) {
        // Close from the server so no late close packet can dismiss the next menu.
        p.closeContainer();
        var payment = p.getOffhandItem();
        var sharpness = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        two = stock(p);
        two.putInt("minecraft:sharpness#2", 2);
        three = two.copy();
        three.remove("minecraft:sharpness#2");
        three.putInt("minecraft:sharpness#3", 1);
        for (int i = 1; i <= 2; i++) {
            var book = new ItemStack(Items.ENCHANTED_BOOK);
            var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            runes.set(sharpness, 2);
            EnchantmentHelper.setEnchantments(book, runes.toImmutable());
            p.setItemInHand(InteractionHand.OFF_HAND, book);
            Ledger.use(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
            expect(p.containerMenu instanceof Ledger && p.getOffhandItem().isEmpty()
                    && stock(p).getInt("minecraft:sharpness#2") == i, "level II deposit " + i);
            if (i == 1) p.closeContainer();
        }
        p.setItemInHand(InteractionHand.OFF_HAND, payment);
        p.containerMenu.broadcastChanges();
        conversionMenu = p.containerMenu.containerId;
        xpLevel = p.experienceLevel;
        xpTotal = p.totalExperience;
        lapis = p.getInventory().countItem(Items.LAPIS_LAZULI);
        verifyConversion(p, two);
    }

    private static void verifyConversion(ServerPlayer p, CompoundTag expected) {
        expect(stock(p).equals(expected) && Ledger.books(p) == 2 && p.experienceLevel == xpLevel
                && p.totalExperience == xpTotal && p.getInventory().countItem(Items.LAPIS_LAZULI) == lapis,
                "ledger preview, conversion or replay changed stock or payment " + stock(p));
    }

    private static void probeConversion(Minecraft mc, CompoundTag expected) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        probe = server.submit(() -> verifyConversion(server.getPlayerList().getPlayer(id), expected));
    }

    private static void shot(Minecraft mc, String name) {
        // Review archives each language separately under the same filenames.
        var saved = new CompletableFuture<Void>();
        probe = saved;
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    private static boolean synced(Minecraft mc, LedgerScreen screen, CompoundTag expected, int visibleRows) {
        var menu = screen.getMenu();
        if (menu == mc.player.containerMenu && menu.containerId == conversionMenu && menu.revision() > 0
                && menu.revision() != previousRevision && rows(screen).size() == visibleRows
                && expected.equals(stock(mc.player)) && Ledger.books(mc.player) == 2) {
            confirmationWait = 0;
            return true;
        }
        expect(++confirmationWait <= 100, "ledger conversion sync timeout at " + elapsed);
        elapsed--;
        return false;
    }

    private static void convert(Minecraft mc, LedgerScreen screen, Ledger.Action action, String button) {
        previousRevision = screen.getMenu().revision();
        duplicateRequest = screen.getMenu().request(sharpnessIndex(mc.player), action);
        expect(duplicateRequest != -1, "missing conversion quote");
        click(screen, action(screen, button));
    }

    static boolean tick(Minecraft mc) {
        if (probe != null) {
            if (!probe.isDone()) return false;
            probe.join();
            probe = null;
        }
        if (result != null) {
            if (!result.isDone()) return false;
            result.join();
            return true;
        }
        if (!(mc.screen instanceof LedgerScreen screen)) {
            if (elapsed >= 48) expect(++confirmationWait <= 100, "ledger conversion screen missing");
            return false;
        }
        if (++elapsed == 12) mc.getToasts().clear();
        if (elapsed == 15) {
            expect(rows(screen).size() == 15, "first page");
            shot(mc, "ledger");
        }
        if (elapsed == 20) {
            screen.mouseScrolled(0,0,0,-1);
            expect(rows(screen).size() == 4, "scroll to page two");
            var query = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow();
            query.setValue(mc.player.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.SHARPNESS).description().getString());
            expect(rows(screen).size() == 1, "search by translated name");
            click(screen, rows(screen).getFirst());
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            probe = server.submit(() -> unchanged(server.getPlayerList().getPlayer(id)));
        }
        if (elapsed == 23) shot(mc, "ledger_confirm");
        if (elapsed == 25) {
            click(screen, cancel(screen));
            expect(rows(screen).size() == 1, "cancel lost the filtered page");
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            probe = server.submit(() -> unchanged(server.getPlayerList().getPlayer(id)));
        }
        if (elapsed == 30) {
            click(screen, rows(screen).getFirst());
            duplicateRequest = screen.getMenu().request(sharpnessIndex(mc.player));
            expect(duplicateRequest >= 0, "ledger revision was not synchronized");
            click(screen, action(screen, "confirm_take"));
        }
        if (elapsed == 35) {
            if (!rows(screen).isEmpty() || mc.player.getOffhandItem().getCount() != 2) {
                expect(++confirmationWait <= 100, "client did not receive the confirmed withdrawal");
                elapsed--;
                return false;
            }
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            probe = server.submit(() -> confirmed(server.getPlayerList().getPlayer(id)));
        }
        if (elapsed == 37) {
            mc.gameMode.handleInventoryButtonClick(screen.getMenu().containerId, duplicateRequest);
        }
        if (elapsed == 48) {
            expect(rows(screen).isEmpty() && mc.player.getOffhandItem().getCount() == 2, "ledger state stale");
            previousRevision = confirmationWait = 0;
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            probe = server.submit(() -> {
                var p = server.getPlayerList().getPlayer(id);
                var sharpness = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
                var books = p.getInventory().items.stream().filter(i -> i.is(Items.ENCHANTED_BOOK)
                    && EnchantmentHelper.getEnchantmentsForCrafting(i).getLevel(sharpness)==5).toList();
                expect(books.size() == 1 && p.getOffhandItem().getCount() == 2
                        && stock(p).getInt("minecraft:sharpness#5") == 0
                        && stock(p).getAllKeys().size() == 18, "server duplicate withdrawal");
                books.getFirst().shrink(1);
                depositPair(p);
            });
        }
        if (elapsed == 49) {
            if (!synced(mc, screen, two, 15)) return false;
            var query = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow();
            query.setValue(mc.player.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.SHARPNESS).description().getString());
            expect(rows(screen).size() == 1, "two Sharpness II entries should share one row");
            click(screen, rows(screen).getFirst());
        }
        if (elapsed == 52 || elapsed == 79) {
            boolean merge = elapsed == 52;
            click(screen, action(screen, merge ? "merge_preview" : "split_preview"));
            expect(action(screen, merge ? "confirm_merge" : "confirm_split").active, "conversion not available");
            probeConversion(mc, merge ? two : three);
        }
        // Let the actual preview render before capture, then keep it visible until the write finishes.
        if (elapsed == 62) shot(mc, "ledger_merge");
        if (elapsed == 68) convert(mc, screen, Ledger.Action.MERGE, "confirm_merge");
        if (elapsed == 73 || elapsed == 100) {
            if (!synced(mc, screen, elapsed == 73 ? three : two, 1)) return false;
            mc.gameMode.handleInventoryButtonClick(screen.getMenu().containerId, duplicateRequest);
        }
        if (elapsed == 76) {
            probeConversion(mc, three);
            click(screen, rows(screen).getFirst());
        }
        if (elapsed == 89) shot(mc, "ledger_split");
        if (elapsed == 95) convert(mc, screen, Ledger.Action.SPLIT, "confirm_split");
        if (elapsed == 108) {
            expect(rows(screen).size() == 1 && stock(mc.player).equals(two), "split replay changed the filtered page");
            screen.onClose();
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            result = server.submit(() -> {
                var p = server.getPlayerList().getPlayer(id);
                verifyConversion(p, two);
                p.setItemInHand(InteractionHand.MAIN_HAND, main);
                p.setItemInHand(InteractionHand.OFF_HAND, off);
                System.out.println("TAS_CHECK_LEDGER_CONVERSION_OK sharpness=IIx2->IIIx1->IIx2 merges=1 splits=1 replays=2 books=2");
                System.out.println("TAS_CHECK_LEDGER_OK 19 entries, 2 pages, localized search, one Sharpness V, 2 books left");
            });
        }
        return false;
    }
}
