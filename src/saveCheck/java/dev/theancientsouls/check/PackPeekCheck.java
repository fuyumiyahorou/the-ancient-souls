package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.remains.RemainsScreen;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Use a real death, respawn, snapshot swap and menu. Only the supplies and the test cabin are staged. */
final class PackPeekCheck {
    private static final boolean ENGLISH = Boolean.getBoolean("tas.uiEnglish");
    private static final List<Item> SUPPLIES = List.of(
            Items.APPLE, Items.BREAD, Items.BAKED_POTATO, Items.COOKED_BEEF, Items.COOKED_CHICKEN,
            Items.MELON_SLICE, Items.CARROT, Items.SWEET_BERRIES, Items.GOLDEN_APPLE,
            Items.COAL, Items.COPPER_INGOT, Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND,
            Items.EMERALD, Items.LAPIS_LAZULI, Items.AMETHYST_SHARD, Items.QUARTZ,
            Items.OAK_LOG, Items.SPRUCE_LOG, Items.BIRCH_LOG, Items.OAK_PLANKS, Items.STICK,
            Items.STRING, Items.LEATHER, Items.FLINT, Items.FEATHER,
            Items.TORCH, Items.LANTERN, Items.GLASS, Items.COBBLESTONE, Items.GRAVEL,
            Items.DIRT, Items.HAY_BLOCK, Items.SNOW_BLOCK, Items.CLAY);
    private static int step, ticks;
    private static BlockPos site;
    private static CompletableFuture<Void> pending;
    private static int swappedAt;

    private static ItemStack supply(int i) {
        return new ItemStack(SUPPLIES.get(i), 2 + i);
    }

    private static ItemStack frame() {
        var stack = Accessories.FRAME_PACK.toStack();
        var items = java.util.stream.IntStream.range(0, 18).mapToObj(PackPeekCheck::supply).toList();
        items.getLast().set(DataComponents.CUSTOM_NAME, Component.literal("Q-17"));
        stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        return stack;
    }

    private static ItemStack belt() {
        var stack = Accessories.POUCH_BELT.toStack();
        stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.COMPASS), ItemStack.EMPTY, new ItemStack(Items.CLOCK), new ItemStack(Items.PAPER, 5))));
        return stack;
    }

    private static ItemStack expanded(int capacity) {
        var hide = new ItemStack(Items.RABBIT_HIDE);
        boolean waist = capacity == 8;
        var stack = Accessories.assemble(waist, hide);
        for (int i = waist ? 4 : 9; i < capacity; i++) stack = Accessories.upgrade(stack, hide);
        expect(Accessories.capacity(stack) == capacity, "fixture expansion " + capacity);
        var items = java.util.stream.IntStream.range(0, capacity)
                .mapToObj(i -> capacity == 19 && i == 15 ? ItemStack.EMPTY : supply(i)).toList();
        items.getLast().set(DataComponents.CUSTOM_NAME, Component.literal("Last-" + capacity));
        stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        return stack;
    }

    private static final List<Integer> EXTRA = List.of(27, 8, 19);

    private static void run(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void prepare(ServerPlayer player) {
        expect(player.getInventory().isEmpty() && Accessories.saved(player).isEmpty()
                && !player.isCreative() && !player.isSpectator(), "need fresh survival world");
        var world = player.serverLevel();
        site = player.blockPosition().atY(176);
        for (var pos : BlockPos.betweenClosed(site.offset(-4,-1,-4), site.offset(4,4,4))) {
            int x = Math.abs(pos.getX()-site.getX()), z = Math.abs(pos.getZ()-site.getZ());
            int y = pos.getY()-site.getY();
            var block = y < 0 || y == 4 ? Blocks.SPRUCE_PLANKS : x == 4 && z == 4 ? Blocks.OAK_LOG
                    : x == 4 || z == 4 ? (y == 1 || y == 2 ? Blocks.GLASS : Blocks.OAK_PLANKS) : Blocks.AIR;
            world.setBlock(pos, block.defaultBlockState(), 2);
        }
        world.setBlockAndUpdate(site.east(3), Blocks.CHEST.defaultBlockState());
        world.setBlockAndUpdate(site.west(3), Blocks.LANTERN.defaultBlockState());
        world.setDayTime(6000);
        player.setRespawnPosition(Level.OVERWORLD, site.south(2), 180, true, false);
        player.teleportTo(world,site.getX()+.5,site.getY(),site.getZ()+.5,180,0);
        for (int i = 0; i < 36; i++) player.getInventory().setItem(i,supply(i));
        PlayerState.setSouls(player,20);
        player.kill();
    }

    private static void interact(ServerPlayer player) {
        var marks = player.serverLevel().getEntitiesOfClass(ArmorStand.class, new AABB(site).inflate(3),
                entity -> entity.getTags().contains("the_ancient_souls:remains"));
        expect(marks.size() == 1, "expected one grave");
        var marker = marks.getFirst();
        expect(marker.distanceToSqr(player) < 16, "grave out of reach");
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteractSpecific(
                player, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
    }

    private static void swap(ServerPlayer player) {
        var inv = player.getInventory();
        expect(player.isAlive() && inv.isEmpty() && PlayerState.souls(player) == 0, "respawn state");
        inv.setItem(9, Accessories.TRAVEL_PACK.toStack());
        for (int i = 0; i < EXTRA.size(); i++) inv.setItem(10+i, expanded(EXTRA.get(i)));
        inv.setItem(0, new ItemStack(Items.TORCH, 23));
        inv.setItem(1, new ItemStack(Items.BREAD, 6));
        var gear = List.of(frame(), belt(), Accessories.WIND_AMULET.toStack(),
                Accessories.MINER_RING.toStack(), Accessories.GUARD_RING.toStack());
        var worn = Accessories.encode(player, gear);
        expect(Accessories.decode(player, worn) != null, "invalid example packs");
        Accessories.replace(player, worn);
        Accessories.refresh(player);
        PlayerState.setSouls(player, 5);
        interact(player);
        swappedAt = player.serverLevel().getServer().getTickCount();
        expect(Accessories.saved(player).isEmpty() && inv.getFreeSlot() < 0 && PlayerState.souls(player) == 25,
                "first swap or souls");
        System.out.println("TAS_CHECK_PEEK_SWAP full=36 souls=25 worn=5");
    }

    private static void verify(ServerPlayer player, boolean claimed) {
        var inv = player.getInventory();
        var menu = player.containerMenu;
        expect(menu != player.inventoryMenu && menu.getCarried().isEmpty() && inv.getFreeSlot() < 0
                && Accessories.saved(player).isEmpty() && PlayerState.souls(player) == 25, "unexpected inventory change");
        var chest = (ChestBlockEntity) player.serverLevel().getBlockEntity(site.east(3));
        for (int i = 0; i < 36; i++) {
            var stack = claimed && i < 2+EXTRA.size() ? chest.getItem(i) : inv.getItem(i);
            expect(ItemStack.matches(supply(i), stack), "lost original slot " + i);
        }
        for (int i = 0; i < 2; i++) {
            var pack = i == 0 ? frame() : belt();
            var grave = menu.getSlot(42+i).getItem();
            expect(ItemStack.matches(pack, claimed ? inv.getItem(i) : grave), "pack data " + i);
            int copies = i == 0 ? 1 : 2; // Original belt and the upgraded eight-slot belt.
            expect(grave.isEmpty() == claimed && inv.countItem(pack.getItem()) == (claimed ? copies : 0), "duplicate pack");
        }
        for (int i = 0; i < EXTRA.size(); i++) {
            var grave = menu.getSlot(10+i).getItem();
            expect(ItemStack.matches(expanded(EXTRA.get(i)), claimed ? inv.getItem(2+i) : grave)
                    && grave.isEmpty() == claimed, "expanded cargo " + EXTRA.get(i));
        }
        expect(inv.countItem(Accessories.TRAVEL_PACK.get()) == (claimed ? 2 : 0), "duplicate upgraded pack");
        expect(ItemStack.matches(menu.getSlot(9).getItem(), Accessories.TRAVEL_PACK.toStack())
                && menu.getSlot(0).getItem().getCount() == 23 && menu.getSlot(1).getItem().getCount() == 6,
                "unrelated grave items changed");
        if (!claimed) {
            for (int i = 0; i < 2+EXTRA.size(); i++) chest.setItem(i, inv.removeItemNoUpdate(i));
            inv.setChanged();
            menu.broadcastChanges();
        } else {
            System.out.println("TAS_CHECK_PEEK_OK guarded=36 frame=18 belt=3 hole=1 empty=9 expanded=27,8,19 recovered=5 souls=25");
        }
    }

    private static void shot(Minecraft mc, String name) {
        var saved = new CompletableFuture<Void>();
        pending = saved;
        String file = (ENGLISH ? "en_" : "") + "packpeek_" + name;
        Screenshot.grab(mc.gameDirectory, file + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(message.getString()));
        });
        System.out.println("TAS_CHECK_PEEK_SHOT " + file + " " + mc.screen.width + "x" + mc.screen.height);
    }

    private static void showing(Minecraft mc, boolean preview) {
        expect(mc.screen instanceof RemainsScreen screen && mc.player.containerMenu == screen.getMenu(),
                "wrong menu at " + step);
        var buttons = mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.visible).toList();
        expect(buttons.size() == 1 && buttons.getFirst().getMessage().equals(
                preview ? CommonComponents.GUI_BACK : CommonComponents.GUI_DONE), "wrong pack view at " + step);
    }

    private static void click(Minecraft mc, int x, int y, int button) {
        var screen = mc.screen;
        expect(screen.mouseClicked(x, y, button), "missed pack control at " + step);
        screen.mouseReleased(x, y, button);
    }

    private static void cell(Minecraft mc, int x, int y, int button) {
        showing(mc, false);
        click(mc, (mc.screen.width-292)/2+x, (mc.screen.height-224)/2+y, button);
        showing(mc, button == 1);
    }

    static boolean tick(Minecraft mc) {
        expect(++ticks < 500, "pack peek timeout " + step + " " + mc.screen);
        if (pending != null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending = null;
            ticks = 0;
        }
        if (ticks < (step == 0 ? 30 : 7)) return false;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        switch (step) {
            case 0 -> {
                if (mc.screen != null) return false;
                if (!ENGLISH) mc.getWindow().setWindowed(1280, 720);
                run(mc, PackPeekCheck::prepare);
            }
            case 1 -> {
                if (mc.screen != null || !mc.player.isAlive() || mc.player.tickCount < 12) return false;
                run(mc, PackPeekCheck::swap);
            }
            case 2 -> {
                if (mc.getSingleplayerServer().getTickCount() - swappedAt < 20) return false;
                run(mc, PackPeekCheck::interact);
            }
            case 3 -> {
                if (!(mc.screen instanceof RemainsScreen) || !mc.player.containerMenu.getSlot(42).hasItem()) return false;
                expect(mc.screen.width >= 320 && mc.screen.height >= 240 && mc.player.getInventory().getFreeSlot() < 0,
                        "full inventory or gui scale");
                if (ENGLISH) expect(mc.screen.width == 320 && mc.screen.height == 240, "small window scale");
                for (String key : List.of("peek.hint", "peek.used", "peek.empty", "peek.readonly")) {
                    var id = "remains.the_ancient_souls." + key;
                    var message = Component.translatable(id, 27, 27);
                    expect(!message.getString().equals(id) && mc.font.width(message) <= (key.equals("peek.hint") ? 162 : 184),
                            "untranslated or overflowing pack message " + id);
                }
                showing(mc, false);
                shot(mc, "relics");
            }
            case 4 -> cell(mc,199,176,1);
            case 5 -> {
                showing(mc, true);
                click(mc,mc.screen.width/2,mc.screen.height/2-20,0);
                showing(mc,true);
                shot(mc,"frame");
            }
            case 6 -> {
                click(mc,mc.screen.width/2,(mc.screen.height-134)/2+113,0);
                cell(mc,217,176,1);
            }
            case 7 -> shot(mc,"belt");
            case 8 -> {
                mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
                cell(mc,21,46,1);
            }
            case 9 -> shot(mc,"empty");
            case 10 -> {
                mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
                cell(mc,39,46,1);
            }
            case 11,13,15 -> {
                int capacity = EXTRA.get((step-11)/2);
                int rows = Math.ceilDiv(capacity,9);
                int top = (mc.screen.height-98-18*rows)/2;
                int cx = mc.screen.width/2;
                var back = mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(b -> b.visible).findFirst().orElseThrow();
                expect(back.getY() == top+67+18*rows, "overlapping footer in " + capacity);
                int lastX = cx-9*Math.min(capacity,9)+18*((capacity-1)%9)+9;
                click(mc,lastX,top+47+(rows-1)*18,0);
                showing(mc,true);
                shot(mc,"slots"+capacity);
            }
            case 12,14 -> {
                mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
                cell(mc,step==12 ? 57 : 75,46,1);
            }
            case 16 -> {
                mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
                showing(mc,false);
                run(mc,p -> verify(p,false));
            }
            case 17 -> {
                if (mc.player.getInventory().getFreeSlot() != 0) return false;
                cell(mc,199,176,1);
                // A click through the panel would take the loose pack underneath.
                click(mc,(mc.screen.width-292)/2+21,(mc.screen.height-224)/2+46,0);
                showing(mc,true);
                mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
                cell(mc,199,176,0);
            }
            case 18 -> {
                if (mc.player.containerMenu.getSlot(42).hasItem()) return false;
                cell(mc,217,176,0);
            }
            case 19,20,21 -> {
                int i = step-19;
                if (mc.player.containerMenu.getSlot(i==0 ? 43 : 9+i).hasItem()) return false;
                cell(mc,39+18*i,46,0);
            }
            case 22 -> {
                if (mc.player.containerMenu.getSlot(12).hasItem()) return false;
                expect(ItemStack.matches(frame(),mc.player.getInventory().getItem(0))
                        && ItemStack.matches(belt(),mc.player.getInventory().getItem(1)), "client pack contents");
                for (int i = 0; i < EXTRA.size(); i++)
                    expect(ItemStack.matches(expanded(EXTRA.get(i)),mc.player.getInventory().getItem(2+i)),
                            "client expanded cargo " + EXTRA.get(i));
                shot(mc,"taken");
            }
            case 23 -> run(mc,p -> verify(p,true));
            case 24 -> {
                mc.screen.onClose();
                return true;
            }
        }
        step++;
        ticks = 0;
        return false;
    }
}
