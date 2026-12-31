package dev.theancientsouls.remains;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.clienthud.Panels;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.Panels.label;
import static dev.theancientsouls.remains.Remains.text;

/** A slot's location on the screen never changes the original inventory index used in a claim. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RemainsScreen extends Screen implements MenuAccess<ChestMenu> {
    private static final int WIDTH = 292, HEIGHT = 224, GOLD = 0xffdf83, AQUA = 0x91eaff;
    private static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    private static final ResourceLocation SLOTS = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png");
    private static final int[] SPECIAL = {39, 38, 37, 36, 40, 41};
    private static final String[] LABELS = {"head", "chest", "legs", "feet", "offhand", "cursor"};
    private static final ResourceLocation[] EMPTY = {
            InventoryMenu.EMPTY_ARMOR_SLOT_HELMET, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
            InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS,
            InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD
    };

    private final ChestMenu menu;
    private final Inventory inventory;
    private int x, y;
    private final List<Cell> cells = new ArrayList<>();
    private Button done, back;
    private Preview preview;
    private boolean craftVisible, stationVisible;
    private int packWidth;

    // These are copies from the already authorized grave menu. They are never menu slots.
    private record Preview(int slot, ItemStack pack, List<ItemStack> items, int used) {
        int columns() { return Math.min(9, items.size()); }
        int height() { return 98 + 18 * Math.ceilDiv(items.size(), columns()); }
    }

    private record Cell(int slot, int x, int y, int special) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x+18 && my >= y && my < y+18;
        }
    }

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Remains.CONTENTS, RemainsScreen::new);
    }

    private RemainsScreen(ChestMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.inventory = inventory;
    }

    @Override public ChestMenu getMenu() { return menu; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { inventory.player.closeContainer(); }
    @Override public void removed() { menu.removed(inventory.player); }

    @Override protected void init() {
        x = (width - WIDTH) / 2;
        y = (height - HEIGHT) / 2;
        layoutCells();
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(x+190,y+193,90,20).build());
        back = addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> show(null))
                .bounds((width-90)/2,0,90,20).build());
        show(preview);
    }

    private void layoutCells() {
        cells.clear();
        for (int i = 0; i < 36; i++) {
            int left = x + 12 + 18 * (i % 9);
            int offset = 18 * (i / 9) + (i >= 27 ? 4 : 0);
            // The grave uses real player inventory IDs. The lower section mirrors the original chest slots.
            cells.add(new Cell((i+9)%36, left, y+37+offset, -1));
            cells.add(new Cell(Remains.PREVIEW_SIZE+i, left, y+137+offset, -1));
        }
        for (int i = 0; i < SPECIAL.length; i++) {
            if (craftVisible || stationVisible) cells.add(new Cell(SPECIAL[i],x+190+18*(i%4),y+37+18*(i/4),i));
            else cells.add(new Cell(SPECIAL[i], x+190, y+37+i*18+(i>=4 ? 4 : 0), i));
        }
        for (int i = Remains.FIRST_ACCESSORY; i < Remains.END_ACCESSORY; i++)
            cells.add(new Cell(i, x+190+(i-Remains.FIRST_ACCESSORY)*18, y+167,-1));
        if (craftVisible) for (int i=0; i<4; i++)
            cells.add(new Cell(Remains.FIRST_CRAFT+i,x+190+18*(i%2),y+96+18*(i/2),-1));
        if (stationVisible) for (int i=0; i<Remains.END_INPUTS-Remains.FIRST_STATION; i++)
            cells.add(new Cell(Remains.FIRST_STATION+i,x+(craftVisible ? 226 : 190)+18*(i%3),y+96+18*(i/3),-1));
    }

    private void show(Preview next) {
        preview = next;
        done.visible = next == null;
        back.visible = next != null;
        if (next != null) {
            // Widen the read-only panel for named packs. Slots and the back button stay centered.
            int heading = font.width(next.pack.getHoverName()) + font.width(text("peek.used",next.used,next.items.size()));
            packWidth = Math.min(width - 16, Math.max(206, heading + 50));
            back.setY((height-next.height())/2+next.height()-31);
        }
        setFocused(null);
    }

    private boolean inspect(int slot, ItemStack pack) {
        int capacity = Accessories.capacity(pack);
        if (capacity < 1) return false;
        var contents = pack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        var items = NonNullList.withSize(capacity, ItemStack.EMPTY);
        contents.copyInto(items);
        int used = 0;
        for (ItemStack item : items) if (!item.isEmpty()) used++;
        show(new Preview(slot, pack.copy(), items, used));
        return true;
    }

    @Override public void tick() {
        if (!inventory.player.isAlive()) onClose();
        else if (preview != null && !ItemStack.matches(preview.pack, menu.getSlot(preview.slot).getItem()))
            show(null);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (preview != null && (key == GLFW.GLFW_KEY_ESCAPE || minecraft.options.keyInventory.matches(key, scan))) {
            show(null);
            return true;
        }
        if (minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button>=2 && minecraft.options.keyInventory.matchesMouse(button)) {
            if (preview!=null) show(null);
            else onClose();
            return true;
        }
        if (super.mouseClicked(mx,my,button)) return true;
        if (preview != null) return true;
        for (var cell : cells) {
            if (cell.slot < Remains.END_INPUTS && cell.contains(mx,my) && menu.getSlot(cell.slot).hasItem()) {
                if (button == 1) return inspect(cell.slot, menu.getSlot(cell.slot).getItem());
                if (button != 0 || minecraft.gameMode == null || inventory.getFreeSlot() < 0) return false;
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, cell.slot);
                return true;
            }
        }
        return false;
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        renderTransparentBackground(g);
        if (preview == null) g.blitSprite(PANEL,x,y,WIDTH,HEIGHT);
        else g.blitSprite(PANEL,(width-packWidth)/2,(height-preview.height())/2,packWidth,preview.height());
    }

    private static void lock(GuiGraphics g,int x,int y,int ink) {
        g.renderOutline(x+2,y,5,6,ink);
        g.fill(x,y+4,x+9,y+10,ink);
        g.fill(x+4,y+6,x+5,y+9,0xff222222);
    }

    private void renderPack(GuiGraphics g, int mx, int my) {
        int left = (width-packWidth)/2, top = (height-preview.height())/2;
        int center = left+packWidth/2, lastRow = top+preview.height()-56;
        g.renderItem(preview.pack,left+12,top+11);
        String count = text("peek.used",preview.used,preview.items.size()).getString();
        int countWidth = Math.min(font.width(count),packWidth / 3);
        int countX = left+packWidth-12-countWidth;
        String name = preview.pack.getHoverName().getString();
        label(g,font,name,left+33,top+15,countX-left-38,0xffffff);
        label(g,font,count,countX,top+15,countWidth,AQUA);
        Panels.pips(g,left+12,top+29,packWidth-24,5,preview.used,preview.items.size(),0xff75d5e6);
        ItemStack hover = ItemStack.EMPTY;
        for (int i = 0; i < preview.items.size(); i++) {
            int sx = center-9*preview.columns()+18*(i%preview.columns());
            int sy = top+38+18*(i/preview.columns());
            g.blit(SLOTS,sx,sy,7,17,18,18);
            var item = preview.items.get(i);
            if (item.isEmpty()) continue;
            g.renderItem(item,sx+1,sy+1);
            g.renderItemDecorations(font,item,sx+1,sy+1);
            if (mx >= sx && my >= sy && mx < sx+18 && my < sy+18) {
                hover = item;
                g.fill(sx+1,sy+1,sx+17,sy+17,0x7fffffff);
            }
        }
        String message = text(preview.used == 0 ? "peek.empty" : "peek.readonly").getString();
        int messageWidth = Math.min(font.width(message),packWidth-38);
        int messageX = center-(messageWidth+14)/2;
        lock(g,messageX,lastRow+5,0xffffdf83);
        label(g,font,message,messageX+14,lastRow+6,messageWidth,GOLD);
        if (!hover.isEmpty()) g.renderTooltip(font,hover,mx,my);
        else if (mx >= left+12 && mx < countX && my >= top+10 && my < top+28)
            g.renderTooltip(font,preview.pack,mx,my);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        super.render(g,mx,my,tick);
        if (preview != null) {
            renderPack(g,mx,my);
            return;
        }
        // Container contents arrive after init. Keep positions stable as inputs are reclaimed.
        if (!craftVisible || !stationVisible) {
            boolean oldCraft = craftVisible, oldStation = stationVisible;
            for (int i=Remains.FIRST_CRAFT; i<Remains.FIRST_STATION; i++) craftVisible |= menu.getSlot(i).hasItem();
            for (int i=Remains.FIRST_STATION; i<Remains.END_INPUTS; i++) stationVisible |= menu.getSlot(i).hasItem();
            if (oldCraft != craftVisible || oldStation != stationVisible) layoutCells();
        }
        if (craftVisible || stationVisible) label(g,font,(stationVisible ? text("inputs")
                : Component.translatable("container.crafting")).getString(),x+190,y+84,90,GOLD);
        int free = 0;
        for (int i = 0; i < 36; i++) if (inventory.getItem(i).isEmpty()) free++;
        String action = text(free > 0 ? "take" : "full").getString();
        int actionWidth = Math.min(174,font.width(action));
        label(g,font,title.getString(),x+12,y+10,262-actionWidth,0xffffff);
        label(g,font,action,x+280-actionWidth,y+10,actionWidth,free > 0 ? AQUA : 0xff9788);
        label(g,font,text("backpack").getString(),x+12,y+25,162,GOLD);
        label(g,font,text("equipment").getString(),x+190,y+25,90,GOLD);
        label(g,font,text("accessories").getString(),x+190,y+155,90,GOLD);
        g.fill(x+181,y+25,x+182,y+213,0xff606060);
        String count = text("free", free).getString();
        int countWidth = Math.min(70,font.width(count));
        lock(g,x+12,y+124,0xff91eaff);
        label(g,font,text("yours").getString(),x+26,y+125,142-countWidth,AQUA);
        label(g,font,count,x+174-countWidth,y+125,countWidth,free > 0 ? 0xb2ffac : 0xff9788);

        ItemStack hover = ItemStack.EMPTY;
        Component hint = null;
        boolean hasPack = false;
        boolean showDestination = false;
        for (var cell : cells) {
            int left = cell.x, top = cell.y;
            g.blit(SLOTS, left, top, 7, 17, 18, 18);
            ItemStack item = menu.getSlot(cell.slot).getItem();
            if (cell.special >= 0) {
                if (!craftVisible && !stationVisible) label(g,font,text(LABELS[cell.special]).getString(),left+23,top+5,67,item.isEmpty() ? 0xbabab9 : GOLD);
                else if (item.isEmpty() && cell.contains(mx,my)) hint = text(LABELS[cell.special]);
                if (item.isEmpty() && cell.special < EMPTY.length) {
                    var icon = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(EMPTY[cell.special]);
                    g.blit(left+1,top+1,0,16,16,icon);
                }
            }
            if (item.isEmpty()) continue;
            boolean canTake = cell.slot < Remains.END_INPUTS;
            if (canTake && Accessories.capacity(item) > 0) hasPack = true;
            if (canTake) g.fill(left+1,top+1,left+17,top+17,0x50513b08);
            g.renderItem(item,left+1,top+1);
            g.renderItemDecorations(font,item,left+1,top+1);
            if (cell.contains(mx,my)) {
                hover = item;
                showDestination = canTake && free > 0;
                if (canTake && (free > 0 || Accessories.capacity(item) > 0))
                    g.fill(left+1,top+1,left+17,top+17,0x7fffffff);
            }
        }
        // The lower grid starts with the 27 inventory slots and ends with the hotbar.
        // The server inserts in inventory ID order, so slot 0 on the bar is preferred.
        if (showDestination) {
            int slot = inventory.getFreeSlot();
            if (slot >= 0) {
                int visual = (slot + 27) % 36;
                int left = x+12+18*(visual%9);
                int top = y+137+18*(visual/9)+(visual>=27 ? 4 : 0);
                g.renderOutline(left,top,18,18,0xff94ff93);
                g.fill(left+8,top+4,left+10,top+12,0xff275c38);
                for (int i=-3; i<=3; i++) {
                    int tip = top+11-Math.abs(i);
                    g.fill(left+8+i,tip,left+10+i,tip+2,0xff275c38);
                }
            }
        }
        if (mx>=x+12 && mx<x+26 && my>=y+124 && my<y+135) hint = text("view_inventory");
        if (hasPack) label(g,font,text("peek.hint").getString(),x+12,y+115,162,GOLD);
        if (mx>=x+10 && mx<x+280-actionWidth-4 && my>=y+8 && my<y+21)
            hint = text("hint",dev.theancientsouls.clienthud.ClientKeys.sneak(),dev.theancientsouls.clienthud.ClientKeys.use());
        if (hint!=null) g.renderTooltip(font,font.split(hint,Math.min(232,width-20)),mx,my);
        if (!hover.isEmpty()) g.renderTooltip(font,hover,mx,my);
    }
}
