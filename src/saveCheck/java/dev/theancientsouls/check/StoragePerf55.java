package dev.theancientsouls.check;

import dev.theancientsouls.inventoryops.InventoryOptions;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.BELT;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;
import static dev.theancientsouls.accessories.AccessoriesMenu.PACK;
import static dev.theancientsouls.check.SaveCheck.expect;
import static org.lwjgl.glfw.GLFW.*;

/** Disposable bag48 profile only. Same input path and stack layout on both release jars. */
final class StoragePerf55 {
    private static final boolean LEGACY=Boolean.getBoolean("tas.perfLegacy");
    private enum Area {
        CHEST(0), BACKPACK(PACK), WAIST(BELT), NECK(2), WORN_PACK(0), WORN_BELT(1);
        final int target;
        Area(int target) { this.target=target; }
        boolean gear() { return this!=CHEST && target<PACK; }
        int main() { return this==CHEST?27:ITEMS+9; }
    }
    private enum Route { CLICK, SORT, BULK, WHEEL, SWEEP, RETRACE }
    private record Scene(Area area,boolean full,Route route,boolean shortcuts) {}
    private static final Queue<Scene> scenes=new ArrayDeque<>();
    private static final Queue<Run> runs=new ArrayDeque<>();
    private record Run(String label,int repetitions) {}
    private static Scene scene;
    private static Run run;
    private static CompletableFuture<Void> pending;
    private static int stage,age,opened,completed,done,stepTick;
    private static long lastFrame;
    private static ModConfigSpec.BooleanValue enabled;
    private static boolean original;
    private static List<ItemStack> initial;
    private static volatile Sample sample;
    private static volatile Goal goal;
    private static UUID playerId;
    private static final class Sample {
        final long[] frames=new long[4096], visible=new long[32], authoritative=new long[32], input=new long[32];
        final int start;
        int n,actions;
        volatile int click,button,custom;
        Sample(int start) { this.start=start; }
    }
    // The local server and renderer sample independently. Neither waits on the other thread.
    private static final class Goal {
        final int menu,slot;
        final ItemStack expected;
        final long start=System.nanoTime();
        long visible;
        volatile long authoritative;
        Goal(int menu,int slot,ItemStack expected) {
            this.menu=menu;
            this.slot=slot;
            this.expected=expected.copy();
        }
        boolean reached(AbstractContainerMenu m) {
            return m.containerId==menu && m.getCarried().isEmpty() && ItemStack.matches(expected,m.getSlot(slot).getItem());
        }
    }

    private static void serverTick(ServerTickEvent.Post event) {
        var g=goal;
        if(g==null || g.authoritative!=0)return;
        var owner=event.getServer().getPlayerList().getPlayer(playerId);
        if(owner!=null && g.reached(owner.containerMenu))g.authoritative=System.nanoTime()-g.start;
    }
    private static void frame(RenderFrameEvent.Pre event) {
        long now=System.nanoTime();
        var w=sample;
        if(w!=null && lastFrame!=0 && w.n<w.frames.length)w.frames[w.n++]=now-lastFrame;
        lastFrame=now;
        observeClient(Minecraft.getInstance());
    }
    private static void observeClient(Minecraft mc) {
        var g=goal;
        if(g!=null && g.visible==0 && mc.player!=null && g.reached(mc.player.containerMenu))
            g.visible=System.nanoTime()-g.start;
    }
    private static final class Requests extends ChannelOutboundHandlerAdapter {
        @Override public void write(ChannelHandlerContext ctx,Object msg,ChannelPromise promise) throws Exception {
            var w=sample;
            if(w!=null) {
                if(msg instanceof ServerboundContainerClickPacket)w.click++;
                if(msg instanceof ServerboundContainerButtonClickPacket)w.button++;
                if(msg instanceof ServerboundCustomPayloadPacket packet
                        && packet.payload().type().id().getPath().equals("inventory_operation"))w.custom++;
            }
            super.write(ctx,msg,promise);
        }
    }

    private static void submit(Minecraft mc,Consumer<ServerPlayer> action) {
        var server=mc.getSingleplayerServer();
        pending=server.submit(()->action.accept(server.getPlayerList().getPlayer(playerId)));
    }
    private static void init(Minecraft mc) {
        playerId=mc.player.getUUID();
        try {
            var field=InventoryOptions.class.getDeclaredField("shortcuts");
            field.setAccessible(true);
            enabled=(ModConfigSpec.BooleanValue)field.get(null);
            original=enabled.get();
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(260);
        NeoForge.EVENT_BUS.addListener(StoragePerf55::frame);
        NeoForge.EVENT_BUS.addListener(StoragePerf55::serverTick);
        var link=mc.getConnection().getConnection();
        expect(link.isMemoryConnection(),"local storage fixture only");
        link.channel().pipeline().addLast("tas_storage_perf",new Requests());
        for(var area:Area.values())for(boolean full:new boolean[]{false,true})
            scenes.add(new Scene(area,full,Route.CLICK,false));
        for(var route:Route.values())if(route!=Route.CLICK)
            for(var area:List.of(Area.CHEST,Area.BACKPACK))
                for(boolean on:new boolean[]{false,true})scenes.add(new Scene(area,route==Route.SORT,route,on));
        if(Boolean.getBoolean("tas.perfTail"))scenes.removeIf(s->s.route.ordinal()<Route.WHEEL.ordinal());
        submit(mc,p->{
            expect(saved(p).isEmpty() && p.getInventory().isEmpty(),"fresh storage fixture");
            var level=p.serverLevel();
            var pos=p.chunkPosition().getBlockAt(8,238,8);
            level.setBlockAndUpdate(pos.below(),Blocks.STONE_BRICKS.defaultBlockState());
            p.teleportTo(level,pos.getX()+.5,pos.getY(),pos.getZ()+.5,180,8);
            p.resetFallDistance();
        });
        System.out.printf("TAS_STORAGE_START legacy=%b scenes=%d size=%dx%d seed=77113%n",
                LEGACY,scenes.size(),mc.getWindow().getWidth(),mc.getWindow().getHeight());
    }

    private static ItemStack cargo(int i) {
        var stack=i%5==4?new ItemStack(Items.IRON_PICKAXE):new ItemStack(Items.COPPER_INGOT,17+i%13);
        if(stack.isDamageableItem())stack.setDamageValue(23+i);
        stack.set(DataComponents.CUSTOM_NAME,Component.literal("Batch "+(999-i)));
        return stack;
    }
    private static ItemStack pack(boolean belt,boolean full,int offset) {
        var hide=new ItemStack(Items.RABBIT_HIDE);
        int count=belt?8:27;
        var item=assemble(belt,hide);
        for(int i=capacity(item);i<count;i++)item=upgrade(item,hide);
        expect(capacity(item)==count,"fixture capacity");
        item.set(DataComponents.CUSTOM_NAME,Component.literal("Load "+offset));
        if(full) {
            var stacks=new ArrayList<ItemStack>();
            for(int i=0;i<count;i++)stacks.add(cargo(i+offset));
            item.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(stacks));
        }
        return item;
    }

    private static void prepare(ServerPlayer p) {
        expect(p.containerMenu==p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty(),"previous menu still open");
        var inv=p.getInventory();
        inv.clearContent();
        var chest=new SimpleContainer(27);
        var a=scene.area;
        boolean full=scene.full;
        var gear=new ArrayList<>(List.of(pack(false,full,0),pack(true,full,30),
                full?WIND_AMULET.toStack():ItemStack.EMPTY,MINER_RING.toStack(),GUARD_RING.toStack()));
        if(a==Area.CHEST) {
            Collections.fill(gear,ItemStack.EMPTY);
            if(full)for(int i=0;i<27;i++)chest.setItem(i,cargo(i));
        } else if(a.gear() && !full)gear.set(a.target,ItemStack.EMPTY);
        for(int i=0;i<9;i++)inv.setItem(i,new ItemStack(Items.STICK,i+1));
        if(scene.route==Route.CLICK) {
            if(!full)inv.setItem(9,switch(a) {
                case NECK -> WIND_AMULET.toStack();
                case WORN_PACK,WORN_BELT -> pack(a==Area.WORN_BELT,false,60);
                default -> cargo(0);
            });
            inv.setItem(10,switch(a) {
                case NECK -> AETHER_AMULET.toStack();
                case WORN_PACK,WORN_BELT -> pack(a==Area.WORN_BELT,full,90);
                default -> cargo(100);
            });
        } else if(!full)for(int i=0;i<27;i++)inv.setItem(9+i,cargo(i));
        replace(p,encode(p,gear));
        p.inventoryMenu.broadcastFullState();
        refresh(p);
        if(a==Area.CHEST)p.openMenu(new SimpleMenuProvider((id,inventory,player)->
                ChestMenu.threeRows(id,inventory,chest),Blocks.CHEST.getName()));
        else if(a.gear())open(p);
        else openPack(p);
        expect(p.containerMenu!=p.inventoryMenu,"failed to open "+scene);
        opened=p.containerMenu.containerId;
        initial=snapshot(p.containerMenu);
    }

    private static List<ItemStack> snapshot(AbstractContainerMenu menu) {
        return menu.slots.stream().map(s->s.getItem().copy()).toList();
    }
    private static boolean sameSlots(AbstractContainerMenu menu,List<ItemStack> expected) {
        if(!menu.getCarried().isEmpty() || menu.slots.size()!=expected.size())return false;
        for(int i=0;i<expected.size();i++)if(!ItemStack.matches(expected.get(i),menu.getSlot(i).getItem()))return false;
        return true;
    }
    private static void verify(ServerPlayer p,List<ItemStack> client) {
        var m=p.containerMenu;
        expect(m.containerId==opened && sameSlots(m,client),"client/server divergence "+scene);
        // Wheel input splits one stack between two cells. Check both locations in checkRoute,
        // and account for units with identical components here, regardless of partitions.
        var remaining=initial.stream().filter(stack->!stack.isEmpty()).map(ItemStack::copy).toList();
        for(var stack:client) {
            int left=stack.getCount();
            for(var old:remaining) {
                if(left==0)break;
                if(!ItemStack.isSameItemSameComponents(old,stack))continue;
                int used=Math.min(old.getCount(),left);
                left-=used;
                old.shrink(used);
            }
            expect(left==0,"component, durability or count mismatch "+stack+" in "+scene);
        }
        expect(remaining.stream().allMatch(ItemStack::isEmpty),"lost units "+scene);
        var gear=decode(p,saved(p));
        expect(gear!=null,"unreadable rack");
        for(int i=0;i<SIZE;i++) {
            var item=gear.get(i);
            if(scene.area==Area.CHEST)expect(item.isEmpty(),"unexpected gear");
            else if(scene.area.gear())expect(ItemStack.matches(item,client.get(i)),"stored gear "+i);
            else if(i<2) {
                var contents=item.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY);
                int count=capacity(item);
                expect(count==(i==0?27:8) && contents.getSlots()<=count,"lost upgrade");
                for(int j=0;j<count;j++)expect(ItemStack.matches(client.get((i==0?PACK:BELT)+j),
                        j<contents.getSlots()?contents.getStackInSlot(j):ItemStack.EMPTY),"stored pocket "+i+"/"+j);
            }
        }
    }

    private record Point(int x,int y) {}
    private static Point point(Minecraft mc,int slot) {
        if(mc.screen instanceof AbstractContainerScreen<?> screen) {
            var cell=screen.getMenu().getSlot(slot);
            expect(cell.isActive(),"inactive "+slot);
            return new Point(screen.getGuiLeft()+cell.x+8,screen.getGuiTop()+cell.y+8);
        }
        expect(LEGACY && scene.area.gear(),"expected native slot UI");
        int x=(mc.screen.width-176)/2,y=(mc.screen.height-190)/2;
        if(slot<3)return new Point(x+16,y+29+slot*24);
        return new Point(x+16+(slot-ITEMS-9)*18,y+116);
    }
    private static void press(Screen s,Point p) {
        if(!ClientHooks.onScreenMouseClickedPre(s,p.x,p.y,0))
            ClientHooks.onScreenMouseClickedPost(s,p.x,p.y,0,s.mouseClicked(p.x,p.y,0));
    }
    private static void release(Screen s,Point p) {
        if(!ClientHooks.onScreenMouseReleasedPre(s,p.x,p.y,0))
            ClientHooks.onScreenMouseReleasedPost(s,p.x,p.y,0,s.mouseReleased(p.x,p.y,0));
    }
    private static void click(Screen s,Point p) {
        press(s,p);
        release(s,p);
    }
    private static void exchange(Minecraft mc,int source,int target,boolean swap) {
        var s=mc.screen;
        if(s instanceof AbstractContainerScreen<?> page) {
            // A click on the empty rim separates adjacent cycles from vanilla double-click collection.
            click(s,new Point(page.getGuiLeft()+3,page.getGuiTop()+3));
            click(s,point(mc,source));
            click(s,point(mc,target));
            if(swap)click(s,point(mc,source));
        } else click(s,point(mc,source));
    }
    private static void sweep(Minecraft mc,boolean retrace) {
        TestModifiers.shift=true;
        try {
            expect(Screen.hasShiftDown(),"missing test Shift");
            int first=scene.area.main();
            var s=mc.screen;
            var prev=point(mc,first);
            press(s,prev);
            // Three rows in a serpentine path. Repeat the identical segment in reverse, including gutters.
            int[] trail=retrace?new int[]{8,0,8,17,9,17,9,18,26,18,26,18,9,17,8,0}:new int[]{8,17,9,18,26};
            for(int i:trail) {
                var end=point(mc,first+i);
                int x=prev.x,y=prev.y;
                while(x!=end.x || y!=end.y) {
                    int dx=Math.clamp(end.x-x,-3,3),dy=Math.clamp(end.y-y,-3,3);
                    x+=dx;
                    y+=dy;
                    if(!ClientHooks.onScreenMouseDragPre(s,x,y,0,dx,dy) && !s.mouseDragged(x,y,0,dx,dy))
                        ClientHooks.onScreenMouseDragPost(s,x,y,0,dx,dy);
                }
                prev=end;
            }
            release(s,prev);
        } finally { TestModifiers.shift=false; }
    }
    // Match the existing hidden Sort47Check. Only change the coordinates sampled by client hooks.
    private static Field coordinate(String name) {
        try {
            var field=MouseHandler.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch(ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }
    private static final Field X=coordinate("xpos"),Y=coordinate("ypos");
    private static void shortcut(Minecraft mc,int slot,int key,int delta) {
        var mouse=mc.mouseHandler;
        var w=mc.getWindow();
        var s=mc.screen;
        var p=point(mc,slot);
        double oldX=mouse.xpos(),oldY=mouse.ypos();
        try {
            try {
                X.setDouble(mouse,(p.x+.25)*w.getScreenWidth()/w.getGuiScaledWidth());
                Y.setDouble(mouse,(p.y+.25)*w.getScreenHeight()/w.getGuiScaledHeight());
                if(delta!=0) {
                    if(!ClientHooks.onScreenMouseScrollPre(mouse,s,0,delta) && !s.mouseScrolled(p.x,p.y,0,delta))
                        ClientHooks.onScreenMouseScrollPost(mouse,s,0,delta);
                } else {
                    if(!ClientHooks.onScreenKeyPressedPre(s,key,0,0) && !s.keyPressed(key,0,0))
                        ClientHooks.onScreenKeyPressedPost(s,key,0,0);
                    if(!ClientHooks.onScreenKeyReleasedPre(s,key,0,0) && !s.keyReleased(key,0,0))
                        ClientHooks.onScreenKeyReleasedPost(s,key,0,0);
                }
            } finally {
                X.setDouble(mouse,oldX);
                Y.setDouble(mouse,oldY);
            }
        } catch(ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }

    private static void startRuns() {
        if(scene.route==Route.CLICK) {
            runs.add(new Run(scene.full?"take":"store",1));
            runs.add(new Run(scene.full?"store":"take",1));
            runs.add(new Run("roundtrip",scene.full?10:11));
            runs.add(new Run("swap",1));
            runs.add(new Run("swaps",6));
        } else if(scene.route==Route.WHEEL) {
            runs.add(new Run("up",1));
            runs.add(new Run("down",1));
        } else runs.add(new Run(scene.route.name(),1));
    }
    private static void perform(Minecraft mc) {
        var menu=mc.player.containerMenu;
        var a=scene.area;
        int main=a.main(),target=a.target;
        boolean on=scene.shortcuts;
        int watched=target;
        ItemStack wanted=menu.getSlot(target).getItem();
        Runnable action;
        switch(scene.route) {
            case CLICK -> {
                boolean swap=run.label.startsWith("swap");
                boolean store=swap || wanted.isEmpty();
                int bag=main+(swap?1:0);
                int from=store?bag:target,to=store?target:bag;
                expect(menu.getSlot(from).hasItem() && menu.getSlot(to).hasItem()==swap,"bad exchange "+run);
                wanted=menu.getSlot(bag).getItem();
                action=()->exchange(mc,from,to,swap);
            }
            case SORT -> {
                if(on)wanted=cargo(26);
                action=()->shortcut(mc,target,GLFW_KEY_R,0);
            }
            case BULK -> {
                if(on)wanted=cargo(26);
                watched=target+26;
                action=()->shortcut(mc,main,GLFW_KEY_X,0);
            }
            case WHEEL -> {
                boolean up=run.label.equals("up");
                if(on)wanted=up?cargo(0).copyWithCount(8):ItemStack.EMPTY;
                action=()->shortcut(mc,main,0,up?8:-8);
            }
            case SWEEP,RETRACE -> {
                watched=main+(on?26:0);
                wanted=ItemStack.EMPTY;
                action=()->sweep(mc,scene.route==Route.RETRACE);
            }
            default -> throw new IllegalStateException();
        }
        goal=new Goal(menu.containerId,watched,wanted);
        action.run();
        sample.input[sample.actions]=System.nanoTime()-goal.start;
        observeClient(mc);
        stepTick=age;
    }
    private static void checkRoute(AbstractContainerMenu m) {
        int main=scene.area.main(),target=scene.area.target;
        boolean on=scene.shortcuts;
        if(scene.route==Route.CLICK)return;
        if(!on && scene.route!=Route.SWEEP && scene.route!=Route.RETRACE) {
            expect(sameSlots(m,initial),"shortcut moved items while disabled");
            return;
        }
        for(int i=0;i<27;i++) {
            var inside=m.getSlot(target+i).getItem();
            var outside=m.getSlot(main+i).getItem();
            switch(scene.route) {
                case SORT -> expect(ItemStack.matches(inside,cargo(26-i)) && outside.isEmpty(),"sort "+i);
                case BULK -> expect(ItemStack.matches(inside,cargo(i)) && outside.isEmpty(),"bulk "+i);
                case SWEEP,RETRACE -> {
                    boolean move=on || i==0;
                    expect(inside.isEmpty()!=move && outside.isEmpty()==move,"sweep "+i);
                }
                case WHEEL -> {
                    boolean up=i==0 && run.label.equals("up");
                    expect(ItemStack.matches(inside,up?cargo(0).copyWithCount(8):ItemStack.EMPTY)
                            && ItemStack.matches(outside,up?cargo(0).copyWithCount(9):cargo(i)),"wheel "+i);
                }
                default -> throw new IllegalStateException();
            }
        }
    }

    private static String stats(long[] data,int n) {
        Arrays.sort(data,0,n);
        return String.format(Locale.ROOT,"%.3f/%.3f/%.3f",data[(n-1)/2]/1e6,data[(95*n-1)/100]/1e6,data[n-1]/1e6);
    }
    private static void finish(Minecraft mc) {
        var w=sample;
        sample=null;
        var server=mc.getSingleplayerServer();
        var ring=server.getTickTimesNanos();
        int count=server.getTickCount()-w.start-1;
        expect(count>0 && count<ring.length && w.n>1 && w.n<w.frames.length,"sample bounds "+count+"/"+w.n);
        var ticks=new long[count];
        for(int i=0;i<count;i++)ticks[i]=ring[(w.start+1+i)%ring.length];
        expect(Arrays.stream(ticks).min().orElseThrow()>0,"missing tick");
        var m=mc.player.containerMenu;
        expect(m.getCarried().isEmpty() && m.containerId==opened,"menu not settled");
        checkRoute(m);
        int expectedCustom=!scene.shortcuts?0:!LEGACY?1:switch(scene.route) {
            case SWEEP,RETRACE -> 27;
            case WHEEL -> 8;
            default -> 1;
        };
        expect(w.custom==expectedCustom,"expected "+expectedCustom+" operation requests, saw "+w.custom);
        boolean oldButtons=LEGACY && scene.area.gear();
        int clicks=switch(scene.route) {
            case CLICK -> oldButtons?0:w.actions*(run.label.startsWith("swap")?3:2);
            case SWEEP,RETRACE -> scene.shortcuts?0:1;
            default -> 0;
        };
        expect(w.click==clicks && w.button==(oldButtons?w.actions:0),
                "unexpected menu traffic "+scene+" "+run+" clicks="+w.click+" buttons="+w.button);
        System.out.printf(Locale.ROOT,
                "TAS_STORAGE_RUN legacy=%b area=%s full=%b route=%s enabled=%b phase=%s actions=%d ticks=%d frames=%d frame_ms=%s tick_ms=%s input_ms=%s visible_ms=%s server_observed_ms=%s clicks=%d buttons=%d requests=%d%n",
                LEGACY,scene.area,scene.full,scene.route,scene.shortcuts,run.label,w.actions,count,w.n,
                stats(w.frames,w.n),stats(ticks,count),stats(w.input,w.actions),stats(w.visible,w.actions),
                stats(w.authoritative,w.actions),w.click,w.button,w.custom);
        var state=snapshot(m);
        submit(mc,p->verify(p,state));
    }

    static boolean tick(Minecraft mc) {
        if(pending!=null) {
            if(!pending.isDone())return false;
            pending.join();
            pending=null;
        }
        age++;
        expect(age<180,"storage timeout "+scene+" "+run+" "+stage+" "+mc.screen);
        switch(stage) {
            case 0 -> {
                if(mc.screen!=null || age<30)return false;
                init(mc);
                stage=1;
            }
            case 1 -> {
                if(mc.screen!=null || age<5)return false;
                scene=scenes.poll();
                if(scene==null) {
                    enabled.set(original);
                    mc.getConnection().getConnection().channel().pipeline().remove("tas_storage_perf");
                    System.out.println("TAS_STORAGE_OK scenes="+completed+" components=exact metrics=p50/p95/max");
                    return true;
                }
                enabled.set(scene.shortcuts);
                submit(mc,StoragePerf55::prepare);
                age=0;
                stage=2;
            }
            case 2 -> {
                if(mc.screen==null || mc.player.containerMenu.containerId!=opened || age<(completed==0?35:7)
                        || !sameSlots(mc.player.containerMenu,initial))return false;
                expect(LEGACY==!(mc.screen instanceof AbstractContainerScreen<?>) || !scene.area.gear(),"wrong gear version");
                startRuns();
                stage=3;
            }
            case 3 -> {
                run=runs.poll();
                if(run==null) {
                    mc.screen.onClose();
                    completed++;
                    age=0;
                    stage=1;
                    return false;
                }
                mc.getToasts().clear();
                mc.gui.getChat().clearMessages(false);
                age=done=0;
                sample=new Sample(mc.getSingleplayerServer().getTickCount());
                stage=4;
                perform(mc);
            }
            case 4 -> {
                observeClient(mc);
                var g=goal;
                expect(age-stepTick<75,"no convergence "+scene+" "+run+" slot="+g.slot+" expected="+g.expected+
                        " actual="+mc.player.containerMenu.getSlot(g.slot).getItem()+" server="+g.authoritative+" custom="+sample.custom);
                if(g.visible==0 || g.authoritative==0)return false;
                expect(g.reached(mc.player.containerMenu),"client rollback "+scene+" "+run);
                goal=null;
                sample.visible[done]=g.visible;
                sample.authoritative[done]=g.authoritative;
                sample.actions=++done;
                if(done<run.repetitions)perform(mc);
                else stage=5;
            }
            case 5 -> {
                if(age-stepTick<5 || age<9 || sample.n<3 || mc.getSingleplayerServer().getTickCount()<sample.start+5)return false;
                finish(mc);
                stage=3;
            }
            default -> throw new IllegalStateException("storage phase "+stage);
        }
        return false;
    }
}
