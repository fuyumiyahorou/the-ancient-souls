package dev.theancientsouls.clienthud;

import dev.theancientsouls.adventure.EventStatusScreen;
import dev.theancientsouls.clientmap.ParchmentScreen;
import dev.theancientsouls.remains.Memorials;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** World information and reference pages. No inventory, treatment or sleeping permissions. */
public final class JournalScreen extends Screen {
    private final Screen parent;
    private final net.minecraft.client.player.LocalPlayer owner=Minecraft.getInstance().player;
    private int x,y;

    public JournalScreen(Screen parent) {
        super(text("title"));
        this.parent=parent;
    }

    static Component text(String key,Object... args) {
        return Component.translatable("journal.the_ancient_souls."+key,args);
    }

    @Override protected void init() {
        x=(width-304)/2;
        y=(height-230)/2;
        entry(0,0,"routes",Items.STONE_PICKAXE,null,()->minecraft.setScreen(new OpeningRoutesScreen(this)));
        entry(0,1,"guide",Items.BOOK,null,()->minecraft.setScreen(new GuideScreen(this)));
        entry(0,2,"map",Items.MAP,ClientKeys.MAP,()->ParchmentScreen.open(this));
        entry(0,3,"bestiary",Items.SPYGLASS,ClientKeys.BESTIARY,()->minecraft.setScreen(new BestiaryScreen(this)));
        entry(0,4,"memorials",Items.SOUL_LANTERN,null,Memorials::request);
        entry(1,0,"pressure",Items.COMPASS,null,()->PressureScreen.open(this));
        entry(1,1,"calendar",Items.CLOCK,null,()->minecraft.setScreen(new AlmanacScreen(this)));
        entry(1,2,"events",Items.BELL,null,()->EventStatusScreen.open(this));
        entry(1,3,"balance",Items.WRITABLE_BOOK,null,()->minecraft.setScreen(new BalanceScreen(this)));
        entry(1,4,"workshop",Items.ANVIL,null,()->minecraft.setScreen(new WorkshopScreen(this)));
        addRenderableWidget(new ReadingButton(x+10,y+199,139,21,text("layout"),b->HudEditor.open(this)));
        addRenderableWidget(new ReadingButton(x+155,y+199,139,21,
                parent==null?CommonComponents.GUI_DONE:CommonComponents.GUI_BACK,b->onClose()));
    }

    private void entry(int column,int row,String key,Item icon,KeyMapping binding,Runnable action) {
        var stack=icon.getDefaultInstance();
        var caption=text(key).copy();
        if (binding!=null && !binding.isUnbound()) caption.append("  ").append(KeyCaps.key(binding));
        var button=new Button(x+10+column*145,y+43+30*row,139,26,caption,b->action.run(),supplier->supplier.get()) {
            @Override public void renderString(GuiGraphics g,Font f,int color) {
                g.renderItem(stack,getX()+6,getY()+5);
                Panels.label(g,f,getMessage().getString(),getX()+27,getY()+9,getWidth()-34,color);
            }
        };
        if (font.width(caption)>button.getWidth()-34) button.setTooltip(Tooltip.create(caption));
        addRenderableWidget(button);
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {
        renderTransparentBackground(g);
        g.blitSprite(Panels.PANEL,x,y,304,230);
        Panels.centered(g,font,title.getString(),x+152,y+10,280,Panels.GOLD);
        Panels.centered(g,font,text("explore").getString(),x+79,y+28,137,Panels.AQUA);
        Panels.centered(g,font,text("world").getString(),x+224,y+28,137,Panels.AQUA);
    }

    @Override public boolean isPauseScreen() { return false; }
    private boolean valid() { return current(minecraft,owner); }
    static boolean current(Minecraft minecraft, net.minecraft.client.player.LocalPlayer owner) {
        return owner!=null && owner==minecraft.player && owner.isAlive() && !owner.isSpectator()
                && !owner.isRemoved() && minecraft.getConnection()!=null;
    }
    @Override public void tick() { if (!valid()) minecraft.setScreen(null); }
    @Override public void onClose() { minecraft.setScreen(valid()?parent:null); }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (ClientKeys.JOURNAL.matches(key,scan)) { onClose(); return true; }
        if (ClientKeys.MAP.matches(key,scan)) { ParchmentScreen.open(this); return true; }
        if (ClientKeys.BESTIARY.matches(key,scan)) { minecraft.setScreen(new BestiaryScreen(this)); return true; }
        return super.keyPressed(key,scan,mods);
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button>=2) {
            if (ClientKeys.JOURNAL.matchesMouse(button)) { onClose(); return true; }
            if (ClientKeys.MAP.matchesMouse(button)) { ParchmentScreen.open(this); return true; }
            if (ClientKeys.BESTIARY.matchesMouse(button)) { minecraft.setScreen(new BestiaryScreen(this)); return true; }
        }
        return super.mouseClicked(mx,my,button);
    }
}
