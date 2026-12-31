package dev.theancientsouls.check;

import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.accessories.AccessoriesScreen;
import dev.theancientsouls.accessories.BackpackScreen;
import dev.theancientsouls.clienthud.ClientKeys;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.ClientHooks;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.BELT;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;
import static dev.theancientsouls.accessories.AccessoriesMenu.PACK;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Real screen hooks, menu traffic and persisted item components. Disposable integrated world only. */
public final class Bag48Check {
    private static final int MAIN=ITEMS+9;
    private static int step,ticks,opened;
    private static CompletableFuture<Void> pending;

    private static ItemStack sample(int count) {
        if (count==0) return ItemStack.EMPTY;
        var copper=new ItemStack(Items.COPPER_INGOT,count);
        copper.set(DataComponents.CUSTOM_NAME,Component.literal("Batch 48"));
        return copper;
    }
    private static void prepare(ServerPlayer p) {
        expect(saved(p).isEmpty()&&p.getInventory().isEmpty(),"fresh bag48 fixture");
        p.setGameMode(GameType.SURVIVAL);
        var level=p.serverLevel();
        var feet=p.chunkPosition().getBlockAt(8,238,8);
        level.setBlockAndUpdate(feet.below(),Blocks.STONE_BRICKS.defaultBlockState());
        p.teleportTo(level,feet.getX()+.5,feet.getY(),feet.getZ()+.5,180,8);
        p.resetFallDistance();
        var hide=new ItemStack(Items.RABBIT_HIDE);
        var bag=upgrade(assemble(false,hide),hide);
        var starter=net.minecraft.core.NonNullList.withSize(10,ItemStack.EMPTY);
        starter.set(9,new ItemStack(Items.STICK,63));
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(starter));
        var belt=assemble(true,hide);
        belt.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.TORCH,7))));
        replace(p,encode(p,List.of(bag,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
        p.getInventory().setItem(0,new ItemStack(Items.COPPER_INGOT,19));
        p.getInventory().setItem(9,sample(17));
        p.getInventory().setItem(10,new ItemStack(Items.APPLE,3));
        p.getInventory().setItem(11,new ItemStack(Items.IRON_INGOT,5));
        p.getInventory().setItem(12,new ItemStack(Items.LAPIS_LAZULI,6));
        p.getInventory().setItem(13,new ItemStack(Items.STICK,2));
        p.inventoryMenu.broadcastFullState();
        refresh(p);
        openPack(p);
    }
    private static void server(Minecraft mc,Consumer<ServerPlayer> task) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=host.submit(()->task.accept(host.getPlayerList().getPlayer(id)));
    }
    private record Point(int x,int y) {}
    private static Point point(Minecraft mc,int slot) {
        var s=(AbstractContainerScreen<?>)mc.screen;
        var cell=s.getMenu().getSlot(slot);
        expect(cell.isActive(),"inactive slot "+slot);
        int x=s.getGuiLeft()+cell.x+8,y=s.getGuiTop()+cell.y+8;
        expect(x>=8&&y>=8&&x+8<=s.width&&y+8<=s.height,"off screen "+slot);
        return new Point(x,y);
    }
    // Follow MouseHandler's pre/screen/post order. Never move the OS cursor.
    private static void press(Screen s,Point p,int button) {
        if(!ClientHooks.onScreenMouseClickedPre(s,p.x,p.y,button))
            ClientHooks.onScreenMouseClickedPost(s,p.x,p.y,button,s.mouseClicked(p.x,p.y,button));
    }
    private static void release(Screen s,Point p,int button) {
        if(!ClientHooks.onScreenMouseReleasedPre(s,p.x,p.y,button))
            ClientHooks.onScreenMouseReleasedPost(s,p.x,p.y,button,s.mouseReleased(p.x,p.y,button));
    }
    private static void drag(Screen s,Point from,Point to,int button) {
        int dx=to.x-from.x,dy=to.y-from.y;
        if(!ClientHooks.onScreenMouseDragPre(s,to.x,to.y,button,dx,dy)
                && !s.mouseDragged(to.x,to.y,button,dx,dy))
            ClientHooks.onScreenMouseDragPost(s,to.x,to.y,button,dx,dy);
    }
    private static void click(Minecraft mc,int slot,int button) {
        var p=point(mc,slot);
        press(mc.screen,p,button);
        release(mc.screen,p,button);
    }
    private static void distribute(Minecraft mc,int button,int... slots) {
        var p=point(mc,slots[0]);
        var prev=new Point(p.x-3,p.y);
        press(mc.screen,prev,button);
        for(int id:slots) {
            var next=point(mc,id);
            drag(mc.screen,prev,next,button);
            prev=next;
        }
        release(mc.screen,prev,button);
    }
    private static void shifted(Minecraft mc,int source,boolean sweep) {
        TestModifiers.shift=true;
        try {
            expect(Screen.hasShiftDown(),"test shift input inactive");
            if(!sweep)click(mc,source,0);
            else {
                var a=point(mc,source);
                var b=point(mc,source+1);
                press(mc.screen,a,0);
                drag(mc.screen,a,b,0);
                release(mc.screen,b,0);
            }
        } finally {
            TestModifiers.shift=false;
        }
    }
    private static void same(ItemStack value,ItemStack expected,String where) {
        expect(ItemStack.matches(value,expected),where+" expected "+expected+" got "+value);
    }
    private static void slot(AbstractContainerMenu menu,int index,ItemStack expected) {
        same(menu.getSlot(index).getItem(),expected,"slot "+index);
    }
    private static void cursor(AbstractContainerMenu menu,int amount) {
        same(menu.getCarried(),sample(amount),"cursor");
    }

    private static void verify(AbstractContainerMenu menu,boolean shifted,boolean swept,boolean overflow) {
        cursor(menu,0);
        slot(menu,ITEMS,new ItemStack(Items.COPPER_INGOT,19));
        slot(menu,MAIN,sample(1));
        slot(menu,MAIN+1,shifted?ItemStack.EMPTY:new ItemStack(Items.APPLE,3));
        slot(menu,MAIN+2,swept?ItemStack.EMPTY:new ItemStack(Items.IRON_INGOT,5));
        slot(menu,MAIN+3,swept?ItemStack.EMPTY:new ItemStack(Items.LAPIS_LAZULI,6));
        slot(menu,MAIN+4,overflow?ItemStack.EMPTY:new ItemStack(Items.STICK,2));
        slot(menu,BELT,new ItemStack(Items.TORCH,7));
        slot(menu,BELT+1,overflow?new ItemStack(Items.STICK):ItemStack.EMPTY);
        for(int i=2;i<8;i++)slot(menu,BELT+i,ItemStack.EMPTY);
        int[] amounts={8,1,2,2,2,1};
        for(int i=0;i<amounts.length;i++)slot(menu,PACK+i,sample(amounts[i]));
        for(int i=6;i<27;i++) {
            var expected=ItemStack.EMPTY;
            if(shifted&&i==6)expected=new ItemStack(Items.APPLE,3);
            if(i==9)expected=new ItemStack(Items.STICK,overflow?64:63);
            if(swept&&i==7)expected=new ItemStack(Items.IRON_INGOT,5);
            if(swept&&i==8)expected=new ItemStack(Items.LAPIS_LAZULI,6);
            slot(menu,PACK+i,expected);
        }
        for(int i=0;i<36;i++)if(i!=0&&(i<9||i>13))slot(menu,ITEMS+i,ItemStack.EMPTY);
    }
    private static void persisted(ServerPlayer p) {
        expect(p.containerMenu==p.inventoryMenu,"server did not close menu");
        cursor(p.inventoryMenu,0);
        var bag=equipped(p,0);
        var belt=equipped(p,1);
        expect(capacity(bag)==10&&capacity(belt)==4,"stored capacity");
        expect(p.getInventory().countItem(bag.getItem())==0&&p.getInventory().countItem(belt.getItem())==0,
                "duplicate storage equipment after close");
        var contents=bag.get(DataComponents.CONTAINER);
        var waist=belt.get(DataComponents.CONTAINER);
        expect(contents!=null&&contents.getSlots()==10&&waist!=null&&waist.getSlots()==2,"serialized slots");
        int[] amounts={8,1,2,2,2,1};
        for(int i=0;i<amounts.length;i++)same(contents.getStackInSlot(i),sample(amounts[i]),"persisted pack "+i);
        same(contents.getStackInSlot(6),new ItemStack(Items.APPLE,3),"single Shift first available pack slot");
        same(contents.getStackInSlot(7),new ItemStack(Items.IRON_INGOT,5),"swept iron");
        same(contents.getStackInSlot(9),new ItemStack(Items.STICK,64),"merge before belt");
        same(contents.getStackInSlot(8),new ItemStack(Items.LAPIS_LAZULI,6),"swept lapis");
        same(waist.getStackInSlot(0),new ItemStack(Items.TORCH,7),"original belt");
        same(waist.getStackInSlot(1),new ItemStack(Items.STICK),"only remainder to belt");
        same(p.getInventory().getItem(9),sample(1),"main after close");
        same(p.getInventory().getItem(0),new ItemStack(Items.COPPER_INGOT,19),"untagged hotbar");
    }

    private static void shot(Minecraft mc,String phase) {
        var done=new CompletableFuture<Void>();
        pending=done;
        var file="bag48_"+phase+"_"+mc.getLanguageManager().getSelected()+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if(msg.getContents() instanceof TranslatableContents text&&text.getKey().equals("screenshot.success")){
                System.out.println("TAS_BAG48_IMAGE "+file);
                done.complete(null);
            } else done.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }
    public static boolean tick(Minecraft mc) {
        if(mc.getOverlay()!=null||mc.player==null)return false;
        if(pending!=null) {
            if(!pending.isDone())return false;
            pending.join();
            pending=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if(++ticks<(step==0?25:10))return false;
        expect(ticks<180,"bag48 timeout step "+step+" "+mc.screen);
        var m=mc.player.containerMenu;
        if(step==0||step==16||step==17||step==20||step==25||step==26) {
            if(mc.screen!=null)return false;
        }else if(step>=21) {
            if(!(mc.screen instanceof AccessoriesScreen gear)||gear.getMenu()!=m||!m.getSlot(1).hasItem())return false;
        }else {
            if(!(mc.screen instanceof BackpackScreen)||!(m instanceof AccessoriesMenu bag)||bag.quickCapacity()!=10)return false;
            expect(mc.screen instanceof AbstractContainerScreen<?> page&&page.getMenu()==bag,"native pack screen");
            if(step==14&&!m.getSlot(MAIN+4).getItem().isEmpty())return false;
            if(step==12&&!m.getSlot(MAIN+1).getItem().isEmpty())return false;
            if(step==13&&(!m.getSlot(MAIN+2).getItem().isEmpty()||!m.getSlot(MAIN+3).getItem().isEmpty()))return false;
        }
        ticks=0;
        switch(step++) {
            case 0 -> server(mc,Bag48Check::prepare);
            case 1 -> {
                opened=m.containerId;
                expect(!m.getSlot(PACK+10).isActive()&&!m.getSlot(BELT+4).isActive()
                        &&m.getSlot(PACK+9).isActive()&&m.getSlot(BELT+3).isActive(),"capacity masks");
                slot(m,MAIN,sample(17));
                click(mc,MAIN,0);
            }
            case 2 -> {
                cursor(m,17);slot(m,MAIN,ItemStack.EMPTY);
                server(mc,p->cursor(p.containerMenu,17));
            }
            case 3 -> { cursor(m,17);click(mc,PACK,0); }
            case 4 -> { cursor(m,0);slot(m,PACK,sample(17));click(mc,PACK,1); }
            case 5 -> {
                cursor(m,9);slot(m,PACK,sample(8));
                shot(mc,"half");
            }
            case 6 -> { cursor(m,9);click(mc,PACK+1,1); }
            case 7 -> { cursor(m,8);slot(m,PACK+1,sample(1));click(mc,MAIN,0); }
            case 8 -> { cursor(m,0);slot(m,MAIN,sample(8));click(mc,MAIN,0); }
            case 9 -> { cursor(m,8);distribute(mc,0,PACK+2,PACK+3,PACK+4); }
            case 10 -> {
                cursor(m,2);
                for(int i=2;i<=4;i++)slot(m,PACK+i,sample(2));
                distribute(mc,1,PACK+5,MAIN);
            }
            case 11 -> { verify(m,false,false,false);shifted(mc,MAIN+1,false); }
            case 12 -> { verify(m,true,false,false);shifted(mc,MAIN+2,true); }
            case 13 -> { verify(m,true,true,false);shifted(mc,MAIN+4,false); }
            case 14 -> {
                verify(m,true,true,true);
                server(mc,p->verify(p.containerMenu,true,true,true));
            }
            case 15 -> mc.screen.onClose();
            case 16 -> server(mc,Bag48Check::persisted);
            case 17 -> KeyMapping.click(ClientKeys.PACK.getKey());
            case 18 -> {
                expect(m.containerId!=opened,"pack menu did not reopen");
                verify(m,true,true,true);
                shot(mc,"reopen");
            }
            case 19 -> {
                verify(m,true,true,true);
                mc.screen.onClose();
            }
            case 20 -> server(mc,p->{ persisted(p); open(p); });
            case 21 -> {
                expect(m.getSlot(0).isActive()&&!m.getSlot(PACK).isActive(),"equipment slot mask");
                shifted(mc,0,false);
            }
            case 22 -> {
                expect(!m.getSlot(0).hasItem()&&capacity(m.getSlot(ITEMS+1).getItem())==10,"Shift unequip");
                click(mc,ITEMS+1,0);
            }
            case 23 -> {
                expect(capacity(m.getCarried())==10&&m.stillValid(mc.player),"loaded cursor");
                distribute(mc,0,1,0);
            }
            case 24 -> {
                expect(m.getCarried().isEmpty()&&capacity(m.getSlot(0).getItem())==10
                        &&capacity(m.getSlot(1).getItem())==4&&!m.getSlot(ITEMS+1).hasItem(),"drag onto matching gear");
                mc.screen.onClose();
            }
            case 25 -> server(mc,Bag48Check::persisted);
            case 26 -> {
                System.out.println("TAS_BAG48_OK pickup=17 half=8+9 right=1 leftDrag=2+2+2+2 rightDrag=1+1 shift=pack+merge overflow=belt sweep=pack reopen=exact wear=shift+drag");
                return true;
            }
            default -> throw new IllegalStateException("bag48 step "+step);
        }
        return false;
    }
}

