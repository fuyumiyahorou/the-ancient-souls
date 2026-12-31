package dev.theancientsouls.accessories;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.KeyCaps;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class BeltWheel extends Screen {
    public static final KeyMapping KEY=new KeyMapping("key."+MOD_ID+".belt",KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_N,ClientKeys.CATEGORY);
    private static int windows;
    private static boolean charging,pressed,released,requestFocused;
    private static int pending,remaining;
    private static net.minecraft.client.player.LocalPlayer requester;
    private final int window;
    private final boolean focused=Minecraft.getInstance().isWindowActive();
    private boolean leftShift,rightShift;
    private int ticks;
    private BeltWheel(int window) { super(text("belt")); this.window=window; }

    @SubscribeEvent public static void register(RegisterKeyMappingsEvent e) { e.register(KEY); }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
        BeltUse.view=null;
        charging=false;
        pressed=false;
        requester=null;
    }

    @SubscribeEvent public static void open(ClientTickEvent.Post e) {
        var mc=Minecraft.getInstance();
        if (!mc.options.keyUse.isDown()) charging=false;
        boolean down=KEY.isDown(),clicked=false;
        while (dev.theancientsouls.clienthud.ClientKeys.consume(KEY)) clicked=true;
        boolean request=clicked && !pressed;
        pressed=down;
        if (mc.screen!=null || mc.player==null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.player.isUsingItem() || mc.player.containerMenu!=mc.player.inventoryMenu) {
            requester=null;
            return;
        }
        // Query on each distinct press. Never grab the cursor or darken the HUD
        // until a matching server snapshot confirms an equipped belt.
        if (request) {
            pending=++windows;
            requester=mc.player;
            requestFocused=mc.isWindowActive();
            remaining=80;
            released=false;
            BeltUse.view=null;
            PacketDistributor.sendToServer(new BeltUse.Request(pending));
        }
        if (requester==null) return;
        if (requester!=mc.player || requestFocused && !mc.isWindowActive()) {
            requester=null;
            return;
        }
        if (--remaining<=0) {
            requester=null;
            mc.player.displayClientMessage(text("wheel_timeout"),true);
            return;
        }
        released|=!down;
        var data=BeltUse.view;
        if (data==null || data.window()!=pending) return;
        requester=null;
        if (data.belt().isEmpty()) mc.player.displayClientMessage(text("empty_belt"),true);
        else if (!released) mc.setScreen(new BeltWheel(pending));
        else mc.player.displayClientMessage(text("wheel_hold",KeyCaps.key(KEY)),true);
    }

    // Do not fire the ordinary main-hand action while waiting for the server to start
    // using the selected item, or after consuming it if the button is still held.
    @SubscribeEvent public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        if (charging && e.isUseItem()) {
            e.setSwingHand(false);
            e.setCanceled(true);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { BeltUse.view=null; }

    private BeltUse.Snapshot snapshot() {
        var data=BeltUse.view;
        return data!=null && data.window()==window ? data : null;
    }

    @Override public void tick() {
        var data=snapshot();
        if (minecraft.player==null || !minecraft.player.isAlive() || minecraft.player.isSpectator()
                || minecraft.player.containerMenu!=minecraft.player.inventoryMenu || focused && !minecraft.isWindowActive()
                || ++ticks>=400 || (data==null && ticks>80)) { onClose(); return; }
    }

    record Ring(int x,int y,int radius) {
        static Ring fit(int width,int height,int floor) {
            int bottom=Math.min(height-40,floor);
            int y=Math.min(height/2,bottom-54);
            return new Ring(width/2,y,Math.clamp(Math.min(Math.min(width,height)/4,bottom-y-15),36,62));
        }

        int sector(double mx,double my,int size) {
            double dx=mx-x,dy=my-y;
            if (size<=0 || dx*dx+dy*dy<15*15) return -1;
            return Math.floorMod((int)Math.round(Math.atan2(dx,-dy)*size/(2*Math.PI)),size);
        }
    }
    private Ring ring;
    @Override protected void init() {
        super.init();
        long handle=minecraft.getWindow().getWindow();
        leftShift=InputConstants.isKeyDown(handle,GLFW.GLFW_KEY_LEFT_SHIFT);
        rightShift=InputConstants.isKeyDown(handle,GLFW.GLFW_KEY_RIGHT_SHIFT);
        layout();
    }

    private boolean depositing() {
        return leftShift && !KEY.matches(GLFW.GLFW_KEY_LEFT_SHIFT,0)
                || rightShift && !KEY.matches(GLFW.GLFW_KEY_RIGHT_SHIFT,0);
    }

    private void layout() {
        // Preserve the cursor dead zone even on a mount with a high stack of HUD rows.
        var row=HudLayout.lastVitalRow();
        ring=Ring.fit(width,height,row==null || row.x()!=width/2-91 ? height-60 : row.y());
    }

    private int selected(double mx,double my,int size) {
        // Opening the screen centres the pointer. A very tall health display can push
        // the ring upward. Never treat an untouched cursor as a downward gesture.
        if (Math.abs(mx-width/2)<=1 && Math.abs(my-height/2)<=1) return -1;
        return ring.sector(mx,my,size);
    }

    private static ItemStack slot(BeltUse.Snapshot data,int index) {
        var cargo=contents(data.belt());
        return index<0 || index>=cargo.getSlots() ? ItemStack.EMPTY : cargo.getStackInSlot(index);
    }

    private void transfer(double x,double y,boolean deposit) {
        var data=snapshot();
        int index=data==null ? -1 : selected(x,y,capacity(data.belt()));
        if (focused && !minecraft.isWindowActive()) { onClose(); return; }
        onClose();
        if (data!=null && minecraft.player!=null && index>=0 && (deposit || !slot(data,index).isEmpty()))
            PacketDistributor.sendToServer(new BeltUse.Swap(data.ticket(),deposit ? BeltUse.STORE+index : index));
    }

    private void choose(boolean hold) {
        choose(hold,minecraft.mouseHandler.xpos()*width/minecraft.getWindow().getScreenWidth(),
                minecraft.mouseHandler.ypos()*height/minecraft.getWindow().getScreenHeight());
    }

    private void choose(boolean hold,double x,double y) {
        var data=snapshot();
        int index=data==null ? -1 : selected(x,y,capacity(data.belt()));
        if (focused && !minecraft.isWindowActive()) { onClose(); return; }
        onClose();
        if (data==null || minecraft.player==null) return;
        var item=slot(data,index);
        if (item.isEmpty() || minecraft.player.getCooldowns().isOnCooldown(item.getItem())) return;
        if (hold) {
            charging=true;
            minecraft.options.keyUse.setDown(true);
        }
        PacketDistributor.sendToServer(new BeltUse.Choose(data.ticket(),index));
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (key==GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (minecraft.options.keyUse.matches(key,scan)) { choose(true); return true; }
        if (key==GLFW.GLFW_KEY_LEFT_SHIFT) { leftShift=true; return true; }
        if (key==GLFW.GLFW_KEY_RIGHT_SHIFT) { rightShift=true; return true; }
        return super.keyPressed(key,scan,mods);
    }

    @Override public boolean keyReleased(int key,int scan,int mods) {
        if (KEY.matches(key,scan)) {
            transfer(minecraft.mouseHandler.xpos()*width/minecraft.getWindow().getScreenWidth(),
                    minecraft.mouseHandler.ypos()*height/minecraft.getWindow().getScreenHeight(),false);
            return true;
        }
        if (key==GLFW.GLFW_KEY_LEFT_SHIFT) { leftShift=false; return true; }
        if (key==GLFW.GLFW_KEY_RIGHT_SHIFT) { rightShift=false; return true; }
        return super.keyReleased(key,scan,mods);
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        if (button==0 && depositing()) { transfer(x,y,true); return true; }
        if (minecraft.options.keyUse.matchesMouse(button)) { choose(true,x,y); return true; }
        if (button==0) { choose(false,x,y); return true; }
        return super.mouseClicked(x,y,button);
    }

    @Override public boolean mouseReleased(double x,double y,int button) {
        if (KEY.matchesMouse(button)) { transfer(x,y,false); return true; }
        return super.mouseReleased(x,y,button);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        renderTransparentBackground(g);
        var data=snapshot();
        layout();
        int cx=ring.x(), cy=ring.y(),radius=ring.radius();
        if (data==null || data.belt().isEmpty()) {
            g.drawCenteredString(font,title,cx,cy-4,0xffffff);
            return;
        }
        int count=capacity(data.belt()), selected=selected(mx,my,count);
        var focus=slot(data,selected);
        var held=minecraft.player.getMainHandItem();
        boolean deposit=depositing();
        String error=deposit ? BeltUse.depositError(held,focus,minecraft.player.level()) : null;
        int highlight=!deposit ? 0xffffe199 : error==null ? 0xff87ed88 : 0xffef6b62;
        for (int i=0;i<count;i++) {
            double angle=2*Math.PI*i/count;
            int x=cx+(int)Math.round(Math.sin(angle)*radius), y=cy-(int)Math.round(Math.cos(angle)*radius);
            int edge=selected==i?highlight:0xffbfbfbf;
            g.fill(x-13,y-13,x+13,y+13,0xff181818);
            g.fill(x-12,y-12,x+12,y+12,edge);
            g.fill(x-10,y-10,x+10,y+10,0xff373737);
            g.fill(x-9,y-9,x+10,y+10,selected==i?0xffaf9f6d:0xff707070);
            var stack=slot(data,i);
            if (!stack.isEmpty()) {
                g.renderItem(stack,x-8,y-8);
                g.renderItemDecorations(font,stack,x-8,y-8);
            }
        }
        if (deposit) {
            g.renderItem(held,cx-8,cy-8);
            g.renderItemDecorations(font,held,cx-8,cy-8);
        } else g.renderItem(POUCH_BELT.toStack(),cx-8,cy-8);
        var name=deposit ? (error==null ? held.getHoverName() : text(error))
                : focus.isEmpty()?title:focus.getHoverName();
        String line=name.getString();
        int w=Math.min(width-20,font.width(line));
        Panels.label(g,font,line,cx-w/2,cy-radius-28,w,0xffffff,true);
        var hints=font.split(text("wheel"),width-18);
        // Leave the food, water and segmented health HUD below the wheel unobscured.
        int y=Math.max(4,cy-radius-35-(font.lineHeight+1)*hints.size());
        int half=hints.stream().mapToInt(font::width).max().orElse(0)/2+6;
        g.fill(cx-half,y-3,cx+half,y+(font.lineHeight+1)*hints.size()+2,0xc0111111);
        g.fill(cx-half,y-3,cx+half,y-2,0xff818181);
        for (var hint:hints) {
            g.drawCenteredString(font,hint,cx,y,0xdddddd);
            y+=font.lineHeight+1;
        }
    }
}
