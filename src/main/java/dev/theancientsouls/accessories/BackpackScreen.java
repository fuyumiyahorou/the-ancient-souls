package dev.theancientsouls.accessories;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.*;
import static dev.theancientsouls.clienthud.Panels.label;

public final class BackpackScreen extends AbstractContainerScreen<AccessoriesMenu> {
    private static final ResourceLocation CHEST = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png");
    private static final int INK = 0x404040, ERROR = 0x982222;
    private final Inventory inventory;
    private int hintTicks, receipt;
    private String lastHint = "controls";
    private Component tooltip;

    BackpackScreen(AccessoriesMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.inventory = inventory;
        imageWidth = 176;
        // The menu reserves three backpack rows, even before the rack sync arrives.
        imageHeight = menu.getSlot(ITEMS).y + 24;
    }

    private ItemStack item(int slot) { return menu.getSlot(slot).getItem(); }
    private int back() { return menu.pocketSize(0); }
    private int belt() { return menu.pocketSize(1); }

    public int quickSlot(double mx, double my) {
        for (var slot : menu.slots)
            if (slot.isActive() && isHovering(slot.x,slot.y,16,16,mx,my)) return slot.index;
        return -1;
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

    public String activeFeedback() { return hintTicks>0 ? lastHint : ""; }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button>=2 && AccessoriesScreen.PACK_KEY.matchesMouse(button)) { onClose(); return true; }
        if (button>=2 && minecraft.options.keyInventory.matchesMouse(button)) {
            onClose();
            minecraft.setScreen(new InventoryScreen(inventory.player));
            return true;
        }
        return super.mouseClicked(mx,my,button);
    }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (AccessoriesScreen.PACK_KEY.matches(key,scan)) { onClose(); return true; }
        if (minecraft.options.keyInventory.matches(key,scan)) {
            onClose();
            minecraft.setScreen(new InventoryScreen(inventory.player));
            return true;
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        int upper=imageHeight-96;
        g.blit(CHEST,leftPos,topPos,0,0,imageWidth,17);
        for (int i=17;i<upper;i+=10)
            g.blit(CHEST,leftPos,topPos+i,0,6,imageWidth,Math.min(10,upper-i));
        g.blit(CHEST,leftPos,topPos+upper,0,126,imageWidth,96);
        for (int i=PACK;i<ITEMS;i++) {
            var slot=menu.getSlot(i);
            if (slot.isActive()) g.blit(CHEST,leftPos+slot.x-1,topPos+slot.y-1,7,17,18,18);
        }
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        tooltip=null;
        super.render(g,mx,my,tick);
        renderTooltip(g,mx,my);
        if (tooltip!=null && hoveredSlot==null && menu.getCarried().isEmpty())
            g.renderTooltip(font,font.split(tooltip,Math.min(220,width-20)),mx,my);
    }

    @Override protected void renderLabels(GuiGraphics g,int mouseX,int mouseY) {
        int mx=mouseX-leftPos, my=mouseY-topPos;
        int n=back(), waist=belt(), mass=menu.mass(), cap=menu.allowance();
        int slow=inventory.player.isCreative() || inventory.player.isSpectator() ? 0 : penalty(mass,cap);
        // Reserve 100% for an exact match, even when one point is less than one percent.
        int rounded=cap<=0 ? 0 : (100*mass+cap/2)/cap;
        int percent=cap<=0 ? 0 : mass>cap ? Math.max(101,rounded) : mass<cap ? Math.min(99,rounded) : 100;
        var load=text("load_percent",percent);
        var gear=n>0 ? item(0) : item(1);
        var heading=gear.isEmpty() ? title : gear.getHoverName();
        boolean near=cap>0 && mass*5>=cap*4;
        int loadColor=mass>cap ? ERROR : near ? 0x784100 : 0x205732;
        int start=gear.isEmpty() ? 8 : 26;
        int loadWidth=Math.min(77,font.width(load));
        int split=168-loadWidth-3;
        if (!gear.isEmpty()) g.renderItem(gear,8,5);
        label(g,font,heading.getString(),start,9,split-start-3,INK,false);
        label(g,font,load.getString(),168-loadWidth,9,loadWidth,loadColor,false);
        if (waist>0) {
            int row=menu.getSlot(BELT).y;
            g.renderItem(item(1),152,row);
            if (mx>=151 && mx<169 && my>=row-1 && my<row+17) {
                int used=0;
                for (int i=0;i<waist;i++) if (!item(BELT+i).isEmpty()) used++;
                tooltip=item(1).getHoverName().copy().append("\n").append(text("used",used,waist))
                        .append("\n").append(text("wheel_hold",dev.theancientsouls.clienthud.KeyCaps.key(BeltWheel.KEY)));
            }
        }
        if (mx>=7 && mx<170 && my>=2 && my<menu.getSlot(PACK).y-1) {
            if (mx>=split) {
                var summary=slow>0 ? text("slow",slow) : mass>cap ? text("exempt") :
                        text("limit",dev.theancientsouls.core.PlayerState.skill(inventory.player,"gathering"));
                var details=text("load",mass,cap).copy().append("\n").append(summary);
                if (menu.lightened()) {
                    details.append("\n").append(AETHER_AMULET.get().getDescription()).append(" · ")
                            .append(text("saved_load",menu.rawMass()-mass))
                            .append("\n").append(text("aether_load",menu.rawMass(),mass))
                            .append("\n").append(text("aether_amulet"));
                }
                tooltip=details.append("\n").append(text("explain"));
            } else {
                int used=0;
                for (int i=0;i<n;i++) if (!item(PACK+i).isEmpty()) used++;
                for (int i=0;i<waist;i++) if (!item(BELT+i).isEmpty()) used++;
                tooltip=heading.copy().append("\n").append(text("used",used,n+waist))
                        .append("\n").append(text("slot_scope"));
            }
        }
        if (n==0 && waist==0) {
            String hint=text("no_bag").getString();
            label(g,font,hint,(imageWidth-Math.min(160,font.width(hint)))/2,menu.getSlot(PACK).y+22,160,INK,false);
        }
        int bottom=imageHeight-96;
        if (!activeFeedback().isEmpty()) {
            String msg=text(lastHint).getString();
            boolean success=lastHint.equals("sorted") || lastHint.equals("deposited");
            int color=success ? 0x205732 : ERROR;
            g.fill(7,bottom+1,169,bottom+12,success ? 0x384caa64 : 0x38df6858);
            g.fill(7,bottom+1,9,bottom+12,0xff000000|color);
            label(g,font,msg,12,bottom+2,156,color,false);
            if (font.width(msg)>156 && mx>=7 && mx<169 && my>=bottom && my<bottom+12)
                tooltip=text(lastHint);
        }
    }
}
