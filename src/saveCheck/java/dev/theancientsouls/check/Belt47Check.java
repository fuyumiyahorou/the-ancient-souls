package dev.theancientsouls.check;

import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.accessories.BackpackScreen;
import dev.theancientsouls.accessories.BeltWheel;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Run only in a fresh FIELD world. The wheel and its use request are actual client inputs. */
public final class Belt47Check {
    private static int step,wait;
    private static CompletableFuture<Void> pending;
    private static void submit(Minecraft mc,Consumer<ServerPlayer> action) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->action.accept(server.getPlayerList().getPlayer(id)));
    }
    private static void shot(Minecraft mc,String scene) {
        var done=new CompletableFuture<Void>();
        pending=done;
        String path="belt47_"+scene+(Boolean.getBoolean("tas.uiEnglish")?"_en":"_zh")+".png";
        Screenshot.grab(mc.gameDirectory,path,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents c && "screenshot.success".equals(c.getKey())) {
                System.out.println("TAS_BELT47_IMAGE "+path);
                done.complete(null);
            } else done.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }
    private static ItemStack sword,shield;
    private static void prepare(ServerPlayer p) {
        expect(saved(p).isEmpty() && p.getInventory().isEmpty(),"fresh belt fixture");
        p.setGameMode(GameType.SURVIVAL);
        var world=p.serverLevel();
        for (var pos:BlockPos.betweenClosed(5,214,5,11,214,11))
            world.setBlockAndUpdate(pos,Blocks.STONE_BRICKS.defaultBlockState());
        p.teleportTo(world,8.5,215,8.5,180,10);
        p.resetFallDistance();
        var hide=new ItemStack(Items.RABBIT_HIDE);
        var bag=assemble(false,hide);
        var belt=assemble(true,hide);
        for (int i=0;i<18;i++) bag=upgrade(bag,hide);
        for (int i=0;i<4;i++) belt=upgrade(belt,hide);
        var supplies=List.of(Items.WHEAT,Items.CARROT,Items.BREAD,Items.MELON_SLICE,Items.COOKED_CHICKEN,
                Items.COOKED_BEEF,Items.SWEET_BERRIES,Items.HONEYCOMB,Items.POTATO,Items.OAK_LOG,Items.STICK,
                Items.OAK_PLANKS,Items.STRING,Items.FLINT,Items.LEATHER,Items.COAL,Items.CHARCOAL,Items.TORCH,
                Items.COBBLESTONE,Items.COPPER_INGOT,Items.IRON_INGOT,Items.GOLD_INGOT,Items.REDSTONE,
                Items.LAPIS_LAZULI,Items.AMETHYST_SHARD,Items.EMERALD,Items.DIAMOND);
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(IntStream.range(0,27)
                .mapToObj(i->new ItemStack(supplies.get(i),28-i)).toList()));
        belt.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.ENDER_PEARL,3),new ItemStack(Items.TORCH,12),new ItemStack(Items.APPLE,4),
                new ItemStack(Items.POTION),new ItemStack(Items.COOKED_BEEF,5),new ItemStack(Items.GOLDEN_APPLE),
                dev.theancientsouls.trauma.Trauma.BANDAGE.toStack(),new ItemStack(Items.SNOWBALL,8))));
        replace(p,encode(p,List.of(bag,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
        sword=Equipment.create("sword","iron");
        var template=EquipmentTemplate.SHIELD;
        shield=template.assemble(IntStream.range(0,template.size()).mapToObj(i->template.options(i).getFirst()).toList());
        expect(!sword.isEmpty() && !shield.isEmpty(),"valid assembled sword and shield");
        p.setItemInHand(InteractionHand.MAIN_HAND,sword.copy());
        p.setItemInHand(InteractionHand.OFF_HAND,shield.copy());
        p.getFoodData().setFoodLevel(7);
        refresh(p);
        p.inventoryMenu.broadcastFullState();
        openPack(p);
    }
    private static void count(ServerPlayer p,int snow,int apples) {
        var contents=equipped(p,1).get(DataComponents.CONTAINER);
        expect(contents!=null && contents.getSlots()==8 && contents.getStackInSlot(7).getCount()==snow
                && contents.getStackInSlot(2).getCount()==apples,"direct use and cancel counts "+snow+"/"+apples);
        expect(ItemStack.matches(p.getMainHandItem(),sword) && ItemStack.matches(p.getOffhandItem(),shield)
                && p.getInventory().countItem(Items.SNOWBALL)==0 && p.getInventory().countItem(Items.APPLE)==0,
                "hands or inventory changed");
    }
    private static int prompts;
    private static Object lastNotice;
    private static boolean grabbed;
    private static void monitor(Minecraft mc) {
        expect(mc.screen==null && mc.mouseHandler.isMouseGrabbed()==grabbed,"empty belt opened a screen or moved focus");
        try {
            var field=net.minecraft.client.gui.Gui.class.getDeclaredField("overlayMessageString");
            field.setAccessible(true);
            var notice=(net.minecraft.network.chat.Component)field.get(mc.gui);
            if (notice!=null && notice!=lastNotice && notice.getContents() instanceof TranslatableContents c &&
                    c.getKey().endsWith(".empty_belt")) prompts++;
            lastNotice=notice;
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }
    private static void press(boolean down) {
        BeltWheel.KEY.setDown(down);
        KeyMapping.click(BeltWheel.KEY.getKey());
    }
    // The hidden client never moves the OS cursor. Set only the coordinates read
    // by the vanilla Screen callback and by the next rendered selection preview.
    private static void point(Minecraft mc,int dx,int dy) {
        try {
            var mouse=mc.mouseHandler;
            var x=net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
            var y=net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
            x.setAccessible(true);
            y.setAccessible(true);
            x.setDouble(mouse,(mc.screen.width/2.0+dx)*mc.getWindow().getScreenWidth()/mc.screen.width);
            y.setDouble(mouse,(mc.screen.height/2.0+dy)*mc.getWindow().getScreenHeight()/mc.screen.height);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }
    private static void release(Minecraft mc,int dx,int dy) {
        point(mc,dx,dy);
        expect(mc.screen.keyReleased(BeltWheel.KEY.getKey().getValue(),0,0),"belt release");
    }
    private static ItemStack first(ServerPlayer p) {
        var content=equipped(p,1).getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY);
        return content.getSlots()==0?ItemStack.EMPTY:content.getStackInSlot(0);
    }

    // Count actual outbound actions: a repeated release could be rejected by the server
    // as a stale ticket, leaving item counts apparently correct.
    private static final class Actions extends ChannelOutboundHandlerAdapter {
        private volatile int opened,swaps,uses;
        @Override public void write(ChannelHandlerContext ctx,Object msg,ChannelPromise promise) throws Exception {
            if (msg instanceof ServerboundCustomPayloadPacket packet) {
                switch (packet.payload().type().id().getPath()) {
                    case "belt_request" -> opened++;
                    case "belt_swap" -> swaps++;
                    case "belt_choose" -> uses++;
                }
            }
            super.write(ctx,msg,promise);
        }
    }
    private static final Actions actions=new Actions();

    private static void key(Minecraft mc,int key,int action,int mods) {
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(),key,0,action,mods);
    }

    private static void selectDeposit(Minecraft mc,int shift) {
        key(mc,shift,GLFW.GLFW_PRESS,GLFW.GLFW_MOD_SHIFT);
        point(mc,55,0);
    }

    private static void deposit(Minecraft mc,int shift) {
        // Dispatch both halves of the left click, followed by N and Shift releases.
        // No operating-system input, cursor movement or focus change is needed.
        try {
            var button=net.minecraft.client.MouseHandler.class.getDeclaredMethod("onPress",
                    long.class,int.class,int.class,int.class);
            button.setAccessible(true);
            long window=mc.getWindow().getWindow();
            button.invoke(mc.mouseHandler,window,0,GLFW.GLFW_PRESS,GLFW.GLFW_MOD_SHIFT);
            expect(mc.screen==null,"deposit did not close wheel");
            button.invoke(mc.mouseHandler,window,0,GLFW.GLFW_RELEASE,GLFW.GLFW_MOD_SHIFT);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        key(mc,BeltWheel.KEY.getKey().getValue(),GLFW.GLFW_RELEASE,GLFW.GLFW_MOD_SHIFT);
        key(mc,shift,GLFW.GLFW_RELEASE,0);
    }

    private static void preview(Minecraft mc,boolean full,String scene) {
        // Look at the right-hand sector in the rendered framebuffer, allowing the
        // wheel to move vertically when the HUD gains additional health rows.
        int rgb=full ? 0xef6b62 : 0x87ed88;
        int ink=0;
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int scale=(int)mc.getWindow().getGuiScale();
            int cx=mc.screen.width/2,cy=mc.screen.height/2;
            for (int x=cx+22;x<=cx+76;x++) for (int y=Math.max(0,cy-80);y<=cy+16;y++)
                if (Integer.reverseBytes(image.getPixelRGBA(x*scale,y*scale))>>>8==rgb) ink++;
        }
        expect(ink>=80,"missing "+scene+" selection border "+ink);
        shot(mc,scene);
    }

    private static void checkDeposit(Minecraft mc,int attempt) {
        int expected=attempt==1 ? 1 : 16;
        var hand=attempt==1 ? ItemStack.EMPTY : new ItemStack(Items.SNOWBALL);
        expect(actions.opened==attempt && actions.swaps==attempt && actions.uses==0,
                "deposit requests "+actions.opened+"/"+actions.swaps+"/"+actions.uses);
        expect(ItemStack.matches(mc.player.getMainHandItem(),hand) && ItemStack.matches(mc.player.getOffhandItem(),shield)
                && !BeltWheel.KEY.isDown(),"client deposit hand or release "+attempt);
        submit(mc,p->{
            var contents=equipped(p,1).get(DataComponents.CONTAINER);
            expect(contents!=null && contents.getSlots()==2 && contents.getStackInSlot(0).isEmpty()
                    && ItemStack.matches(contents.getStackInSlot(1),new ItemStack(Items.SNOWBALL,expected))
                    && ItemStack.matches(p.getMainHandItem(),hand) && ItemStack.matches(p.getOffhandItem(),shield)
                    && p.getInventory().countItem(Items.SNOWBALL)==hand.getCount(),"wrong slot or remainder "+attempt);
            if (attempt==1) {
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SNOWBALL,16));
                p.inventoryMenu.broadcastChanges();
            }
        });
    }
    public static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
            wait=0;
        }
        mc.gui.getChat().clearMessages(false);
        mc.getToasts().clear();
        if (step<53 && mc.screen instanceof BeltWheel) BeltWheel.KEY.setDown(false);
        if (step>=18 && step<=21) monitor(mc);
        if (step==19) press(true); // repeated keyboard clicks while held
        if (++wait<(step==0?30:step==12?55:step==19?32:12)) return false;
        expect(wait<160,"belt47 step "+step+" "+mc.screen);
        if (!(switch(step) {
            case 1,2,14,15,35,36,70,71 -> mc.screen instanceof BackpackScreen;
            case 4,5,8,11,23,24,26,30,31,32,38,41,44,45,48,51,55,56,57,60,61,62,65,66,67 ->
                    mc.screen instanceof BeltWheel;
            default -> mc.screen==null;
        })) return false;
        wait=0;
        switch(step++) {
            case 0 -> submit(mc,Belt47Check::prepare);
            case 1 -> {
                var menu=(AccessoriesMenu)mc.player.containerMenu;
                expect(menu.quickCapacity()==27 && menu.getSlot(AccessoriesMenu.PACK+26).getItem().is(Items.DIAMOND)
                        && menu.getSlot(AccessoriesMenu.BELT+7).getItem().getCount()==8,"expanded UI");
                shot(mc,"storage");
            }
            case 2 -> mc.screen.onClose();
            case 3,7,10,22,25,29,37,40,43,47,50 -> press(true);
            case 4 -> shot(mc,"wheel");
            case 5 -> mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
            case 6 -> submit(mc,p->count(p,8,4));
            case 8 -> expect(mc.screen.mouseClicked(mc.screen.width/2-39,mc.screen.height/2-39,0),"snowball click");
            case 9 -> submit(mc,p->count(p,7,4));
            case 11 -> expect(mc.screen.mouseClicked(mc.screen.width/2+54,mc.screen.height/2,1),"apple hold");
            case 12 -> {
                mc.options.keyUse.setDown(false);
                submit(mc,p->count(p,7,3));
            }
            case 13 -> KeyMapping.click(ClientKeys.PACK.getKey());
            case 14 -> {
                var menu=(AccessoriesMenu)mc.player.containerMenu;
                expect(menu.getSlot(AccessoriesMenu.BELT+7).getItem().getCount()==7
                        && menu.getSlot(AccessoriesMenu.BELT+2).getItem().getCount()==3,"reopen belt synchronization");
                shot(mc,"spent");
            }
            case 15 -> mc.screen.onClose();
            case 16 -> submit(mc,p->{
                var belt=equipped(p,1).copy();
                replace(p,encode(p,List.of(equipped(p,0),ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
                p.getInventory().setItem(12,belt);
                refresh(p);
                p.inventoryMenu.broadcastFullState();
            });
            case 17 -> {
                expect(mc.player.getInventory().getItem(12).is(POUCH_BELT.get()),"inventory-only belt");
                grabbed=mc.mouseHandler.isMouseGrabbed();
                press(false); // tap and release in one client tick
            }
            case 18 -> {
                expect(prompts==1,"one tap hint "+prompts);
                press(true);
            }
            case 19 -> {
                expect(prompts==2,"one hold hint "+prompts);
                BeltWheel.KEY.setDown(false);
            }
            case 20 -> {
                expect(prompts==2,"release retriggered");
                submit(mc,p->{
                    expect(equipped(p,1).isEmpty() && ItemStack.matches(p.getMainHandItem(),sword)
                            && ItemStack.matches(p.getOffhandItem(),shield),"empty belt use");
                    var small=assemble(true,new ItemStack(Items.RABBIT_HIDE));
                    small.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.SNOWBALL,2))));
                    replace(p,encode(p,List.of(equipped(p,0),small,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
                    refresh(p);
                });
            }
            case 21 -> expect(prompts==2,"late empty response");
            case 23 -> shot(mc,"four");
            case 24 -> mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
            case 26 -> expect(mc.screen.mouseClicked(mc.screen.width/2,mc.screen.height/2-50,0),"four-slot use");
            case 27 -> submit(mc,p->{
                var belt=equipped(p,1);
                expect(capacity(belt)==4 && belt.get(DataComponents.CONTAINER).getStackInSlot(0).getCount()==1,
                        "four-slot cancel then single use");
            });
            case 28 -> submit(mc,p->{
                for (int i=0;i<36;i++) if (p.getInventory().getItem(i).isEmpty())
                    p.getInventory().setItem(i,new ItemStack(Items.STICK));
                expect(p.getInventory().getFreeSlot()<0 && ItemStack.matches(p.getMainHandItem(),sword),"full inventory");
                p.inventoryMenu.broadcastFullState();
            });
            case 30 -> point(mc,0,-55);
            case 31 -> shot(mc,"swap_before");
            case 32,38,45,48,51 -> release(mc,0,-55);
            case 33 -> {
                expect(mc.player.getMainHandItem().is(Items.SNOWBALL),"client hotbar not refreshed");
                submit(mc,p->expect(ItemStack.matches(first(p),sword) &&
                        ItemStack.matches(p.getOffhandItem(),shield) && p.getMainHandItem().is(Items.SNOWBALL)
                        && p.getMainHandItem().getCount()==1 && p.getInventory().getFreeSlot()<0,"full exchange"));
            }
            case 34 -> KeyMapping.click(ClientKeys.PACK.getKey());
            case 35 -> {
                var menu=(AccessoriesMenu)mc.player.containerMenu;
                expect(ItemStack.matches(menu.getSlot(AccessoriesMenu.BELT).getItem(),sword) &&
                        mc.player.getMainHandItem().is(Items.SNOWBALL),"reopened belt exchange");
                shot(mc,"swap_after");
            }
            case 36 -> mc.screen.onClose();
            case 39 -> submit(mc,p->expect(ItemStack.matches(p.getMainHandItem(),sword) &&
                    first(p).is(Items.SNOWBALL),"reverse exchange"));
            case 41 -> release(mc,55,0); // an empty sector
            case 42 -> submit(mc,p->expect(ItemStack.matches(p.getMainHandItem(),sword) &&
                    first(p).is(Items.SNOWBALL),"empty sector moved hand"));
            case 44 -> submit(mc,p->{
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.DIAMOND,3));
                p.inventoryMenu.broadcastChanges();
            });
            case 46 -> submit(mc,p->{
                expect(p.getMainHandItem().is(Items.DIAMOND) && p.getMainHandItem().getCount()==3 &&
                        first(p).is(Items.SNOWBALL),"stale quote swapped");
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SHULKER_BOX));
                p.inventoryMenu.broadcastChanges();
            });
            case 49 -> submit(mc,p->{
                expect(p.getMainHandItem().is(Items.SHULKER_BOX) && first(p).is(Items.SNOWBALL),"nested storage");
                p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                p.inventoryMenu.broadcastChanges();
            });
            case 52 -> submit(mc,p->expect(p.getMainHandItem().is(Items.SNOWBALL) && first(p).isEmpty() &&
                    ItemStack.matches(p.getOffhandItem(),shield),"empty hand pickup"));
            case 53 -> {
                var link=mc.getConnection().getConnection();
                expect(link.isMemoryConnection(),"local belt test only");
                link.channel().pipeline().addLast("tas_belt_actions",actions);
                for (String key:List.of("wheel","wheel_put","wheel_full"))
                    expect(I18n.exists("accessories.the_ancient_souls."+key),"missing belt message "+key);
            }
            case 54,59,64 -> key(mc,BeltWheel.KEY.getKey().getValue(),GLFW.GLFW_PRESS,0);
            case 55,65 -> selectDeposit(mc,GLFW.GLFW_KEY_LEFT_SHIFT);
            case 60 -> selectDeposit(mc,GLFW.GLFW_KEY_RIGHT_SHIFT);
            case 56 -> preview(mc,false,"deposit_empty");
            case 61 -> preview(mc,false,"deposit_merge");
            case 66 -> preview(mc,true,"deposit_full");
            case 57,67 -> deposit(mc,GLFW.GLFW_KEY_LEFT_SHIFT);
            case 62 -> deposit(mc,GLFW.GLFW_KEY_RIGHT_SHIFT);
            case 58 -> checkDeposit(mc,1);
            case 63 -> checkDeposit(mc,2);
            case 68 -> checkDeposit(mc,3);
            case 69 -> KeyMapping.click(ClientKeys.PACK.getKey());
            case 70 -> {
                var menu=(AccessoriesMenu)mc.player.containerMenu;
                for (int i=0;i<4;i++) {
                    var stack=menu.getSlot(AccessoriesMenu.BELT+i).getItem();
                    expect(i==1 ? ItemStack.matches(stack,new ItemStack(Items.SNOWBALL,16)) : stack.isEmpty(),
                            "reopened deposit slot "+i);
                }
                expect(ItemStack.matches(mc.player.getMainHandItem(),new ItemStack(Items.SNOWBALL)),"deposit remainder");
                shot(mc,"deposit_after");
            }
            case 71 -> mc.screen.onClose();
            case 72 -> {
                mc.getConnection().getConnection().channel().pipeline().remove("tas_belt_actions");
                expect(actions.opened==3 && actions.swaps==3 && actions.uses==0,"late belt action");
                System.out.println("TAS_BELT56_OK deposit=empty+merge+full shifts=left+right preview=green+red requests=3 transfers=3 uses=0 belt=16 hand=1");
                System.out.println("TAS_BELT47_OK slots=27+8 escape=unchanged instant=8->7 held=4->3 hands=restored empty=2 focus=unchanged four=2->1 swap=full+reverse+emptyHand rejected=emptySector+stale+storage");
                return true;
            }
        }
        return false;
    }
}
