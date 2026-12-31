package dev.theancientsouls.clienthud;

import dev.theancientsouls.clienthud.HudLayout.Box;
import dev.theancientsouls.clienthud.HudLayout.Point;
import dev.theancientsouls.clienthud.HudLayout.Slot;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Changes stay in this screen until Save. Drag snaps to edges, arrow keys move one GUI pixel. */
public final class HudEditor extends Screen {
    private static final Slot[] SLOTS=HudLayout.slots().toArray(Slot[]::new);
    private static final int SCALE_STEP=5;
    private final Screen parent;
    private final EnumMap<Slot,Point> working=HudLayout.offsets();
    private int requestedScale=HudConfig.ISLAND_SCALE.get();
    private int effectiveScale;
    private Button smaller,larger;
    private EnumMap<Slot,Box> boxes;
    private Slot selected=Slot.ISLAND;
    private boolean dragging;
    private int grabX,grabY;

    private HudEditor(Screen parent) {
        super(text("title"));
        this.parent=parent;
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreen(new HudEditor(parent));
    }

    private static Component text(String key,Object... args) {
        return Component.translatable("hud."+MOD_ID+".layout."+key,args);
    }

    @Override protected void init() {
        dragging=false;
        int left=width/2-151;
        // Stay within the existing 312x25 footer, including at 320x240.
        button(left,20,Component.literal("<"),()->select(-1));
        button(left+22,20,Component.literal(">"),()->select(1));
        smaller=button(left+47,20,text("scale_down"),()->scaleBy(-SCALE_STEP));
        larger=button(left+141,20,text("scale_up"),()->scaleBy(SCALE_STEP));
        smaller.setTooltip(Tooltip.create(text("scale_hint")));
        larger.setTooltip(Tooltip.create(text("scale_hint")));
        button(left+166,50,text("reset"),this::reset);
        button(left+219,43,text("cancel"),this::onClose);
        button(left+265,37,text("save"),this::save);
        arrange();
    }

    private Button button(int x,int w,Component message,Runnable action) {
        return addRenderableWidget(Button.builder(message,b->action.run()).bounds(x,height-22,w,19).build());
    }

    private void arrange() {
        // A small viewport can limit the preview without changing the preference on disk.
        effectiveScale=HudLayout.islandScale(width,height,requestedScale);
        boxes=HudLayout.preview(width,height,working,requestedScale);
        smaller.active=requestedScale>HudConfig.MIN_SCALE;
        larger.active=requestedScale<HudConfig.MAX_SCALE;
    }

    public int islandScale() { return requestedScale; }
    public Box box(Slot slot) { return boxes.get(slot); }

    private void scaleBy(int delta) {
        requestedScale=Math.clamp(requestedScale+delta,HudConfig.MIN_SCALE,HudConfig.MAX_SCALE);
        selected=Slot.ISLAND;
        dragging=false;
        setFocused(null);
        arrange();
    }

    private void select(int direction) {
        selected=SLOTS[Math.floorMod(HudLayout.slots().indexOf(selected)+direction,SLOTS.length)];
        dragging=false;
        setFocused(null);
    }

    private void reset() {
        for (Slot slot:SLOTS) working.put(slot,new Point(0,0));
        requestedScale=HudConfig.DEFAULT_SCALE;
        arrange();
    }

    private void save() {
        for (var slot:SLOTS) {
            var p=working.get(slot);
            HudConfig.dx(slot.key()).set(p.x());
            HudConfig.dy(slot.key()).set(p.y());
        }
        HudConfig.ISLAND_SCALE.set(requestedScale);
        HudConfig.SPEC.save();
        HudLayout.invalidate();
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return minecraft==null || minecraft.level==null; }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (super.mouseClicked(mx,my,button)) {
            // ContainerEventHandler focuses a clicked button after its callback. Give the
            // arrow keys back to the selected island immediately after a mouse resize.
            if (getFocused()==smaller || getFocused()==larger) setFocused(null);
            return true;
        }
        if (button!=0) return false;
        for (var slot:SLOTS) {
            var box=boxes.get(slot);
            if (!box.contains(mx,my)) continue;
            setFocused(null);
            selected=slot;
            grabX=(int)mx-box.x();
            grabY=(int)my-box.y();
            dragging=true;
            return true;
        }
        return false;
    }

    @Override public boolean mouseReleased(double mx,double my,int button) {
        if (dragging && button==0) {
            dragging=false;
            return true;
        }
        return super.mouseReleased(mx,my,button);
    }

    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy) {
        if (!dragging || button!=0) return super.mouseDragged(mx,my,button,dx,dy);
        move((int)mx-grabX,(int)my-grabY,!hasShiftDown());
        return true;
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        int dx=key==GLFW.GLFW_KEY_LEFT?-1:key==GLFW.GLFW_KEY_RIGHT?1:0;
        int dy=key==GLFW.GLFW_KEY_UP?-1:key==GLFW.GLFW_KEY_DOWN?1:0;
        if (getFocused()!=null || dx==0 && dy==0) return super.keyPressed(key,scan,mods);
        var b=box(selected);
        move(b.x()+dx,b.y()+dy,false);
        return true;
    }

    private Box home() {
        var base=HudLayout.defaults(selected,width,height,requestedScale);
        if (selected!=Slot.TARGET) return base;
        var banner=box(Slot.SEASON);
        return new Box(banner.x(),banner.y()+banner.h()+2,base.w(),base.h());
    }

    private int snap(int target,int extent,boolean horizontal) {
        int screen=horizontal?width:height-25;
        var home=home();
        int best=target+4;
        for (int n:new int[]{horizontal?home.x():home.y(),0,screen-extent,(screen-extent)/2})
            if (Math.abs(n-target)<Math.abs(best-target)) best=n;
        for (var slot:SLOTS) if (slot!=selected) {
            var other=box(slot);
            int start=horizontal?other.x():other.y();
            int end=start+(horizontal?other.w():other.h());
            for (int n:new int[]{start,end-extent,end+2,start-extent-2})
                if (Math.abs(n-target)<Math.abs(best-target)) best=n;
        }
        return Math.abs(best-target)<=3 ? best : target;
    }

    private void move(int x,int y,boolean snap) {
        var home=home();
        x=Math.clamp(x,0,Math.max(0,width-home.w()));
        y=Math.clamp(y,0,Math.max(0,height-home.h()-25));
        if (snap) {
            x=snap(x,home.w(),true);
            y=snap(y,home.h(),false);
        }
        working.put(selected,new Point(x-home.x(),y-home.y()));
        arrange();
        // Keep even a drag far outside the window representable on disk.
        var placed=box(selected);
        working.put(selected,new Point(Math.clamp(placed.x()-home.x(),-HudConfig.LIMIT,HudConfig.LIMIT),
                Math.clamp(placed.y()-home.y(),-HudConfig.LIMIT,HudConfig.LIMIT)));
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        if (minecraft.level==null) renderMenuBackground(g);
        else g.fill(0,0,width,height,0x88000000);
        int middle=width/2;
        var b=box(selected);
        int header=HudLayout.editorTop(width,height);
        g.blitSprite(Panels.PANEL,middle-99,header,198,34);
        var heading=effectiveScale==requestedScale ? title : text("scale_limit",effectiveScale,requestedScale);
        Panels.centered(g,font,heading.getString(),middle,header+4,188,Panels.GOLD);
        Panels.centered(g,font,text(selected.key()).getString()+"  "+b.x()+", "+b.y(),middle,header+13,188,Panels.AQUA);
        Panels.centered(g,font,text("help").getString(),middle,header+22,188,Panels.MUTED);
        g.blitSprite(Panels.PANEL,middle-156,height-25,312,25);
        int start=smaller.getRight()+2,span=larger.getX()-start-2;
        Panels.inset(g,start,height-22,span,19);
        Panels.centered(g,font,text("scale_value",requestedScale).getString(),start+span/2,height-17,span-4,
                effectiveScale==requestedScale ? 0xffffff : Panels.GOLD);
        g.fill(middle-4,height/2,middle+5,height/2+1,0xffbfbfbf);
        g.fill(middle,height/2-4,middle+1,height/2+5,0xffbfbfbf);
        if (dragging) {
            g.hLine(0,width-1,b.y(),0x98fff299);
            g.vLine(b.x(),0,height-25,0x98fff299);
        }
        for (var slot:SLOTS) preview(g,slot,box(slot),mx,my);
    }

    private void preview(GuiGraphics g,Slot slot,Box b,int mx,int my) {
        int x=b.x(),y=b.y(),w=b.w(),h=b.h();
        if (slot!=Slot.SEASON && slot!=Slot.ISLAND) Panels.inset(g,x,y,w,h);
        switch (slot) {
            case SEASON -> HeadingHud.preview(g,b);
            case ISLAND -> VitalIsland.preview(g,b);
            case TEMP,SOUL,BODY,EVENT -> { return; }
            case TARGET -> HeadingHud.health(g,b,text(slot.key()).getString(),14,20);
            case CHALLENGE -> {
                HudIcons.draw(g,"tower",x+3,y+2,13);
                Panels.label(g,font,text(slot.key()).getString(),x+19,y+4,w-22,Panels.GOLD);
                int i=0;
                for (String icon:new String[]{"seal_yellow","seal_cyan","seal_red","altar"})
                    HudIcons.draw(g,icon,x+4+20*i++,y+16,14);
                Panels.pips(g,x+86,y+20,34,6,2,3,0xffb8e598);
            }
            case COMBAT -> {
                HudIcons.draw(g,"boss",x+4,y+2,16);
                Panels.label(g,font,"II",x+22,y+6,20,0xffff9066);
                int i=0;
                for (String icon:new String[]{"heavy","dodge","parry","pain","charm","anchor"})
                    HudIcons.draw(g,icon,x+4+19*i++,y+20,15);
            }
            case MINIMAP -> {
                g.fill(x+3,y+3,x+w-3,y+h-3,0xffcab27e);
                HudIcons.draw(g,"compass",x+11,y+5,32);
                Panels.centered(g,font,text(slot.key()).getString(),x+w/2,y+39,w-8,0x352419,false);
            }
        }
        // The island paints right to its edges. Clip the outline at the viewport, never the icons.
        int pad=slot==Slot.ISLAND ? 1 : 0;
        g.renderOutline(x-pad,y-pad,w+2*pad,h+2*pad,
                slot==selected ? 0xffffdc85 : b.contains(mx,my) ? 0xffffffff : 0xff777777);
    }
}

