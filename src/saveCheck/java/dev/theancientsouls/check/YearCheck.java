package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.accessories.BackpackScreen;
import dev.theancientsouls.clienthud.AlmanacScreen;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.world.Climate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Browse forecasts without advancing time, then let ordinary sleep advance the year.
 * A second launch checks the original stores before opening the backpack. */
final class YearCheck {
    private static final boolean AUDIT = Boolean.getBoolean("tas.yearAudit");
    private static final long DAY = 24_000L;
    private static final long NEW_YEAR = 112 * DAY;
    private static int step, ticks;
    private static CompletableFuture<Void> pending;
    private static BlockPos bed;

    private static void run(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static List<ItemStack> chestFood() {
        var apples = new ItemStack(Items.APPLE, 13);
        apples.set(DataComponents.CUSTOM_NAME, Component.literal("Day 60"));
        return List.of(new ItemStack(Items.BEEF, 17), apples, new ItemStack(Items.COOKED_BEEF, 11),
                Food.STEW.toStack(), new ItemStack(Food.CARROT.get(), 6));
    }

    private static List<ItemStack> carriedFood() {
        return List.of(new ItemStack(Items.WHEAT, 19), new ItemStack(Items.CARROT, 8),
                new ItemStack(Items.POTATO, 12), new ItemStack(Items.PUMPKIN, 3), Food.STEW.toStack());
    }

    private static List<ItemStack> bagFood() {
        var soup = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls", "pumpkin_soup"));
        expect(soup != Items.AIR && soup.getDefaultInstance().has(DataComponents.FOOD), "missing pumpkin soup");
        return List.of(new ItemStack(Items.MUTTON, 7), new ItemStack(Items.COOKED_MUTTON, 5),
                new ItemStack(Items.SWEET_BERRIES, 24), new ItemStack(Items.MELON_SLICE, 16),
                new ItemStack(Items.APPLE, 9), new ItemStack(Items.BREAD, 4), new ItemStack(Items.BAKED_POTATO, 8),
                new ItemStack(Food.CARROT.get(), 14), new ItemStack(soup));
    }

    private static ItemStack bag() {
        ItemStack bag = Accessories.TRAVEL_PACK.toStack();
        bag.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(bagFood()));
        return bag;
    }

    private static ChestBlockEntity stores(ServerPlayer player, BlockPos head) {
        var block = player.serverLevel().getBlockEntity(head.west(3));
        expect(block instanceof ChestBlockEntity, "missing winter stores at " + head.west(3));
        return (ChestBlockEntity) block;
    }

    private static void prepare(ServerPlayer p) {
        var level = p.serverLevel();
        expect(p.isAlive() && !p.isCreative() && !p.isSpectator() && p.getInventory().isEmpty()
                && Accessories.saved(p).isEmpty(), "year check requires a fresh survival player");
        // Keep the test plot below the cloud layer when viewing it from the cabin.
        bed = p.blockPosition().atY(162);
        for (int x = -5; x <= 4; x++) for (int z = -5; z <= 5; z++) {
            level.setBlock(bed.offset(x, -1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            boolean side = x == -5 || x == 4 || Math.abs(z) == 5;
            for (int y = 0; y < 4; y++) {
                var wall = (x == -5 || x == 4) && Math.abs(z) == 5 ? Blocks.SPRUCE_LOG
                        : y == 1 || y == 2 ? Blocks.GLASS : Blocks.SPRUCE_PLANKS;
                level.setBlock(bed.offset(x, y, z), (side ? wall : Blocks.AIR).defaultBlockState(), 2);
            }
        }
        for (int z : new int[]{-3, 3}) {
            level.setBlockAndUpdate(bed.offset(-3, 0, z), Blocks.BARREL.defaultBlockState());
            level.setBlockAndUpdate(bed.offset(-3, 1, z), Blocks.LANTERN.defaultBlockState());
            level.setBlockAndUpdate(bed.offset(-4, 0, z), Blocks.HAY_BLOCK.defaultBlockState());
        }
        var state = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlock(bed.south(), state.setValue(BedBlock.PART, BedPart.FOOT), 2);
        level.setBlock(bed, state.setValue(BedBlock.PART, BedPart.HEAD), 2);
        level.setDayTime(59 * DAY + 6000);
        level.setWeatherParameters(2400, 0, false, false);
        level.updateSkyBrightness();
        p.teleportTo(level, bed.getX() + 1.5, bed.getY(), bed.getZ() + .5, 90, 12);
        level.setBlockAndUpdate(bed.west(3), Blocks.CHEST.defaultBlockState());
        var chest = stores(p, bed);
        var stocks = chestFood();
        for (int i = 0; i < stocks.size(); i++) chest.setItem(i, stocks.get(i));
        chest.setChanged();
        var carried = carriedFood();
        for (int i = 0; i < carried.size(); i++) p.getInventory().setItem(9 + i, carried.get(i));
        var worn = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
        worn.set(0, bag());
        Accessories.replace(p, Accessories.encode(p, worn));
        p.inventoryMenu.broadcastFullState();
        OrchardCheck.grow(p, bed);
        verify(p, 60);
    }

    private static void verify(ServerPlayer p, int day) {
        var level = p.serverLevel();
        expect(p.isAlive() && !p.isSleeping() && Climate.day(level) == day, "server date " + level.getDayTime());
        if (day == 1) {
            expect(level.getDayTime() >= NEW_YEAR && level.getDayTime() < NEW_YEAR + DAY,
                    "did not sleep through the year boundary");
            var spawn = p.getRespawnPosition();
            expect(spawn != null && level.getBlockState(spawn).is(Blocks.RED_BED)
                    && (bed == null || bed.equals(spawn)), "missing bed after sleep");
            bed = spawn;
        }
        OrchardCheck.check(p, bed, day);
        var chest = stores(p, bed);
        var stocks = chestFood();
        for (int i = 0; i < chest.getContainerSize(); i++)
            expect(ItemStack.matches(chest.getItem(i), i < stocks.size() ? stocks.get(i) : ItemStack.EMPTY),
                    "chest slot changed " + i);
        var inv = p.getInventory();
        var carried = carriedFood();
        for (int i = 0; i < inv.getContainerSize(); i++)
            expect(ItemStack.matches(inv.getItem(i), i >= 9 && i < 9 + carried.size()
                    ? carried.get(i - 9) : ItemStack.EMPTY), "inventory slot changed " + i);
        expect(ItemStack.matches(Accessories.equipped(p, 0), bag()), "equipped bag contents changed");
        System.out.println("TAS_CHECK_YEAR_STORES audit=" + AUDIT + " time=" + level.getDayTime()
                + " day=" + day + " local=" + Climate.season(level, p.blockPosition())
                + " chest=" + stocks.size() + " inventory=" + carried.size() + " bag=" + bagFood().size());
    }

    private static void status() {
        KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
    }

    private static boolean isStatus(Minecraft mc) {
        return mc.screen != null && mc.screen.getClass().getSimpleName().equals("StatusScreen");
    }

    private static void click(Minecraft mc, int x, int y) {
        var screen = mc.screen;
        x += (screen.width - 304) / 2;
        y += (screen.height - 230) / 2;
        expect(screen.mouseClicked(x, y, 0), "year control " + x + "/" + y + " step=" + step);
        screen.mouseReleased(x, y, 0);
    }

    private static void open(Minecraft mc, int day) {
        expect(isStatus(mc), "missing status screen");
        click(mc, 152, 211);
        expect(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen,"status to journal");
        click(mc, 224, 86);
        selected(mc, day, day);
    }

    private static void selected(Minecraft mc, int selected, int today) {
        expect(mc.screen instanceof AlmanacScreen calendar && calendar.selectedDay() == selected,
                "expected calendar selection " + selected + " at step " + step);
        expect(Climate.day(mc.level) == today, "preview changed client date " + today);
        if (step != 10) System.out.println("TAS_CHECK_YEAR_SELECTION day=" + today + " selected=" + selected);
    }

    private static void select(Minecraft mc, int day) {
        int index = (day - 1) % 28;
        click(mc, 29 + 41 * (index % 7), 53 + 19 * (index / 7));
        selected(mc, day, 60);
    }

    private static void back(Minecraft mc) {
        click(mc, 224, 211);
        expect(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen,"return from year to journal");
        click(mc, 224, 211);
        expect(isStatus(mc), "return from journal to status");
        click(mc, 248, 211);
        expect(mc.screen == null, "could not close status");
    }

    private static void shot(Minecraft mc, String name) {
        var saved = new CompletableFuture<Void>();
        pending = saved;
        Screenshot.grab(mc.gameDirectory, "year_" + name + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(message.getString()));
        });
        System.out.println("TAS_CHECK_YEAR_FRAME " + name + " " + mc.getLanguageManager().getSelected()
                + " " + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight());
    }

    private static int browsed;

    static boolean tick(Minecraft mc) {
        if (pending != null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending = null;
            ticks = 0;
        }
        expect(++ticks < 320, "year timeout step=" + step + " screen=" + mc.screen
                + " time=" + mc.level.getDayTime());
        mc.getToasts().clear();
        if (ticks < (step == 0 ? 30 : 6)) return false;
        mc.gui.getChat().clearMessages(false);
        switch (step) {
            case 0 -> {
                if (mc.screen != null) return false;
                if (!Boolean.getBoolean("tas.uiEnglish")) mc.getWindow().setWindowed(1280, 720);
                if (AUDIT) {
                    run(mc, p -> {
                        verify(p, 1);
                        Accessories.openPack(p);
                    });
                    step = 30;
                    return false;
                }
                run(mc, YearCheck::prepare);
            }
            case 1 -> {
                if (mc.screen != null || Climate.day(mc.level) != 60) return false;
                status();
            }
            case 2 -> {
                if (!isStatus(mc)) return false;
                shot(mc, "status");
            }
            case 3 -> open(mc, 60);
            case 4 -> shot(mc, "autumn");
            case 5 -> select(mc, 64);
            case 6 -> shot(mc, "frost");
            case 7 -> select(mc, 71);
            case 8 -> shot(mc, "dry");
            case 9 -> {
                click(mc, 284, 32);
                selected(mc, 99, 60);
                select(mc, 112);
                click(mc, 284, 32);
                selected(mc, 28, 60);
                click(mc, 20, 32);
                selected(mc, 112, 60);
                click(mc, 284, 32);
            }
            case 10 -> {
                // Click every date once, including all four page boundaries.
                if (browsed > 0 && browsed % 28 == 0) click(mc, 284, 32);
                select(mc, ++browsed);
                if (browsed < 112) return false;
                click(mc, 80, 211);
                selected(mc, 60, 60);
                System.out.println("TAS_CHECK_YEAR_BROWSE cells=" + browsed + " pages=4 today=60");
                run(mc, p -> {
                    verify(p, 60);
                    var level = p.serverLevel();
                    // Move to the last night while the screen follows today. No later clock edits.
                    level.setDayTime(111 * DAY + 14000);
                    level.updateSkyBrightness();
                    verify(p, 112);
                });
            }
            case 11 -> {
                if (Climate.day(mc.level) != 112 || !(mc.screen instanceof AlmanacScreen a)
                        || a.selectedDay() != 112) return false;
            }
            case 12 -> {
                selected(mc, 112, 112);
                shot(mc, "eve");
            }
            case 13 -> {
                back(mc);
                run(mc, p -> {
                    expect(!p.serverLevel().isDay(), "not night at year end");
                    var result = p.startSleepInBed(bed);
                    expect(result.right().isPresent(), "year-end sleep rejected " + result);
                });
            }
            case 14 -> {
                if (!(mc.screen instanceof InBedChatScreen) || !mc.player.isSleeping()) return false;
                expect(Climate.day(mc.level) == 112, "slept on wrong night");
            }
            case 15 -> {
                if (mc.screen != null || mc.player.isSleeping() || Climate.day(mc.level) != 1
                        || mc.level.getDayTime() < NEW_YEAR) return false;
                run(mc, p -> verify(p, 1));
                status();
            }
            case 16 -> {
                if (!isStatus(mc)) return false;
                open(mc, 1);
            }
            case 17 -> shot(mc, "newyear");
            case 18 -> {
                back(mc);
                run(mc, p -> verify(p, 1));
                step = 40;
                return false;
            }
            case 30 -> {
                if (!(mc.screen instanceof BackpackScreen) || !(mc.player.containerMenu instanceof AccessoriesMenu menu)
                        || mc.level.getDayTime() < NEW_YEAR || menu.allowance() == 0) return false;
                expect(Climate.day(mc.level) == 1, "reopened on wrong day");
                var stock = bagFood();
                for (int i = 0; i < stock.size(); i++)
                    expect(ItemStack.matches(menu.getSlot(5 + i).getItem(), stock.get(i)), "bag mirror slot " + i);
                shot(mc, "stores");
            }
            case 31 -> mc.screen.onClose();
            case 32 -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) return false;
                run(mc, p -> {
                    verify(p, 1);
                    OrchardCheck.visit(p, bed);
                });
            }
            case 33 -> {
                if (ticks < 40 || mc.screen != null || !mc.level.getBlockState(bed.east(8)).is(Blocks.SWEET_BERRY_BUSH))
                    return false;
                shot(mc, "orchard");
            }
            case 34 -> {
                run(mc, p -> OrchardCheck.harvest(p, bed));
                step = 40;
                return false;
            }
            case 40 -> {
                System.out.println("TAS_CHECK_YEAR_OK audit=" + AUDIT + " year=2 day=1");
                return true;
            }
            default -> throw new IllegalStateException("unknown year step " + step);
        }
        step++;
        ticks = 0;
        return false;
    }
}
