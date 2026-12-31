package dev.theancientsouls.inventoryops;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.clienthud.ClientKeys;
import java.util.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.ModList;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.inventoryops.InventoryGrid.Action;

/** One menu session at a time. Wait for authoritative changes before submitting another intent. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class InventoryClient {
    private static final KeyMapping SORT=key("sort",GLFW.GLFW_KEY_R);
    private static final KeyMapping TRANSFER=key("transfer",GLFW.GLFW_KEY_X);
    private static InventoryClient active;
    private static int sequence;
    private static boolean compatibilityChecked;
    private final Screen screen;
    private final AbstractContainerMenu menu;
    private final InventoryToolbar toolbar;
    private final ArrayDeque<Intent> queue=new ArrayDeque<>();
    private final Set<InputConstants.Key> held=new HashSet<>();
    private final Set<Integer> modifiers=new HashSet<>();
    private boolean focused=Minecraft.getInstance().isWindowActive();
    private InventoryGrid grid;
    private SweepPath path;
    private boolean captured,discardRelease;
    private Summary summary;
    private Intent sent;
    private int waiting,sentCount,age,noticeTicks;
    private Component notice;
    private double wheel;
    private int wheelSlot=-1;

    private record Intent(Action action,Slot slot,ItemStack key,Summary sweep) {
        boolean current(InventoryGrid grid) {
            if (!slot.isActive() || !grid.allows(slot,action)) return false;
            if (action==Action.SWEEP || action==Action.POINTED) return ItemStack.matches(key,slot.getItem());
            return !action.wheel() || ItemStack.isSameItemSameComponents(key,slot.getItem());
        }

        boolean groupsWith(Intent other) {
            return action==other.action && (sweep!=null && sweep==other.sweep || action.wheel() && slot==other.slot);
        }
    }

    private static final class Summary {
        int pending,stacks,items;
        boolean finished;
    }

    public static boolean enabled() { return InventoryOptions.shortcuts.get(); }
    static boolean keysEnabled() { return enabled() && InventoryOptions.keys.get(); }
    static boolean shift() {
        return Screen.hasShiftDown() || down(GLFW.GLFW_KEY_LEFT_SHIFT,GLFW.GLFW_KEY_RIGHT_SHIFT);
    }
    static boolean ctrl() {
        return Screen.hasControlDown() || down(GLFW.GLFW_KEY_LEFT_CONTROL,GLFW.GLFW_KEY_RIGHT_CONTROL);
    }
    private static boolean down(int left,int right) {
        return active!=null && (active.modifiers.contains(left) || active.modifiers.contains(right));
    }

    private static KeyMapping key(String name,int code) {
        return new KeyMapping("key."+MOD_ID+".inventory_"+name,KeyConflictContext.GUI,
                InputConstants.Type.KEYSYM,code,ClientKeys.CATEGORY);
    }
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent e) {
        e.register(SORT);
        e.register(TRANSFER);
    }

    private InventoryClient(Screen screen,AbstractContainerMenu menu) {
        this.screen=screen;
        this.menu=menu;
        toolbar=new InventoryToolbar(screen,this::enqueue,SORT,TRANSFER);
    }

    @SubscribeEvent public static void open(ScreenEvent.Init.Post e) {
        var screen=e.getScreen();
        if (!enabled() || screen instanceof CreativeModeInventoryScreen
                || !(screen instanceof AbstractContainerScreen<?> access)) return;
        active=new InventoryClient(screen,access.getMenu());
        active.toolbar.init(e);
    }
    @SubscribeEvent public static void close(ScreenEvent.Closing e) {
        if (active!=null && e.getScreen()==active.screen) active=null;
    }

    private static Component text(String key,Object... args) {
        return Component.translatable("inventoryops."+MOD_ID+"."+key,args);
    }

    private boolean ready() {
        var mc=Minecraft.getInstance();
        return screen==mc.screen && mc.getOverlay()==null && mc.player!=null && mc.player.containerMenu==menu
                && !mc.player.isSpectator() && !mc.player.isSleeping() && mc.player.isAlive()
                && menu.getCarried().isEmpty() && !mc.player.isUsingItem() && (!focused || mc.isWindowActive())
                && !(screen.getFocused() instanceof EditBox edit && edit.canConsumeInput())
                && !(screen instanceof RecipeUpdateListener recipes && screen.width<379
                    && recipes.getRecipeBookComponent().isVisible()) && enabled();
    }

    private void layout() {
        grid=ready()?InventoryGrid.of(menu,Minecraft.getInstance().player):null;
        toolbar.layout(InventoryOptions.buttons.get()?grid:null);
    }

    private boolean covered(double x,double y) {
        for (var child:screen.children()) if (child.isMouseOver(x,y)) return true;
        return false;
    }

    private Slot hit(double x,double y) {
        if (grid==null || !ready() || covered(x,y)) return null;
        if (screen instanceof AbstractContainerScreen<?> s) {
            double dx=x-s.getGuiLeft(),dy=y-s.getGuiTop();
            for (var slot:menu.slots) if (dx>=slot.x && dx<slot.x+16
                    && dy>=slot.y && dy<slot.y+16 && slot.isActive()) return grid.allows(slot,Action.SORT)?slot:null;
        }
        return null;
    }

    private void enqueue(Slot slot,Action action) {
        enqueue(slot,action,1);
    }

    private void enqueue(Slot slot,Action action,int count) {
        if (captured && action!=Action.SWEEP || !ready() || grid==null || !grid.allows(slot,action)
                || count<=0 || queue.size()>=108) return;
        var group=action==Action.SWEEP?summary:null;
        if (group!=null) group.pending++;
        var intent=new Intent(action,slot,slot.getItem().copy(),group);
        for (int i=0;i<count && queue.size()<108;i++) queue.add(intent);
        // Let mouse samples accumulate until the next client tick. A fast out-and-back
        // stroke then costs one request, one server transaction and one receipt.
        if (action!=Action.SWEEP && !action.wheel()) pump();
    }

    private void pump() {
        if (sent!=null) return;
        while (!queue.isEmpty()) {
            var intent=queue.removeFirst();
            var action=intent.action;
            if (!intent.current(grid)) {
                if (intent.sweep!=null) complete(intent.sweep,1,0,0);
                continue;
            }
            var slots=new ArrayList<Integer>();
            slots.add(intent.slot.index);
            while (slots.size()<InventoryOps.MAX_INPUTS && !queue.isEmpty() && intent.groupsWith(queue.getFirst())) {
                var next=queue.removeFirst();
                if (next==intent || next.current(grid)) slots.add(next.slot.index);
                else if (next.sweep!=null) complete(next.sweep,1,0,0);
            }
            age=0;
            sent=intent;
            sentCount=slots.size();
            waiting=sequence=sequence==Integer.MAX_VALUE?1:sequence+1;
            PacketDistributor.sendToServer(new InventoryOps.Request(menu.containerId,menu.getStateId(),
                    InventoryOps.revision(menu),slots,action.ordinal(),waiting));
            return;
        }
    }

    private void show(Component message) {
        notice=message;
        noticeTicks=35;
    }
    private void complete(Summary group,int inputs,int stacks,int amount) {
        group.items+=amount;
        group.stacks+=stacks;
        group.pending-=inputs;
        if (group.finished && group.pending==0) report(group);
    }
    private void report(Summary group) {
        show(group.stacks==0?text("blocked"):text(group.items>0?"sweep_store":"sweep_take",group.stacks,Math.abs(group.items)));
    }
    private void finish() {
        path=null;
        if (summary!=null) {
            summary.finished=true;
            if (summary.pending==0) report(summary);
            summary=null;
        }
    }

    // Retain ownership of any intercepted mouse-up. Never replay a stale initial click.
    private void abort() {
        discardRelease|=captured;
        captured=false;
        finish();
        if (sent!=null && sent.sweep!=null) complete(sent.sweep,sentCount,0,0);
        sent=null;
        for (var intent:queue) if (intent.sweep!=null) complete(intent.sweep,1,0,0);
        queue.clear();
        held.clear();
        modifiers.clear();
        wheelSlot=-1;
        wheel=0;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (active!=null) active.update();
    }
    private void update() {
        if (noticeTicks>0) noticeTicks--;
        focused|=Minecraft.getInstance().isWindowActive();
        if (!ready() || grid==null) {
            abort();
            return;
        }
        if (!compatibilityChecked) {
            compatibilityChecked=true;
            var mods=ModList.get();
            var names=new ArrayList<String>();
            if (mods.isLoaded("inventoryprofilesnext")) names.add("Inventory Profiles Next");
            if (mods.isLoaded("mousetweaks")) names.add("Mouse Tweaks");
            if (mods.isLoaded("itemscroller")) names.add("Item Scroller");
            if (!names.isEmpty()) Minecraft.getInstance().player.displayClientMessage(text("conflict",String.join(", ",names)),false);
        }
        if (path!=null && !InventoryOptions.drag.get()) finish();
        var ack=InventoryOps.last;
        if (sent!=null && ack!=null && ack.sequence()==waiting) {
            int amount=ack.result();
            if (amount==InventoryOps.STALE) {
                if (sent.sweep==null) show(text("blocked"));
                abort();
                return;
            }
            if (sent.sweep!=null) complete(sent.sweep,sentCount,ack.stacks(),amount);
            else show(amount==InventoryGrid.SORTED?text("sorted"):amount==0?text("blocked"):
                    text(amount>0?"deposit":"withdraw",Math.abs(amount)));
            sent=null;
        } else if (sent!=null && ++age>100) {
            abort();
            return;
        }
        pump();
    }

    @SubscribeEvent public static void prepare(ScreenEvent.Render.Pre event) {
        if (active!=null && active.screen==event.getScreen()) active.layout();
    }
    @SubscribeEvent public static void frame(ScreenEvent.Render.Post event) {
        if (active==null || active.screen!=event.getScreen() || !active.ready()) return;
        if (active.noticeTicks>0) {
            var g=event.getGuiGraphics();
            var font=Minecraft.getInstance().font;
            int mid=active.screen.width/2;
            var lines=font.split(active.notice,active.screen.width-12);
            int space=lines.stream().mapToInt(font::width).max().orElse(0)/2+5;
            g.fill(mid-space,0,mid+space,lines.size()*font.lineHeight+3,0xe0101010);
            int y=2;
            for (var line:lines) {
                g.drawCenteredString(font,line,mid,y,0xffffff);
                y+=font.lineHeight;
            }
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void scroll(ScreenEvent.MouseScrolled.Post e) {
        if (active==null || e.getScreen()!=active.screen || active.captured || !InventoryOptions.wheel.get() || ctrl() || Screen.hasAltDown()
                || e.getScrollDeltaY()==0 || !Double.isFinite(e.getScrollDeltaY())) return;
        var slot=active.hit(e.getMouseX(),e.getMouseY());
        if (slot==null || !slot.hasItem() || active.grid.storage().isEmpty()) return;
        double delta=e.getScrollDeltaY()*(InventoryOptions.reverse.get()?-1:1);
        if (slot.index!=active.wheelSlot || delta*active.wheel<0) active.wheel=0;
        active.wheelSlot=slot.index;
        active.wheel+=delta;
        int notches=Math.clamp((int)active.wheel,-InventoryOps.MAX_INPUTS,InventoryOps.MAX_INPUTS);
        active.wheel-=Math.floor(Math.abs(active.wheel))*Math.signum(active.wheel);
        boolean whole=shift();
        Action action=delta>0?(whole?Action.DEPOSIT_STACK:Action.DEPOSIT):(whole?Action.WITHDRAW_STACK:Action.WITHDRAW);
        active.enqueue(slot,action,Math.abs(notches));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void modifiers(ScreenEvent.KeyPressed.Pre e) {
        if (active==null || active.screen!=e.getScreen()) return;
        int key=e.getKeyCode();
        if (key==GLFW.GLFW_KEY_LEFT_CONTROL || key==GLFW.GLFW_KEY_RIGHT_CONTROL) active.modifiers.add(key);
        if (key==GLFW.GLFW_KEY_LEFT_SHIFT || key==GLFW.GLFW_KEY_RIGHT_SHIFT) {
            active.modifiers.add(key);
            // A plain first press is observed only on an empty slot. Never steal a vanilla drag.
            if (!active.captured && active.path!=null && active.path.initial.isEmpty() && active.ready()
                    && active.path.unchanged() && !active.screen.isDragging()) active.captured=true;
        }
    }

    // Post lets vanilla search fields, chat inputs, recipe handling and existing controls go first.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void pressed(ScreenEvent.KeyPressed.Post e) {
        if (active==null || active.screen!=e.getScreen() || !keysEnabled()) return;
        var mc=Minecraft.getInstance();
        var w=mc.getWindow();
        double x=mc.mouseHandler.xpos()*w.getGuiScaledWidth()/w.getScreenWidth();
        double y=mc.mouseHandler.ypos()*w.getGuiScaledHeight()/w.getScreenHeight();
        if (active.press(InputConstants.getKey(e.getKeyCode(),e.getScanCode()),x,y)) e.setCanceled(true);
    }
    @SubscribeEvent public static void released(ScreenEvent.KeyReleased.Pre e) {
        if (active==null || active.screen!=e.getScreen()) return;
        int key=e.getKeyCode();
        active.held.remove(InputConstants.getKey(key,e.getScanCode()));
        active.modifiers.remove(key);
        if ((key==GLFW.GLFW_KEY_LEFT_SHIFT || key==GLFW.GLFW_KEY_RIGHT_SHIFT)
                && !down(GLFW.GLFW_KEY_LEFT_SHIFT,GLFW.GLFW_KEY_RIGHT_SHIFT)) active.finish();
    }

    private boolean start(double x,double y) {
        finish();
        discardRelease=false;
        captured=false;
        if (!InventoryOptions.drag.get() || !(screen instanceof AbstractContainerScreen<?> s)
                || screen.isDragging() || Minecraft.getInstance().options.touchscreen().get()) return false;
        var slot=hit(x,y);
        if (slot==null || grid.storage().isEmpty() || !shift() && slot.hasItem()) return false;
        var source=grid.main().contains(slot)?grid.main():grid.storage();
        path=new SweepPath(slot,source,x-s.getGuiLeft(),y-s.getGuiTop());
        captured=shift();
        return captured;
    }

    private void move(double x,double y) {
        if (path==null) return;
        var s=(AbstractContainerScreen<?>)screen;
        if (!ready() || grid==null || !InventoryOptions.drag.get()) {
            abort();
            return;
        }
        if (!captured) {
            if (hit(x,y)!=path.first || !path.unchanged()) finish();
            return;
        }
        if (!shift() || !path.confirmed && !visible(path.first) || !path.move(x-s.getGuiLeft(),y-s.getGuiTop(),
                this::visible,slot->{
                    if (summary==null) summary=new Summary();
                    enqueue(slot,Action.SWEEP);
                })) finish();
    }

    private boolean visible(Slot slot) {
        var s=(AbstractContainerScreen<?>)screen;
        return hit(s.getGuiLeft()+slot.x+8,s.getGuiTop()+slot.y+8)==slot;
    }

    private boolean end(double x,double y) {
        if (!captured) {
            finish();
            boolean discard=discardRelease;
            discardRelease=false;
            return discard;
        }
        move(x,y); // The release may be the only sample after the starting press.
        var stroke=path;
        finish();
        captured=false;
        discardRelease=false;
        if (stroke!=null && !stroke.confirmed && stroke.unchanged() && hit(x,y)==stroke.first && shift()) {
            var mc=Minecraft.getInstance();
            var s=(AbstractContainerScreen<?>)screen;
            double startX=s.getGuiLeft()+stroke.startX,startY=s.getGuiTop()+stroke.startY;
            if (Screen.hasShiftDown()) {
                // Preserve the screen's Shift double-click bookkeeping and menu-specific quick move.
                s.mouseClicked(startX,startY,0);
                if (mc.screen==s) s.mouseReleased(x,y,0);
            } else if (mc.gameMode!=null) {
                // Input delivered by a virtual keyboard may carry Shift without a physical GLFW key.
                mc.gameMode.handleInventoryMouseClick(menu.containerId,stroke.first.index,0,ClickType.QUICK_MOVE,mc.player);
            }
        }
        return true;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void pressedMouse(ScreenEvent.MouseButtonPressed.Pre e) {
        if (active==null || active.screen!=e.getScreen()) return;
        if (e.getButton()==0) {
            if (active.start(e.getMouseX(),e.getMouseY())) e.setCanceled(true);
        } else if (e.getButton()>=2 && keysEnabled() && active.press(InputConstants.Type.MOUSE.getOrCreate(e.getButton()),
                e.getMouseX(),e.getMouseY())) e.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void dragged(ScreenEvent.MouseDragged.Pre e) {
        if (active==null || active.screen!=e.getScreen() || e.getMouseButton()!=0) return;
        active.move(e.getMouseX(),e.getMouseY());
        if (active.captured || active.discardRelease) e.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void releasedMouse(ScreenEvent.MouseButtonReleased.Pre e) {
        if (active==null || active.screen!=e.getScreen()) return;
        active.held.remove(InputConstants.Type.MOUSE.getOrCreate(e.getButton()));
        if (e.getButton()==0 && active.end(e.getMouseX(),e.getMouseY())) e.setCanceled(true);
    }

    // NeoForge's NONE modifier excludes Shift and Ctrl in GUI context. They select subcommands here.
    private static boolean matches(KeyMapping mapping,InputConstants.Key key) {
        return !mapping.isUnbound() && mapping.getKey().equals(key)
                && (mapping.getKeyModifier()==KeyModifier.NONE || mapping.isActiveAndMatches(key));
    }

    private boolean press(InputConstants.Key key,double x,double y) {
        if (captured || Screen.hasAltDown()) return false;
        var slot=hit(x,y);
        if (slot==null) return false;
        boolean sort=matches(SORT,key), transfer=matches(TRANSFER,key);
        if (sort && transfer && !grid.storage().isEmpty()) {
            show(text("binding_conflict"));
            return true;
        }
        if (sort) {
            if (held.add(key)) enqueue(slot,ctrl()?Action.COLUMNS:shift()?Action.ROWS:Action.SORT);
        } else if (!grid.storage().isEmpty() && transfer) {
            if (ctrl() && !slot.hasItem()) return false;
            if (held.add(key)) enqueue(slot,ctrl()?Action.POINTED:shift()?Action.MATCHING:Action.ALL);
        } else return false;
        return true;
    }
}
