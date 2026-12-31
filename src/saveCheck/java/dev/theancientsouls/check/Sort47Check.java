package dev.theancientsouls.check;

import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.accessories.BackpackScreen;
import dev.theancientsouls.enchant.RuneMenu;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.*;
import static dev.theancientsouls.check.SaveCheck.expect;
import static org.lwjgl.glfw.GLFW.*;

/** Live client hooks and real server transactions in the disposable sort47 world. No OS input. */
public final class Sort47Check {
    private static CompletableFuture<Void> pending;
    private static int step,wait;
    private static SimpleContainer chest;

    private static void submit(Minecraft mc,Consumer<ServerPlayer> action) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void prepare(ServerPlayer p) {
        expect(saved(p).isEmpty() && p.getInventory().isEmpty(),"fresh sort fixture");
        p.setGameMode(GameType.SURVIVAL);
        var level=p.serverLevel();
        var pos=p.chunkPosition().getBlockAt(8,194,8);
        level.setBlockAndUpdate(pos.below(),Blocks.STONE_BRICKS.defaultBlockState());
        p.teleportTo(level,pos.getX()+.5,194,pos.getZ()+.5,0,10);
        p.resetFallDistance();
        p.getInventory().setItem(0,new ItemStack(Items.COPPER_INGOT,19));
        p.getInventory().setItem(9,new ItemStack(Items.COPPER_INGOT,10));
        p.getInventory().setItem(10,new ItemStack(Items.IRON_INGOT,5));
        p.getInventory().setItem(11,new ItemStack(Items.APPLE,4));
        p.inventoryMenu.broadcastFullState();
        chest=new SimpleContainer(27);
        chest.setItem(13,new ItemStack(Items.COPPER_INGOT,62));
        p.openMenu(new SimpleMenuProvider((id,inv,owner)->ChestMenu.threeRows(id,inv,chest),Blocks.CHEST.getName()));
    }

    private static void pack(ServerPlayer p) {
        var hide=new ItemStack(Items.RABBIT_HIDE);
        var bag=upgrade(assemble(false,hide),hide);
        var cargo=net.minecraft.core.NonNullList.withSize(10,ItemStack.EMPTY);
        cargo.set(4,new ItemStack(Items.IRON_INGOT,10));
        cargo.set(9,new ItemStack(Items.IRON_INGOT,30));
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(cargo));
        for (int i=22;i<=24;i++) expect(p.getInventory().getItem(i).isEmpty(),"pack fixture collision "+i);
        p.getInventory().setItem(22,new ItemStack(Items.FLINT,3));
        p.getInventory().setItem(23,new ItemStack(Items.QUARTZ,2));
        p.getInventory().setItem(24,new ItemStack(Items.LAPIS_LAZULI,7));
        replace(p,encode(p,List.of(bag,assemble(true,hide),ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
        refresh(p);
        openPack(p);
    }

    private static void shot(Minecraft mc,String scene) {
        var done=new CompletableFuture<Void>();
        pending=done;
        String path="sort47_"+scene+"_"+mc.getLanguageManager().getSelected()+".png";
        Screenshot.grab(mc.gameDirectory,path,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents c && "screenshot.success".equals(c.getKey())) {
                System.out.println("TAS_SORT47_IMAGE "+path);
                done.complete(null);
            } else done.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    private record Point(int x,int y) {}

    private static Point point(Minecraft mc,int slot) {
        var s=(AbstractContainerScreen<?>)mc.screen;
        var cell=mc.player.containerMenu.getSlot(slot);
        expect(cell.isActive(),"hidden slot "+slot);
        return new Point(s.getGuiLeft()+cell.x+8,s.getGuiTop()+cell.y+8);
    }

    // ClientHooks samples MouseHandler, not the cursor from the previous Render.Post. Keep the OS pointer untouched.
    private static void at(Minecraft mc,Point p,Runnable action) {
        try {
            var mouse=mc.mouseHandler;
            var x=MouseHandler.class.getDeclaredField("xpos");
            var y=MouseHandler.class.getDeclaredField("ypos");
            x.setAccessible(true);
            y.setAccessible(true);
            double oldX=mouse.xpos(),oldY=mouse.ypos();
            var window=mc.getWindow();
            try {
                x.setDouble(mouse,(p.x+.25)*window.getScreenWidth()/window.getGuiScaledWidth());
                y.setDouble(mouse,(p.y+.25)*window.getScreenHeight()/window.getGuiScaledHeight());
                action.run();
            } finally {
                x.setDouble(mouse,oldX);
                y.setDouble(mouse,oldY);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("local cursor injection failed",failure);
        }
    }

    private static boolean down(Minecraft mc,int code) {
        int mods=(TestModifiers.shift?GLFW_MOD_SHIFT:0)|(TestModifiers.ctrl?GLFW_MOD_CONTROL:0);
        return ClientHooks.onScreenKeyPressedPre(mc.screen,code,0,mods) || mc.screen.keyPressed(code,0,mods)
                || ClientHooks.onScreenKeyPressedPost(mc.screen,code,0,mods);
    }

    private static void up(Minecraft mc,int code) {
        if (!ClientHooks.onScreenKeyReleasedPre(mc.screen,code,0,0) && !mc.screen.keyReleased(code,0,0))
            ClientHooks.onScreenKeyReleasedPost(mc.screen,code,0,0);
    }

    private static void modifier(Minecraft mc,int code,boolean pressed) {
        if (code==0) return;
        if (code==GLFW_KEY_LEFT_CONTROL) TestModifiers.ctrl=pressed;
        else TestModifiers.shift=pressed;
        if (pressed) down(mc,code);
        else up(mc,code);
    }

    private static void key(Minecraft mc,int slot,int key,int mod,boolean allowed) {
        at(mc,slot<0?new Point(2,2):point(mc,slot),()->{
            modifier(mc,mod,true);
            try {
                boolean used=down(mc,key);
                up(mc,key);
                expect(used==allowed,"key "+key+" mod "+mod+" slot "+slot+" used "+used);
            } finally {
                modifier(mc,mod,false);
            }
        });
    }

    private static void press(Minecraft mc,Point p,int button) {
        at(mc,p,()->{
            var s=mc.screen;
            if (!ClientHooks.onScreenMouseClickedPre(s,p.x,p.y,button))
                ClientHooks.onScreenMouseClickedPost(s,p.x,p.y,button,s.mouseClicked(p.x,p.y,button));
        });
    }

    private static void release(Minecraft mc,Point p,int button) {
        at(mc,p,()->{
            var s=mc.screen;
            if (!ClientHooks.onScreenMouseReleasedPre(s,p.x,p.y,button))
                ClientHooks.onScreenMouseReleasedPost(s,p.x,p.y,button,s.mouseReleased(p.x,p.y,button));
        });
    }

    private static void drag(Minecraft mc,Point from,Point to) {
        at(mc,to,()->{
            var s=mc.screen;
            int dx=to.x-from.x,dy=to.y-from.y;
            if (!ClientHooks.onScreenMouseDragPre(s,to.x,to.y,0,dx,dy) && !s.mouseDragged(to.x,to.y,0,dx,dy))
                ClientHooks.onScreenMouseDragPost(s,to.x,to.y,0,dx,dy);
        });
    }

    // The last segment is deliberately delivered by the release only.
    private static void sweep(Minecraft mc,int shift,int first,int... trail) {
        Point p=point(mc,first);
        modifier(mc,shift,true);
        try {
            press(mc,p,0);
            for (int j=0;j+1<trail.length;j++) {
                Point q=point(mc,trail[j]);
                drag(mc,p,q);
                p=q;
            }
            release(mc,trail.length==0?p:point(mc,trail[trail.length-1]),0);
        } finally {
            modifier(mc,shift,false);
        }
    }

    private static void wheel(Minecraft mc,int slot,int delta) {
        at(mc,point(mc,slot),()->{
            var s=mc.screen;
            var p=point(mc,slot);
            if (!ClientHooks.onScreenMouseScrollPre(mc.mouseHandler,s,0,delta) && !s.mouseScrolled(p.x,p.y,0,delta))
                ClientHooks.onScreenMouseScrollPost(mc.mouseHandler,s,0,delta);
        });
    }

    private static List<Button> tools(Minecraft mc) {
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible && b.getClass().getSimpleName().equals("ToolButton")).toList();
    }

    private static void layout(Minecraft mc,boolean storage,boolean wide,String scene) {
        var s=(AbstractContainerScreen<?>)mc.screen;
        expect(s.width==(wide?480:320) && s.height==(wide?270:240),"scaled viewport "+s.width+"x"+s.height);
        var buttons=tools(mc);
        expect(buttons.size()==(wide?3:1)*(storage?2:1)+(storage?2:0),"tool count "+scene+" "+buttons.size());
        for (int i=0;i<buttons.size();i++) {
            var b=buttons.get(i);
            expect(b.getWidth()==8 && b.getHeight()==8,"expected 8x8 toolbar button in "+scene);
            int x=b.getX(),y=b.getY(),r=x+b.getWidth(),d=y+b.getHeight();
            expect(x>=0 && y>=0 && r<=s.width && d<=s.height,"tool outside "+scene);
            for (int j=0;j<i;j++) {
                var prior=buttons.get(j);
                expect(x>=prior.getX()+prior.getWidth() || y>=prior.getY()+prior.getHeight()
                        || r<=prior.getX() || d<=prior.getY(),"overlapping tools "+scene);
            }
            for (var slot:s.getMenu().slots) if (slot.isActive()) {
                int sx=s.getGuiLeft()+slot.x,sy=s.getGuiTop()+slot.y;
                expect(x>=sx+16 || y>=sy+16 || r<=sx || d<=sy,"tool on slot "+scene+" "+slot.index);
            }
        }
        shot(mc,scene);
    }

    private static void arrow(Minecraft mc,boolean store,boolean matching) {
        var buttons=tools(mc);
        var b=buttons.get((store?buttons.size():buttons.size()/2)-1);
        var p=new Point(b.getX()+b.getWidth()/2,b.getY()+b.getHeight()/2);
        expect(b.active,"disabled arrow "+store);
        int mod=matching?GLFW_KEY_LEFT_SHIFT:0;
        modifier(mc,mod,true);
        try {
            press(mc,p,0);
            release(mc,p,0);
        } finally {
            modifier(mc,mod,false);
        }
    }

    private static void resize(Minecraft mc,boolean wide) {
        mc.options.guiScale().set(2);
        mc.getWindow().setWindowed(wide?960:640,wide?540:480);
        mc.resizeDisplay();
    }

    private static void secondChest(ServerPlayer p) {
        expect(chest.countItem(Items.COPPER_INGOT)==71 && p.getInventory().countItem(Items.COPPER_INGOT)==20,
                "close clears unsent intents");
        chest=new SimpleContainer(54);
        for (int i=0;i<9;i++) chest.setItem(i,new ItemStack(Items.GOLD_NUGGET,i+1));
        chest.setItem(10,new ItemStack(Items.REDSTONE,2));
        chest.setItem(11,new ItemStack(Items.DIAMOND,3));
        chest.setItem(19,new ItemStack(Items.COAL,4));
        chest.setItem(26,new ItemStack(Items.EMERALD,6));
        p.openMenu(new SimpleMenuProvider((id,inv,owner)->ChestMenu.sixRows(id,inv,chest),Blocks.CHEST.getName()));
    }

    public static boolean tick(Minecraft mc) {
        if (mc.getOverlay()!=null || mc.player.tickCount<15) return false;
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        var m=mc.player.containerMenu;
        var inv=mc.player.getInventory();
        if (++wait<8) return false;
        expect(wait<135,"sort47 timeout step "+step+" "+mc.screen+" "+inv.items+" "+m.getItems());
        switch(step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                expect(SaveCheck.WORLD_LABEL.equals(mc.getSingleplayerServer().getWorldData().getLevelName()),"foreign world");
                resize(mc,false);
                submit(mc,Sort47Check::prepare);
            }
            case 1 -> {
                if (!(m instanceof ChestMenu) || mc.screen==null || m.getSlot(13).getItem().getCount()!=62) return false;
                layout(mc,true,false,"chest");
            }
            case 2 -> arrow(mc,true,true);
            case 3 -> {
                if (m.getSlot(0).getItem().getCount()!=8) return false;
                expect(m.getSlot(13).getItem().getCount()==64 && inv.getItem(9).isEmpty() && inv.getItem(10).getCount()==5,"matching button");
                wheel(mc,0,-1);
                wheel(mc,0,-1);
                wheel(mc,0,-1);
                wheel(mc,0,1);
            }
            case 4 -> {
                if (m.getSlot(0).getItem().getCount()!=6 || wait<22) return false;
                expect(inv.getItem(9).getCount()==2,"continuous wheel receipts");
                key(mc,27,GLFW_KEY_X,0,true);
            }
            case 5 -> {
                if (!m.getSlot(2).hasItem()) return false;
                expect(m.getSlot(1).getItem().is(Items.IRON_INGOT) && m.getSlot(2).getItem().is(Items.APPLE),"all deposit");
                key(mc,1,GLFW_KEY_Z,0,false);
                at(mc,point(mc,1),()->expect(!down(mc,GLFW_KEY_Z),"old sweep key consumed"));
                for (int i:new int[]{2,1}) {
                    var p=point(mc,i);
                    at(mc,p,()->{
                        mc.screen.mouseMoved(p.x,p.y);
                        NeoForge.EVENT_BUS.post(new ScreenEvent.Render.Post(mc.screen,
                                new GuiGraphics(mc,mc.renderBuffers().bufferSource()),p.x,p.y,0));
                    });
                }
                up(mc,GLFW_KEY_Z);
            }
            case 6 -> {
                expect(m.getSlot(1).getItem().getCount()==5 && m.getSlot(2).getItem().getCount()==4,"Z moved items");
                modifier(mc,GLFW_KEY_LEFT_SHIFT,true);
                press(mc,point(mc,1),0);
            }
            case 7 -> {
                expect(m.getSlot(1).getItem().getCount()==5 && m.getCarried().isEmpty(),"pending first cell moved");
                modifier(mc,GLFW_KEY_LEFT_SHIFT,false);
                release(mc,point(mc,1),0);
            }
            case 8 -> {
                expect(m.getSlot(1).getItem().getCount()==5 && m.getCarried().isEmpty(),"cancelled first cell moved");
                sweep(mc,GLFW_KEY_LEFT_SHIFT,1,2,1);
            }
            case 9 -> {
                if (m.getSlot(2).hasItem()) return false;
                expect(!m.getSlot(1).hasItem() && inv.countItem(Items.APPLE)==4 && inv.countItem(Items.IRON_INGOT)==5,"backtrack");
                key(mc,13,GLFW_KEY_R,0,true);
            }
            case 10 -> {
                if (m.getSlot(0).getItem().getCount()!=64) return false;
                expect(m.getSlot(1).getItem().getCount()==8 && inv.getItem(0).getCount()==19,"sort compact");
                key(mc,0,GLFW_KEY_R,GLFW_KEY_LEFT_CONTROL,true);
            }
            case 11 -> {
                if (m.getSlot(9).getItem().getCount()!=8) return false;
                expect(!m.getSlot(1).hasItem(),"columns");
                key(mc,9,GLFW_KEY_R,GLFW_KEY_LEFT_SHIFT,true);
            }
            case 12 -> {
                if (m.getSlot(1).getItem().getCount()!=8) return false;
                expect(!m.getSlot(9).hasItem() && m.getSlot(27).getItem().is(Items.IRON_INGOT),"rows");
                key(mc,27,GLFW_KEY_X,GLFW_KEY_LEFT_CONTROL,true);
            }
            case 13 -> {
                if (!m.getSlot(2).getItem().is(Items.IRON_INGOT)) return false;
                expect(inv.countItem(Items.IRON_INGOT)==0 && inv.countItem(Items.APPLE)==4,"pointed deposit");
                key(mc,27,GLFW_KEY_X,GLFW_KEY_LEFT_CONTROL,false);
                key(mc,-1,GLFW_KEY_X,GLFW_KEY_LEFT_CONTROL,false);
            }
            case 14 -> {
                expect(m.getSlot(2).getItem().getCount()==5 && inv.countItem(Items.APPLE)==4,"stale pointed item");
                key(mc,2,GLFW_KEY_X,GLFW_KEY_LEFT_CONTROL,true);
            }
            case 15 -> {
                if (inv.countItem(Items.IRON_INGOT)!=5) return false;
                resize(mc,true);
            }
            case 16 -> layout(mc,true,true,"chest_wide");
            case 17 -> {
                wheel(mc,0,-6);
                mc.screen.onClose();
            }
            case 18 -> {
                if (mc.screen!=null) return false;
                submit(mc,Sort47Check::secondChest);
            }
            case 19 -> {
                if (!(m instanceof ChestMenu c) || c.getRowCount()!=6 || mc.screen==null || !m.getSlot(8).hasItem()) return false;
                layout(mc,true,true,"double_wide");
            }
            case 20 -> resize(mc,false);
            case 21 -> layout(mc,true,false,"double");
            case 22 -> sweep(mc,GLFW_KEY_RIGHT_SHIFT,0,8,0,54);
            case 23 -> {
                if (inv.countItem(Items.GOLD_NUGGET)!=45) return false;
                for (int i=0;i<9;i++) expect(!m.getSlot(i).hasItem(),"missed sweep "+i);
                expect(inv.countItem(Items.IRON_INGOT)==5 && inv.countItem(Items.APPLE)==4
                        && inv.getItem(0).getCount()==19,"cross-side sweep changed main");
                sweep(mc,GLFW_KEY_LEFT_SHIFT,20,0);
            }
            case 24 -> {
                if (inv.countItem(Items.REDSTONE)!=2) return false;
                expect(m.getSlot(11).getItem().getCount()==3 && m.getSlot(19).getItem().getCount()==4,
                        "reverse diagonal touched neighbors");
                sweep(mc,GLFW_KEY_RIGHT_SHIFT,26);
            }
            case 25 -> {
                if (inv.countItem(Items.EMERALD)!=6) return false;
                expect(!m.getSlot(26).hasItem() && inv.getItem(8).is(Items.EMERALD)
                        && m.getCarried().isEmpty(),"vanilla shift click must quick move to hotbar once");
                arrow(mc,false,false);
            }
            case 26 -> {
                if (inv.countItem(Items.DIAMOND)!=3 || inv.countItem(Items.COAL)!=4) return false;
                arrow(mc,true,false);
            }
            case 27 -> {
                if (inv.countItem(Items.DIAMOND)!=0 || inv.countItem(Items.IRON_INGOT)!=0) return false;
                expect(inv.countItem(Items.GOLD_NUGGET)==0 && inv.getItem(0).getCount()==19
                        && inv.getItem(8).getCount()==6,"store arrow protects quickbar");
                arrow(mc,false,false);
            }
            case 28 -> {
                if (inv.countItem(Items.IRON_INGOT)!=5 || inv.countItem(Items.GOLD_NUGGET)!=45) return false;
                mc.screen.onClose();
            }
            case 29 -> {
                if (mc.screen!=null) return false;
                submit(mc,p->{
                    expect(chest.isEmpty() && p.getInventory().countItem(Items.GOLD_NUGGET)==45
                            && p.getInventory().countItem(Items.DIAMOND)==3 && p.getInventory().countItem(Items.COAL)==4
                            && p.getInventory().countItem(Items.REDSTONE)==2 && p.getInventory().countItem(Items.EMERALD)==6,
                            "double chest server conservation");
                    p.openMenu(new SimpleMenuProvider((id,inv2,owner)->new CraftingMenu(id,inv2),Blocks.CRAFTING_TABLE.getName()));
                });
            }
            case 30 -> {
                if (!(m instanceof CraftingMenu) || mc.screen==null) return false;
                key(mc,1,GLFW_KEY_R,0,false);
                key(mc,10,GLFW_KEY_X,0,false);
                key(mc,10,GLFW_KEY_R,0,true);
                layout(mc,false,false,"crafting");
            }
            case 31 -> {
                expect(inv.getItem(0).getCount()==19 && inv.countItem(Items.APPLE)==4,"crafting preserved");
                resize(mc,true);
            }
            case 32 -> layout(mc,false,true,"crafting_wide");
            case 33 -> mc.screen.onClose();
            case 34 -> {
                if (mc.screen!=null) return false;
                resize(mc,false);
                submit(mc,Sort47Check::pack);
            }
            case 35 -> {
                if (!(mc.screen instanceof BackpackScreen) || ((AccessoriesMenu)m).quickCapacity()!=10) return false;
                expect(m.getSlot(PACK+9).isActive() && !m.getSlot(PACK+10).isActive()
                        && m.getSlot(BELT).isActive() && !m.getSlot(BELT+4).isActive(),"real pack slot mask");
                layout(mc,true,false,"bag");
            }
            case 36 -> key(mc,PACK+9,GLFW_KEY_R,0,true);
            case 37 -> {
                if (m.getSlot(PACK).getItem().getCount()!=40) return false;
                key(mc,ITEMS+9,GLFW_KEY_X,GLFW_KEY_LEFT_SHIFT,true);
            }
            case 38 -> {
                if (m.getSlot(PACK).getItem().getCount()!=45) return false;
                expect(inv.countItem(Items.IRON_INGOT)==0 && inv.countItem(Items.APPLE)==4,"match-only pack transfer");
                wheel(mc,PACK,-3);
            }
            case 39 -> {
                if (m.getSlot(PACK).getItem().getCount()!=42) return false;
                expect(inv.countItem(Items.IRON_INGOT)==3 && inv.getItem(0).getCount()==19,"pack receipts");
                sweep(mc,GLFW_KEY_RIGHT_SHIFT,ITEMS+22);
            }
            case 40 -> {
                if (!m.getSlot(PACK+1).hasItem()) return false;
                expect(m.getSlot(PACK+1).getItem().is(Items.FLINT) && m.getSlot(PACK+1).getItem().getCount()==3
                        && inv.getItem(22).isEmpty() && !m.getSlot(BELT).hasItem(),"single click must prefer pack");
                sweep(mc,GLFW_KEY_LEFT_SHIFT,ITEMS+23,ITEMS+24,ITEMS+23);
            }
            case 41 -> {
                if (!m.getSlot(PACK+3).hasItem()) return false;
                expect(m.getSlot(PACK+2).getItem().is(Items.QUARTZ) && m.getSlot(PACK+3).getItem().is(Items.LAPIS_LAZULI)
                        && inv.getItem(23).isEmpty() && inv.getItem(24).isEmpty() && !m.getSlot(BELT+1).hasItem()
                        && !m.getSlot(BELT).hasItem(),"both swipe slots must route to pack");
                resize(mc,true);
            }
            case 42 -> layout(mc,true,true,"bag_wide");
            case 43 -> mc.screen.onClose();
            case 44 -> {
                if (mc.screen!=null) return false;
                submit(mc,p->{
                    var bag=equipped(p,0).get(DataComponents.CONTAINER);
                    var belt=equipped(p,1).get(DataComponents.CONTAINER);
                    expect(bag.getStackInSlot(0).getCount()==42 && bag.getStackInSlot(1).getCount()==3
                            && bag.getStackInSlot(2).getCount()==2 && bag.getStackInSlot(3).getCount()==7
                            && (belt==null || belt.getSlots()==0) && bag.getSlots()==4 && p.getInventory().countItem(Items.IRON_INGOT)==3
                            && p.getInventory().getItem(0).getCount()==19 && p.getInventory().getItem(8).getCount()==6,
                            "committed pack contents and protected belt, quickbar");
                });
            }
            case 45 -> submit(mc,p->{
                var pos=p.blockPosition().east();
                p.serverLevel().setBlockAndUpdate(pos,Blocks.ENCHANTING_TABLE.defaultBlockState());
                p.gameMode.useItemOn(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));
                expect(p.containerMenu instanceof RuneMenu,"enchanting table did not open RuneMenu");
            });
            case 46 -> {
                if (!(m instanceof RuneMenu) || mc.screen==null) return false;
                key(mc,RuneMenu.TARGET,GLFW_KEY_R,0,false);
                key(mc,54,GLFW_KEY_X,0,false);
                layout(mc,false,true,"runes_wide");
            }
            case 47 -> resize(mc,false);
            case 48 -> layout(mc,false,false,"runes");
            case 49 -> mc.screen.onClose();
            case 50 -> {
                if (mc.screen!=null) return false;
                submit(mc,p->p.openMenu(new SimpleMenuProvider((id,inv2,owner)->new HopperMenu(id,inv2),
                        Blocks.HOPPER.getName())));
            }
            case 51 -> {
                if (!(m instanceof HopperMenu) || mc.screen==null) return false;
                layout(mc,true,false,"hopper");
            }
            case 52 -> resize(mc,true);
            case 53 -> layout(mc,true,true,"hopper_wide");
            case 54 -> mc.screen.onClose();
            case 55 -> {
                System.out.println("TAS_SORT47_OK directional buttons, X/R modifiers, inert Z, wheel, first cell, cancel, nine slots, diagonal, backtrack, queue close, crafting and rune exclusions, hopper, ten-slot pack and belt");
                return true;
            }
        }
        System.out.println("TAS_SORT47_STEP "+step);
        step++;
        wait=0;
        return false;
    }
}
