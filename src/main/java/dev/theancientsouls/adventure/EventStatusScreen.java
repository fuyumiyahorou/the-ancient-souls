package dev.theancientsouls.adventure;

import dev.theancientsouls.clienthud.HudIcons;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventBounty.Due;
import dev.theancientsouls.events.EventBounty.Rewards;
import dev.theancientsouls.events.EventBounty.Status;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.Panels.*;

/** A private read-only statement. Deposits remain automatic and FIFO in EventBounty. */
public final class EventStatusScreen extends Screen {
    private static final int ROWS=4;
    private final Screen parent;
    private final LocalPlayer owner;
    private final Map<Due,ItemStack> items=new HashMap<>();
    private int x,y,page;
    private Button prev,next;

    private static Component tr(String key,Object... args) {
        return Component.translatable("adventure."+MOD_ID+"."+key,args);
    }
    private static Component name(Due due) {
        return due.kind()==null?tr("previous"):Component.translatable("event."+MOD_ID+"."+due.kind().id());
    }

    public static Button entry(Screen parent,int x,int y) {
        return new Entry(parent,x,y);
    }
    private static final class Entry extends Button {
            private Entry(Screen parent,int x,int y) {
                super(x,y,94,20,tr("events"),b->open(parent),DEFAULT_NARRATION);
            }
            @Override public void renderString(GuiGraphics g,Font font,int color) {
                var p=Minecraft.getInstance().player;
                int pending=p==null?0:AdventureSync.current(p).rewards().pending().size();
                HudIcons.draw(g,pending==0?"event":"reward",getX()+4,getY()+3,14);
                String label=getMessage().getString()+(pending==0?"":" ("+pending+")");
                centered(g,font,label,getX()+54,getY()+6,69,pending>0?GOLD:color);
            }
    }

    public static void open(Screen parent) {
        var mc=Minecraft.getInstance();
        if (mc.player!=null && mc.player.isAlive()) mc.setScreen(new EventStatusScreen(parent,mc.player));
    }

    private EventStatusScreen(Screen parent,LocalPlayer owner) {
        super(tr("events"));
        this.parent=parent;
        this.owner=owner;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(valid()?parent:null); }
    private boolean valid() { return minecraft.player==owner && owner.isAlive() && minecraft.getConnection()!=null; }

    @Override protected void init() {
        x=(width-304)/2;
        y=(height-230)/2;
        prev=addRenderableWidget(Button.builder(Component.literal("<"),b->flip(-1)).bounds(x+10,y+201,35,20).build());
        next=addRenderableWidget(Button.builder(Component.literal(">"),b->flip(1)).bounds(x+111,y+201,35,20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK,b->onClose()).bounds(x+153,y+201,141,20).build());
        flip(0);
    }
    @Override public void tick() {
        if (!valid()) { minecraft.setScreen(null); return; }
        flip(0);
    }
    private int pages() { return Math.max(1,Math.ceilDiv(AdventureSync.current(owner).rewards().pending().size(),ROWS)); }
    private void flip(int delta) {
        int end=pages()-1;
        page=Math.clamp(page+delta,0,end);
        prev.active=page>0;
        next.active=page<end;
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP || key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN) {
            flip(key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP?-1:1);
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (dy==0 || mx<x+10 || mx>=x+294 || my<y+92 || my>=y+184) return false;
        flip(dy<0?1:-1);
        return true;
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        renderTransparentBackground(g);
        g.blitSprite(PANEL,x,y,304,230);
    }

    private ItemStack item(Due due) {
        return items.computeIfAbsent(due,d->new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.parse(d.reward().item())),d.reward().count()));
    }

    private void status(GuiGraphics g,Rewards r) {
        var event=PlayerState.event(owner);
        Due offer=r.offer();
        boolean live=offer!=null && offer.kind()!=null && offer.kind().dimension()==owner.level().dimension()
                && offer.kind().id().equals(event.getString("kind")) && event.getInt("seconds")>0;
        HudIcons.draw(g,"event",x+10,y+5,16);
        label(g,font,title.getString(),x+30,y+9,116,0xffffff);
        inset(g,x+10,y+24,284,54);
        if (!live) {
            centered(g,font,tr("idle").getString(),x+152,y+36,270,GOLD);
            centered(g,font,tr("debts").getString(),x+152,y+56,270,MUTED);
            return;
        }
        boolean warning=event.getBoolean("warning"), inside=event.getBoolean("inside");
        int seconds=event.getInt("seconds");
        String clock=seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
        String timer=tr(warning?"warning":"active",clock).getString();
        centered(g,font,timer,x+220,y+9,143,warning?GOLD:GREEN);
        HudIcons.draw(g,"reward",x+14,y+29,16);
        label(g,font,name(offer).getString(),x+34,y+29,124,GOLD);
        label(g,font,tr(inside?"inside":"outside").getString(),x+34,y+41,124,inside?GREEN:MUTED);
        ItemStack reward=item(offer);
        g.blitSprite(SLOT,x+158,y+29,18,18);
        g.renderItem(reward,x+159,y+30);
        label(g,font,tr("offer",reward.getCount()).getString(),x+180,y+29,109,MUTED);
        label(g,font,reward.getHoverName().getString(),x+180,y+41,109,0xffffff);
        Status state=r.status();
        boolean paid=state==Status.PAID || state==Status.QUEUED;
        String key="status."+state.name().toLowerCase(Locale.ROOT);
        label(g,font,tr(key).getString(),x+16,y+54,271,paid?GREEN:state==Status.FULL?RED:AQUA);
        String tip=!r.loot()?"paused":state==Status.FULL?"retry":paid?"once":"qualify";
        label(g,font,tr(tip).getString(),x+16,y+66,271,MUTED);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        Rewards r=AdventureSync.current(owner).rewards();
        status(g,r);
        var queue=r.pending();
        label(g,font,tr("queue",queue.size()).getString(),x+12,y+82,277,GOLD);
        inset(g,x+10,y+94,284,89);
        if (queue.isEmpty()) centered(g,font,tr("empty").getString(),x+152,y+134,274,MUTED);
        ItemStack hover=null;
        for (int row=0;row<ROWS && row+page*ROWS<queue.size();row++) {
            int index=page*ROWS+row;
            Due due=queue.get(index);
            var stack=item(due);
            int top=y+96+row*21;
            if (mx>=x+11 && mx<x+293 && my>=top && my<top+21) {
                hover=stack;
                g.fill(x+11,top,x+293,top+21,0x30ffffff);
            } else if (row%2==1) g.fill(x+11,top,x+293,top+21,0x11000000);
            centered(g,font,""+(index+1),x+22,top+6,18,MUTED);
            g.blitSprite(SLOT,x+34,top+1,18,18);
            g.renderItem(stack,x+35,top+2);
            label(g,font,stack.getHoverName().getString(),x+57,top+6,106,0xffffff);
            label(g,font,"×"+stack.getCount(),x+166,top+6,22,GREEN);
            label(g,font,name(due).getString(),x+191,top+6,98,MUTED);
        }
        String hint=owner.isCreative() || owner.isSpectator()?"survival":!r.loot()?"paused":"auto";
        centered(g,font,tr(hint).getString(),x+152,y+188,278,AQUA);
        centered(g,font,(page+1)+" / "+pages(),x+78,y+207,61,0xffffff);
        if (hover!=null) g.renderTooltip(font,hover,mx,my);
    }
}
