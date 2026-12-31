package dev.theancientsouls.accessories;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;
import static dev.theancientsouls.clienthud.Panels.label;

/** Vanilla chest chrome and player inventory. Only the server owns and mutates the stacks. */
public abstract class StorageScreen extends AbstractContainerScreen<AccessoriesMenu> {
    private static final ResourceLocation CHEST = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png");
    static final int W = 176, INK = 0x404040, ERROR = 0x982222;
    private static final int INVENTORY_HEIGHT = 96;
    final Inventory inventory;
    int x,y;
    private Component tooltip;
    private int hintTicks, receipt;
    private Slot cursor;
    ItemStack pointed=ItemStack.EMPTY;
    private String lastHint = "controls";

    StorageScreen(AccessoriesMenu menu, Inventory inventory, Component title) {
        super(menu,inventory,title);
        this.inventory=inventory;
        imageWidth=W;
        imageHeight=menu.getSlot(ITEMS).y+24;
    }

    @Override protected void containerTick() {
        super.containerTick();
        if (receipt!=menu.receipt()) {
            receipt=menu.receipt();
            lastHint=menu.hint();
            hintTicks=lastHint.equals("controls") ? 0 : 65;
        }
        if (hintTicks>0) hintTicks--;
    }

    public final String activeFeedback() { return hintTicks>0 ? lastHint : ""; }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (minecraft.options.keyInventory.matches(key,scan)) {
            onClose();
            minecraft.setScreen(new InventoryScreen(inventory.player));
            return true;
        }
        if (key==GLFW.GLFW_KEY_TAB) cursor=null;
        if (getFocused()==null) {
            int dx=key==GLFW.GLFW_KEY_LEFT?-1:key==GLFW.GLFW_KEY_RIGHT?1:0;
            int dy=key==GLFW.GLFW_KEY_UP?-1:key==GLFW.GLFW_KEY_DOWN?1:0;
            if (dx!=0 || dy!=0) {
                if (cursor==null) cursor=menu.getSlot(0);
                else {
                    var origin=cursor;
                    int best=Integer.MAX_VALUE;
                    for (var next:menu.slots) {
                        if (!next.isActive()) continue;
                        int x=next.x-origin.x,y=next.y-origin.y;
                        int distance=x*dx+y*dy;
                        int across=Math.abs(x*dy-y*dx);
                        if (distance<=0 || across>distance) continue;
                        int cost=distance+3*across;
                        if (cost<best) { best=cost; cursor=next; }
                    }
                }
                if (cursor.hasItem()) minecraft.getNarrator().say(cursor.getItem().getHoverName());
                return true;
            }
            if (cursor!=null && net.minecraft.client.gui.navigation.CommonInputs.selected(key)) {
                if (minecraft.gameMode!=null && inventory.player.containerMenu==menu)
                    slotClicked(cursor,cursor.index,0,hasShiftDown()?ClickType.QUICK_MOVE:ClickType.PICKUP);
                return true;
            }
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override public void mouseMoved(double x,double y) { cursor=null; super.mouseMoved(x,y); }

    public final int mainSlotTop() { return topPos+menu.getSlot(ITEMS+9).y; }

    public final int quickSlot(double mx,double my) {
        for (var slot:menu.slots)
            if (slot.isActive() && isHovering(slot.x,slot.y,16,16,mx,my)) return slot.index;
        return -1;
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        cursor=null;
        if (button>=2 && minecraft.options.keyInventory.matchesMouse(button)) {
            onClose();
            minecraft.setScreen(new InventoryScreen(inventory.player));
            return true;
        }
        return super.mouseClicked(mx,my,button);
    }

    final ItemStack item(int slot) { return menu.getSlot(slot).getItem(); }
    final void hover(Component tip) { tooltip=tip; }
    // Share the 160-pixel title strip, keeping a six-pixel gap and at least 62 pixels for long names.
    final int row(GuiGraphics g,Component name,Component status,int top,int color) {
        String left=name.getString(), right=status.getString();
        int rightWidth=Math.min(font.width(right),Math.max(92,154-font.width(left)));
        label(g,font,left,x+8,top,154-rightWidth,INK,false);
        label(g,font,right,x+168-rightWidth,top,rightWidth,color,false);
        return x+168-rightWidth;
    }
    final void right(GuiGraphics g,Component text,int edge,int top,int room) {
        String value=text.getString();
        label(g,font,value,edge-Math.min(room,font.width(value)),top,room,INK,false);
    }
    // Tile the unmarked strip from the active resource pack, retaining the original side borders.
    final void blank(GuiGraphics g,int start,int height) {
        for (int i=0;i<height;i+=10) g.blit(CHEST,x,start+i,0,6,W,Math.min(10,height-i));
    }
    final void slots(GuiGraphics g,int sx,int sy,int n) {
        g.blit(CHEST,sx,sy,7,17,18*n,18);
    }
    abstract void drawUpper(GuiGraphics g,int mx,int my);
    abstract String help();

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        int upper=imageHeight-INVENTORY_HEIGHT;
        x=leftPos;
        y=topPos;
        tooltip=null;
        g.blit(CHEST,x,y,0,0,W,17);
        blank(g,y+17,upper-17);
        int bottom=y+upper;
        int over=quickSlot(mx,my);
        pointed=!menu.getCarried().isEmpty() ? menu.getCarried() : over>=ITEMS ? item(over) : ItemStack.EMPTY;
        drawUpper(g,mx,my);
        g.blit(CHEST,x,bottom,0,126,W,INVENTORY_HEIGHT);
        if (!activeFeedback().isEmpty()) {
            String msg=text(lastHint).getString();
            boolean success=lastHint.equals("sorted") || lastHint.equals("deposited");
            int color=success ? 0x205732 : ERROR;
            g.fill(x+7,bottom+1,x+169,bottom+12,success ? 0x384caa64 : 0x38df6858);
            g.fill(x+7,bottom+1,x+9,bottom+12,0xff000000|color);
            label(g,font,msg,x+12,bottom+2,156,color,false);
            if (font.width(msg)>156 && my>=bottom && my<bottom+12) hover(text(lastHint));
        } else {
            Component name=inventory.getDisplayName(), hint=text(help());
            int start=row(g,name,hint,bottom+2,0x555555);
            if (font.width(hint)>x+168-start && mx>=x+8 && mx<x+168 && my>=bottom && my<bottom+12) hover(hint);
        }
    }

    @Override protected void renderLabels(GuiGraphics g,int mouseX,int mouseY) {
        if (cursor!=null) g.renderOutline(cursor.x-1,cursor.y-1,18,18,0xffffdb75);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        if (cursor!=null) {
            mx=leftPos+cursor.x+8;
            my=topPos+cursor.y+8;
        }
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
        if (tooltip!=null && (hoveredSlot==null || !hoveredSlot.hasItem()) && menu.getCarried().isEmpty())
            g.renderTooltip(font,font.split(tooltip,Math.min(220,width-20)),mx,my);
    }
}
