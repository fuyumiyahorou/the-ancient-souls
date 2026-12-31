package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.LedgerScreen;
import dev.theancientsouls.enchant.RuneMenu;
import dev.theancientsouls.enchant.RuneScreen;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.souls.Souls;
import dev.theancientsouls.trauma.Trauma;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** First audit upgrades the archived save. Later audits only verify the committed state. */
final class ProgressionCheck {
    private static final String MOD = "the_ancient_souls";
    private static final String LANG = Boolean.getBoolean("tas.uiEnglish") ? "en" : "zh";
    private static final String HUD = "hud." + MOD + ".", SOUL = "souls." + MOD + ".";
    private static final String TIER = "runes." + MOD + ".tier.";
    private static final String STOCK = MOD + ":runes";
    private static final String PIN = MOD + ":pinnacle_sharpness";
    private static final String ADV = MOD + ":advanced_sharpness";
    private static CompletableFuture<Void> task, saved;
    private static int step, ticks;
    private static boolean seeded, complete;
    private static String capture;
    private static ItemStack tip;

    static boolean tick(Minecraft mc, boolean reopen) {
        if (!reopen && !seeded) {
            seeded = ProgressionSeed.tick(mc);
            return false;
        }
        if (task != null) {
            if (!task.isDone()) return false;
            task.join();
            task = null;
        }
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            tip = null;
        }
        var p = mc.player;
        if (p.tickCount < 25) return false;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        expect(++ticks < 300, "progression step " + step + " screen=" + mc.screen);
        if (ticks < 7) return false;
        if (complete) return true;
        int x = (mc.getWindow().getGuiScaledWidth() - 304) / 2;
        int y = (mc.getWindow().getGuiScaledHeight() - 230) / 2;
        switch (step) {
            case 0 -> {
                if (mc.screen != null) return false;
                expect(mc.getWindow().getWidth() == 640 && mc.getWindow().getHeight() == 480 && x >= 0 && y >= 0,
                        "window not 640x480");
                NeoForge.EVENT_BUS.addListener(ProgressionCheck::tooltip);
                NeoForge.EVENT_BUS.addListener(ProgressionCheck::frame);
                server(mc, player -> {
                    var data = record(player);
                    expect(SaveCheck.WORLD_LABEL.equals(player.serverLevel().getServer().getWorldData().getLevelName())
                            && data.contains("origin"), "foreign progression save");
                    if (data.getBoolean("complete")) {
                        expect(reopen, "unexpected completed save");
                        verify(player, true);
                        complete = true;
                    } else {
                        ProgressionSeed.verify(player, false);
                        outfit(player, 2);
                        expect(Potential.spent(player) == 0 && Potential.stage(player) == 0, "old potential");
                        SleepCheck.begin(player);
                    }
                });
            }
            case 1 -> {
                if (!(mc.screen instanceof InBedChatScreen)) return false;
                press(mc, SOUL + "title");
            }
            case 2 -> press(mc, SOUL + "skill.defense");
            case 3 -> press(mc, SOUL + "perks");
            case 4 -> press(mc, SOUL + "perk.potential");
            case 5 -> shot(mc, "perk_before");
            case 6 -> press(mc, SOUL + "confirm");
            case 7 -> {
                if (Potential.stage(p) != 1) return false;
                shot(mc, "perk_after");
            }
            case 8 -> press(mc, SOUL + "sleep");
            case 9 -> {
                if (p.isSleeping() || mc.screen != null) return false;
                server(mc, ProgressionCheck::setup);
            }
            case 10 -> {
                if (!p.getMainHandItem().is(Items.APPLE) || p.getFoodData().getFoodLevel() >= 20) return false;
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
                mc.options.keyUse.setDown(true);
            }
            case 11 -> {
                if (!p.getMainHandItem().is(Items.APPLE) || ticks > 48) mc.options.keyUse.setDown(false);
                if (Potential.foodCount(p) != 1 || p.isUsingItem() || !p.getMainHandItem().isEmpty()) return false;
                outfit(p, 2);
                shot(mc, "hud");
            }
            case 12 -> mc.setScreen(new InventoryScreen(p));
            case 13 -> armor(mc, EquipmentSlot.HEAD, 2);
            case 14 -> shift(mc, 9);
            case 15 -> shift(mc, 10);
            case 16 -> {
                if (ArmorSets.inspect(p).count("iron") != 4 || PlayerState.temporary(p)[0] != 2) return false;
                armor(mc, EquipmentSlot.CHEST, 4);
            }
            case 17 -> mc.screen.onClose();
            case 18 -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            case 19 -> {
                if (!named(mc, "StatusScreen")) return false;
                shot(mc, "body");
            }
            case 20 -> press(mc, HUD + "growth.open");
            case 21 -> click(mc, x + 64, y + 76);
            case 22 -> shot(mc, "choose");
            case 23 -> click(mc, x + 237, y + 188);
            case 24 -> {
                if (Potential.permanent(p, 0) != 1 || p.getInventory().countItem(Potential.CRYSTAL.get()) != 1) return false;
                expect(Trauma.max(p, 0) == 11 && Potential.spent(p) == 1 && Potential.foodCount(p) == 1, "client growth");
                shot(mc, "growth");
            }
            case 25 -> press(mc, HUD + "guide");
            case 26 -> press(mc, "balance." + MOD + ".title");
            case 27 -> press(mc, "workshop." + MOD + ".title");
            case 28 -> {
                expect(named(mc, "WorkshopScreen"), "workshop not opened");
                click(mc, x + 248, y + 33);
            }
            case 29 -> {
                for (int page = 1; page < 7; page++) click(mc, x + 137, y + 211);
            }
            case 30 -> shot(mc, "workshop7");
            case 31 -> click(mc, x + 137, y + 211);
            case 32 -> shot(mc, "workshop8");
            case 33 -> {
                mc.setScreen(null);
                server(mc, ProgressionCheck::books);
            }
            case 34 -> {
                if (!p.getMainHandItem().is(Enchanting.LEDGER.get()) || !p.getOffhandItem().is(Items.ENCHANTED_BOOK))
                    return false;
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            }
            case 35 -> {
                if (!(mc.screen instanceof LedgerScreen) || !p.getOffhandItem().isEmpty()) return false;
                expect(stock(p.getMainHandItem()).getInt(PIN + "#1") == 1, "pinnacle book deposit");
                shot(mc, "ledger");
            }
            case 36 -> press(mc, TIER + "all");
            case 37 -> press(mc, TIER + "standard");
            case 38 -> shot(mc, "advanced");
            case 39 -> press(mc, TIER + "advanced");
            case 40 -> {
                var search = mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .findFirst().orElseThrow();
                search.setValue("sharpness");
            }
            case 41 -> {
                shot(mc, "pinnacle");
                step = 79;
            }
            case 80 -> press(mc, "runes." + MOD + ".atlas.open");
            case 81 -> {
                if (!(mc.screen instanceof LedgerScreen screen) || !screen.atlasReady()) return false;
                expect(screen.atlasLearned(PIN) && !screen.atlasLearned(MOD + ":pinnacle_efficiency"),
                        "personal knowledge did not match the acquired book");
                var query = screen.children().stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                query.setValue("sharpness");
            }
            case 82 -> shot(mc, "atlas");
            case 83 -> {
                click(mc,(mc.screen.width-308)/2+289,(mc.screen.height-222)/2+18);
                for (char c : "efficiency".toCharArray())
                    expect(mc.screen.charTyped(c,0),"clear button lost search focus");
                // Real new inventory possession, observed by the normal server-side book scan.
                server(mc, user -> expect(user.getInventory().add(book(user, MOD+":pinnacle_efficiency")),
                        "no room for the new book"));
            }
            case 84 -> {
                if (!(mc.screen instanceof LedgerScreen screen) || !screen.atlasReady()
                        || !screen.atlasLearned(MOD+":pinnacle_efficiency")) return false;
                expect(screen.atlasLearned(PIN),"lost existing unlock after new book");
                shot(mc, "atlas_refresh");
            }
            case 85 -> expect(mc.screen.keyPressed(256,0,0),"atlas did not consume Esc");
            case 86 -> {
                expect(mc.screen instanceof LedgerScreen screen && !screen.atlasReady()
                        && screen.children().stream().filter(EditBox.class::isInstance)
                                .map(EditBox.class::cast).anyMatch(box -> "sharpness".equals(box.getValue())),
                        "leaving atlas lost the ledger filter");
                expect(stock(p.getMainHandItem()).getInt(PIN + "#1")==1, "inspection consumed ledger stock");
                step = 41;
            }
            case 42 -> p.closeContainer();
            case 43 -> server(mc, user -> open(user, base(user).north(2)));
            case 44, 45, 46 -> {
                if (!(mc.screen instanceof RuneScreen)) return false;
                var item = step == 44 ? Items.BOOK : step == 45 ? Enchanting.LEDGER.get() : Items.LAPIS_LAZULI;
                var slot = p.containerMenu.slots.stream().filter(s -> s.index >= 54 && s.index < 90 && s.getItem().is(item))
                        .findFirst().orElseThrow();
                shift(mc, slot.index);
            }
            case 47 -> server(mc, ProgressionCheck::offers);
            case 48 -> {
                if (!grades((RuneMenu)p.containerMenu).equals(Set.of("standard", "advanced", "pinnacle"))) return false;
                shot(mc, "offers");
            }
            case 49 -> click(mc, x + 183, y + 48);
            case 50 -> {
                if (!p.containerMenu.getSlot(47).hasItem()) return false;
                shot(mc, "preview");
            }
            case 51 -> p.closeContainer();
            case 52 -> server(mc, user -> open(user, base(user).east(2)));
            case 53, 54 -> {
                if (!(mc.screen instanceof AnvilScreen)) return false;
                var slot = p.containerMenu.slots.stream().filter(s -> s.index >= 3 && (step == 53
                        ? Equipment.isHead(s.getItem()) : s.getItem().is(Items.ENCHANTED_BOOK))).findFirst().orElseThrow();
                shift(mc, slot.index);
            }
            case 55 -> {
                if (!p.containerMenu.getSlot(2).hasItem()) return false;
                var out = p.containerMenu.getSlot(2).getItem();
                expect(out.getTagEnchantments().getLevel(key(p, ADV)) == 1, "anvil grade mismatch");
                shot(mc, "anvil");
            }
            case 56 -> p.closeContainer();
            case 57 -> server(mc, user -> verify(user, false));
            default -> {
                // The first UI pass over a seeded save also opens an existing world.
                // Fully verified saves already exit via the complete flag.
                if (!LANG.equals("en") || !Boolean.getBoolean("tas.progressionEdges")) return true;
                if (step == 58) {
                    if (!ProgressionEdges.tick(mc)) return false;
                    server(mc, user -> verify(user, false));
                } else return true;
            }
        }
        step++;
        ticks = 0;
        return false;
    }

    private static CompoundTag record(ServerPlayer p) { return p.getPersistentData().getCompound(ProgressionSeed.KEY); }
    private static BlockPos base(ServerPlayer p) { return BlockPos.of(record(p).getLong("base")); }

    private static void setup(ServerPlayer p) {
        var world = p.serverLevel();
        int expected = ProgressionSeed.SOULS - Souls.price(true, 1);
        expect(PlayerState.souls(p) == expected && Potential.stage(p) == 1, "wrong perk price");
        record(p).putInt("balance", expected);
        var at = base(p);
        // Keep held Use off the old grave marker when eating the test apple.
        p.teleportTo(world, at.getX() + .5, at.getY(), at.getZ() + .5, 180, -89);
        var table = at.north(2);
        world.setBlockAndUpdate(table, Blocks.ENCHANTING_TABLE.defaultBlockState());
        for (var offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            var shelf = table.offset(offset);
            if (shelf.getX() != at.getX() || shelf.getZ() != at.getZ())
                world.setBlockAndUpdate(shelf, Blocks.BOOKSHELF.defaultBlockState());
        }
        world.setBlockAndUpdate(at.east(2), Blocks.ANVIL.defaultBlockState());
        p.getInventory().setItem(1, new ItemStack(Potential.CRYSTAL.get(), 2));
        p.getFoodData().setFoodLevel(15);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
        p.giveExperienceLevels(65);
        p.inventoryMenu.broadcastFullState();
        System.out.println("TAS_PROGRESSION_PERK level=1 price=" + Souls.price(true, 1) + " balance=" + expected);
    }

    private static void outfit(Player player, int pieces) {
        var view = ArmorSets.inspect(player);
        expect(view.count("iron") == pieces && view.tier("iron") == pieces && view.total() == (pieces == 2 ? 3 : 8)
                && !view.head().heavy() && view.feet().heavy()
                && Arrays.equals(PlayerState.temporary(player), ArmorSets.temporary(player)), "set mismatch " + view);
    }

    private static Holder<Enchantment> key(Player p, String id) {
        return p.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.parse(id)).orElseThrow();
    }

    private static ItemStack book(Player p, String id) {
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(key(p, id), 1);
        book.set(DataComponents.STORED_ENCHANTMENTS, runes.toImmutable());
        return book;
    }

    private static void books(ServerPlayer p) {
        expect(!RealmRunes.knows(p, key(p, PIN)), "new pinnacle already learned");
        var ledger = Enchanting.LEDGER.toStack();
        var data = new CompoundTag();
        for (var family : List.of("sharpness", "protection", "power", "efficiency", "unbreaking")) {
            data.putInt("minecraft:" + family + "#1", 3);
            data.putInt(MOD + ":advanced_" + family + "#1", 2);
        }
        CustomData.update(DataComponents.CUSTOM_DATA, ledger, tag -> tag.put(STOCK, data));
        p.setItemInHand(InteractionHand.MAIN_HAND, ledger);
        p.setItemInHand(InteractionHand.OFF_HAND, book(p, PIN));
        p.getInventory().setItem(12, new ItemStack(Items.BOOK));
        p.getInventory().setItem(13, new ItemStack(Items.LAPIS_LAZULI, 8));
        p.getInventory().setItem(14, Equipment.parts(Equipment.create("sword", "iron")).getFirst());
        p.getInventory().setItem(15, book(p, ADV));
        p.inventoryMenu.broadcastFullState();
    }

    private static CompoundTag stock(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(STOCK);
    }

    private static void open(ServerPlayer p, BlockPos at) {
        p.gameMode.useItemOn(p, p.serverLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND, ReviewShots.click(p, at).getHitVec());
    }

    private static Set<String> grades(RuneMenu menu) {
        var grades = new HashSet<String>();
        for (int i = 6; i <= 8; i++) {
            var values = menu.getSlot(i).getItem().getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
            for (var key : values.keySet()) grades.add(RuneTiers.tier(key));
        }
        return grades;
    }

    // Advance the vanilla seed in the disposable world only. Never inject an offer into a menu slot.
    private static void offers(ServerPlayer p) {
        var menu = (RuneMenu)p.containerMenu;
        expect(RealmRunes.knows(p, key(p, PIN)) && menu.getSlot(RuneMenu.TARGET).getItem().is(Items.BOOK)
                && menu.getSlot(RuneMenu.DICTIONARY).getItem().is(Enchanting.LEDGER.get()), "missing inputs or unlock");
        for (int i = 0; i < 256; i++) {
            if (grades(menu).equals(Set.of("standard", "advanced", "pinnacle"))) {
                System.out.println("TAS_PROGRESSION_OFFERS rolls=" + (i + 1) + " seed=" + p.getEnchantmentSeed());
                return;
            }
            p.onEnchantmentPerformed(menu.getSlot(RuneMenu.TARGET).getItem(), 0);
            menu.broadcastChanges();
        }
        throw new IllegalStateException("no three-tier offers " + grades(menu));
    }

    private static void verify(ServerPlayer p, boolean reopened) {
        ProgressionSeed.verify(p, true);
        outfit(p, 4);
        expect(Potential.foodCount(p) == 1 && Potential.spent(p) == 1 && Potential.permanent(p, 0) == 1
                && Potential.stage(p) == 1 && Trauma.max(p, 0) == 11 && p.getInventory().countItem(Potential.CRYSTAL.get()) == 1
                && RealmRunes.knows(p, key(p, PIN)), "growth or unlock not saved");
        var ledger = p.getInventory().items.stream().filter(s -> s.is(Enchanting.LEDGER.get())).findFirst().orElseThrow();
        var stock = stock(ledger);
        expect(stock.size() == 11 && stock.getInt(PIN + "#1") == 1 && stock.getInt(ADV + "#1") == 2
                && stock.getInt("minecraft:sharpness#1") == 3, "ledger changed");
        record(p).putBoolean("complete", true);
        System.out.println("TAS_PROGRESSION_OK reopen=" + reopened + " lang=" + LANG
                + " head=11 permanent=1 crystal=1 food=1 tier=4 ledger=11 pinnacle=true");
    }

    private static void server(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        task = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static boolean named(Minecraft mc, String name) {
        return mc.screen != null && mc.screen.getClass().getSimpleName().equals(name);
    }
    static void click(Minecraft mc, int x, int y) {
        var screen = mc.screen;
        expect(screen.mouseClicked(x, y, 0), "rejected click step=" + step + " x=" + x + " y=" + y);
        screen.mouseReleased(x, y, 0);
    }
    private static void shift(Minecraft mc, int slot) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId, slot, 0, ClickType.QUICK_MOVE, mc.player);
    }
    static void press(Minecraft mc, String key) {
        var text = Component.translatable(key).getString();
        var button = mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.active && b.visible && b.getMessage().getString().contains(text)).findFirst()
                .orElseThrow(() -> new IllegalStateException("missing button " + key + " step=" + step));
        click(mc, button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2);
    }

    private static void armor(Minecraft mc, EquipmentSlot slot, int count) {
        outfit(mc.player, count);
        tip = mc.player.getItemBySlot(slot);
        var lines = Screen.getTooltipFromItem(mc, tip);
        String prefix = "tooltip." + MOD + ".local_armor_";
        expect(lines.stream().anyMatch(line -> line.getContents() instanceof TranslatableContents tr
                && tr.getKey().equals(prefix + (count == 2 ? "light" : "heavy"))), "armor weight tooltip");
        expect(lines.stream().filter(line -> line.getContents() instanceof TranslatableContents tr
                && tr.getKey().equals(prefix + "bonus") && line.getString().contains(Component.translatable(prefix + "active").getString()))
                .count() == 1, "ambiguous set tooltip");
        shot(mc, "armor" + count);
    }

    private static void tooltip(ScreenEvent.Render.Post event) {
        if (tip != null && event.getScreen() instanceof InventoryScreen)
            event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font, tip, 20, 32);
    }

    static void shot(Minecraft mc, String label) {
        var screen = mc.screen;
        if (screen != null) for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget b) || !b.visible) continue;
            expect(b.getX() >= 0 && b.getY() >= 0 && b.getX() + b.getWidth() <= screen.width
                    && b.getY() + b.getHeight() <= screen.height, "widget outside " + label + " " + b.getMessage());
        }
        capture = "progression_" + LANG + "_" + label;
        saved = new CompletableFuture<>();
    }
    private static void frame(RenderFrameEvent.Post event) {
        if (capture == null) return;
        var mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return;
        var name = capture;
        var pending = saved;
        capture = null;
        System.out.println("TAS_PROGRESSION_FRAME " + name + " width=" + mc.getWindow().getWidth()
                + " height=" + mc.getWindow().getHeight());
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                pending.complete(null);
            else pending.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
}
