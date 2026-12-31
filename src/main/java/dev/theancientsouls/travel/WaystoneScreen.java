package dev.theancientsouls.travel;

import dev.theancientsouls.clienthud.Panels;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.Panels.centered;
import static dev.theancientsouls.clienthud.Panels.label;
import static dev.theancientsouls.travel.Travel.text;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class WaystoneScreen extends Screen implements MenuAccess<ChestMenu> {
    private static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    private static final int ROWS = 6, WIDTH = 300, HEIGHT = 237;
    private static final int GOLD = 0xffdf83, AQUA = 0x91eaff, RED = 0xff9788, GREEN = 0xb2ffac;
    private final ChestMenu menu;
    private final Inventory inventory;
    private final Button[] rows = new Button[ROWS];
    private Button back, next, confirm, save, pin;
    private EditBox name;
    private int editing = -1, editRevision;
    private final WaystoneDrafts drafts = new WaystoneDrafts();
    private long editPosition;
    private String serverName = "";
    private boolean restoring;
    private int x, y, first, count, revision = -1, batch;
    private BlockPos origin = BlockPos.ZERO;
    private final ItemStack xp = new ItemStack(Items.EXPERIENCE_BOTTLE);

    /** Small north-up compass glyph shared with the memorial list. Stacked chevrons mean
     * a vertical trip in the same block column. No bearing is implied by an identical position. */
    public static void bearingArrow(GuiGraphics g, int x, int y, double dx, int dy, double dz, int color) {
        int ink = color | 0xff000000;
        if (dx == 0 && dz == 0) {
            if (dy == 0) {
                g.fill(x-1,y-1,x+2,y+2,ink);
                return;
            }
            int up = Integer.signum(dy);
            for (int i=-3; i<=3; i++) {
                int row = y + up*(Math.abs(i)-4);
                g.fill(x+i,row,x+i+1,row+2,ink);
                g.fill(x+i,row+4*up,x+i+1,row+4*up+2,ink);
            }
            return;
        }
        int sector = (int)Math.round(Math.atan2(dx,-dz)*4/Math.PI) & 7;
        int sx = sector == 0 || sector == 4 ? 0 : sector < 4 ? 1 : -1;
        int sy = sector == 2 || sector == 6 ? 0 : sector > 2 && sector < 6 ? 1 : -1;
        if (sx != 0 && sy != 0) {
            for (int i=-3; i<=3; i++) {
                int px=x+sx*i, py=y+sy*i;
                g.fill(px,py,px+2,py+2,ink);
            }
            int tipX=x+3*sx, tipY=y+3*sy;
            g.fill(Math.min(x-2*sx,tipX),tipY,Math.max(x-2*sx,tipX)+2,tipY+2,ink);
            g.fill(tipX,Math.min(y-2*sy,tipY),tipX+2,Math.max(y-2*sy,tipY)+2,ink);
        } else {
            if (sx == 0) g.fill(x,y-4,x+2,y+6,ink);
            else g.fill(x-4,y,x+6,y+2,ink);
            for (int i=-3; i<=3; i++) {
                int d=4-Math.abs(i), px=x+sx*d+sy*i, py=y+sy*d+sx*i;
                g.fill(px,py,px+2,py+2,ink);
            }
        }
    }

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(WaystoneMenu.TYPE, WaystoneScreen::new);
    }

    private WaystoneScreen(ChestMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.inventory = inventory;
    }

    @Override public ChestMenu getMenu() { return menu; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { inventory.player.closeContainer(); }
    @Override public void removed() {
        drafts.clear();
        menu.removed(inventory.player);
    }

    @Override protected void init() {
        x = (width - WIDTH) / 2;
        y = (height - HEIGHT) / 2;
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            rows[i] = addRenderableWidget(Button.builder(Component.empty(), b -> send(first + row))
                    .createNarration(defaultText -> stack(first + row).getHoverName().copy())
                    .bounds(x+10, y+40+i*21, 280, 20).build());
        }
        editing = -1;
        name = addRenderableWidget(new EditBox(font,x+64,y+187,116,16,text("nickname")));
        name.setHint(text("nickname"));
        name.setMaxLength(16);
        name.setFilter(Travel::validName);
        name.setResponder(value -> {
            if (!restoring && editRevision > 0) drafts.input(editPosition,value);
        });
        name.setTooltip(Tooltip.create(text("edit_hint")));
        save = addRenderableWidget(Button.builder(text("save"), b -> edit(false))
                .bounds(x+184,y+186,50,18).build());
        pin = addRenderableWidget(Button.builder(text("pin"), b -> edit(true))
                .bounds(x+236,y+186,54,18).build());
        back = addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1))
                .bounds(x+10, y+207, 20, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1))
                .bounds(x+88, y+207, 20, 20).build());
        addRenderableWidget(Button.builder(text("cancel"), b -> onClose())
                .bounds(x+116, y+207, 80, 20).build());
        confirm = addRenderableWidget(Button.builder(text("go"), b -> send(22))
                .bounds(x+200, y+207, 90, 20).build());
        update();
    }

    private ItemStack stack(int index) { return menu.getSlot(index).getItem(); }
    private CompoundTag data(int index) {
        return stack(index).getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private int visiblePage() { return (batch * WaystoneMenu.PAGE_SIZE + first) / ROWS; }
    private int pages() { return Math.max(1, Math.ceilDiv(count, ROWS)); }

    // One server batch of 18 unchanged slot IDs covers three readable, six-row screens.
    private void update() {
        var details = data(20);
        int serverPage = details.getInt("page");
        if (serverPage != batch) first = serverPage < batch ? WaystoneMenu.PAGE_SIZE - ROWS : 0;
        batch = serverPage;
        count = details.getInt("count");
        origin = BlockPos.of(details.getLong("position"));
        revision = details.getInt("revision");
        boolean loading = stack(22).is(Items.CLOCK);
        back.active = !loading && visiblePage() > 0;
        next.active = !loading && visiblePage() + 1 < pages();
        confirm.active = false;
        int target = 20;
        for (int i = 0; i < ROWS; i++) {
            var item = stack(first + i);
            rows[i].visible = item.has(DataComponents.CUSTOM_DATA);
            rows[i].active = !loading;
            if (rows[i].visible && data(first+i).getBoolean("chosen")) target = first+i;
            if (item.is(Items.ENDER_EYE) && stack(22).is(Items.LIME_DYE)) confirm.active = true;
        }
        var meta = target == 20 ? details : data(target);
        long position = meta.getLong("position");
        String alias = meta.getString("alias");
        if (target != editing || revision != editRevision || position != editPosition || !serverName.equals(alias)) {
            editing = target;
            editRevision = revision;
            editPosition = position;
            serverName = alias;
            String value = drafts.display(position,alias);
            if (!name.getValue().equals(value)) {
                restoring = true;
                try { name.setValue(value); }
                finally { restoring = false; }
            }
            pin.setMessage(text(meta.getBoolean("pin") ? "unpin" : "pin"));
        }
        name.active = pin.active = !loading && revision > 0;
        name.setEditable(name.active);
        save.active = name.active && Travel.validName(name.getValue()) && !name.getValue().strip().equals(alias);
    }

    private void edit(boolean toggle) {
        if (minecraft.screen != this || inventory.player.containerMenu != menu || !inventory.player.isAlive()
                || !(toggle ? pin : save).active || editRevision != data(20).getInt("revision")
                || editPosition != data(editing).getLong("position")) return;
        PacketDistributor.sendToServer(new Travel.Edit(menu.containerId,editRevision,editing,toggle,
                toggle ? "" : name.getValue()));
    }

    @Override public void tick() {
        if (!inventory.player.isAlive()) onClose();
        else update();
    }

    private void send(int slot) {
        if (minecraft.screen != this || inventory.player.containerMenu != menu || !inventory.player.isAlive()
                || minecraft.gameMode == null || revision <= 0 || revision != data(20).getInt("revision")) return;
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, (revision << 5) | slot);
    }

    private void turn(int direction) {
        if (stack(22).is(Items.CLOCK)) return;
        if (visiblePage() + direction < 0 || visiblePage() + direction >= pages()) return;
        int requested = first + direction * ROWS;
        if (requested < 0 || requested >= WaystoneMenu.PAGE_SIZE) send(direction < 0 ? 18 : 26);
        else {
            first = requested;
            update();
        }
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (dy==0 || name.isFocused() || mx<x+10 || mx>=x+290 || my<y+40 || my>=y+40+ROWS*21)
            return super.mouseScrolled(mx,my,dx,dy);
        turn(-(int)Math.signum(dy));
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (name.isFocused()) {
            if (key==GLFW.GLFW_KEY_ESCAPE) { clearFocus(); return true; }
            if (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) { edit(false); return true; }
            return super.keyPressed(key,scan,modifiers);
        }
        if (minecraft.options.keyInventory.matches(key, scan)) { onClose(); return true; }
        if (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(key==GLFW.GLFW_KEY_PAGE_UP?-1:1);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button>=2 && minecraft.options.keyInventory.matchesMouse(button)) {
            if (name.isFocused()) clearFocus();
            else onClose();
            return true;
        }
        return super.mouseClicked(mx,my,button);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        renderTransparentBackground(g);
        g.blitSprite(PANEL, x, y, WIDTH, HEIGHT);
    }

    private void place(GuiGraphics g, String name, int left, int middle, int space, int color) {
        if (font.width(name) <= space) {
            label(g,font,name,left,middle,space,color);
            return;
        }
        // Keep the site and biome together as two complete lines in the existing 20 px button.
        int divider = name.lastIndexOf(" · ");
        if (divider > 0 && divider + 3 < name.length()) {
            label(g,font,name.substring(0,divider),left,middle-5,space,color);
            label(g,font,name.substring(divider+3),left,middle+4,space,color);
            return;
        }
        var lines = font.getSplitter().splitLines(name,Math.max(space,(font.width(name)+1)/2),Style.EMPTY);
        if (lines.size() == 2) {
            label(g,font,lines.getFirst().getString(),left,middle-5,space,color);
            label(g,font,lines.getLast().getString(),left,middle+4,space,color);
        } else label(g,font,name,left,middle,space,color);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        update();
        super.render(g, mx, my, tick);
        int levels = inventory.player.experienceLevel;
        var selected = editing == 20 || editing < 0 ? null : data(editing);
        boolean quote = selected != null && !stack(editing).is(Items.BARRIER);
        int feeDue = quote ? selected.getInt("fare") : 0;
        int left = levels-feeDue;
        String balance = !quote ? text("balance",levels).getString()
                : left >= 0 ? text("after_fare",levels,left).getString()
                : text("shortfall",levels,-left).getString();
        int balanceWidth = Math.min(132,Math.max(50,font.width(balance)));
        int balanceX = x+288-balanceWidth;
        g.renderItem(stack(20), x+10, y+7);
        var here = stack(20).getOrDefault(DataComponents.ITEM_NAME, Component.empty());
        place(g,text("title",here).getString(),x+31,y+12,237-balanceWidth,0xffffff);
        g.renderItem(xp,balanceX-17,y+6);
        label(g,font,balance,balanceX,y+(quote ? 9 : 12),balanceWidth,left < 0 ? RED : GREEN);
        if (quote) Panels.meter(g,balanceX,y+19,balanceWidth,5,
                left < 0 ? (double)levels/feeDue : (double)left/Math.max(1,levels),
                left < 0 ? 0xffff8b72 : 0xff8be263);
        String direction = text("direction").getString(), feeTitle = text("fee").getString();
        // Reserve eight digits for the diagonal distance between opposite world corners.
        int feeWidth = Math.clamp(font.width(feeTitle),32,46), feeLeft = x+285-feeWidth;
        int rangeWidth = 48, rangeLeft = feeLeft - 6 - rangeWidth;
        int directionWidth = Math.clamp(font.width(direction)+19,39,68), directionLeft = rangeLeft - 6 - directionWidth;
        int nameWidth = directionLeft - 6 - (x+36);
        label(g,font,text("destination").getString(),x+16,y+28,nameWidth+20,GOLD);
        centered(g,font,direction,directionLeft+directionWidth/2,y+28,directionWidth,GOLD);
        centered(g,font,text("range").getString(),rangeLeft+rangeWidth/2,y+28,rangeWidth,GOLD);
        centered(g,font,feeTitle,feeLeft+feeWidth/2,y+28,feeWidth,GOLD);

        var hint = text("select");
        int color = AQUA;
        ItemStack hover = ItemStack.EMPTY;
        if (count == 0) {
            g.renderItem(stack(4), x+142, y+74);
            centered(g,font,text("empty").getString(),x+150,y+100,276,0xffffff);
            hint = text("explore",dev.theancientsouls.clienthud.ClientKeys.use());
        }
        for (int i = 0; i < ROWS; i++) {
            if (!rows[i].visible) continue;
            int top = y + 40 + i * 21;
            var icon = stack(first+i);
            var details = data(first+i);
            var target = BlockPos.of(details.getLong("position"));
            var biome = icon.getOrDefault(DataComponents.ITEM_NAME, Component.empty());
            int fee = details.getInt("fare");
            boolean chosen = details.getBoolean("chosen");
            boolean missing = icon.is(Items.BARRIER);
            boolean poor = fee > inventory.player.experienceLevel;
            if (chosen) {
                g.fill(x+11,top+1,x+14,top+19,0xffffdf83);
                g.fill(x+14,top+1,x+289,top+19,0x32ffbf3a);
                hint = missing ? text("unavailable") : poor ? text("insufficient",fee) : text("arrival",target.toShortString());
                color = poor || missing ? RED : AQUA;
            }
            g.renderItem(icon, x+16, top+2);
            if (details.getBoolean("pin")) g.drawString(font,"★",x+25,top+1,GOLD);
            place(g,biome.getString(),x+36,top+6,nameWidth,missing ? RED : chosen ? GOLD : 0xffffff);
            bearingArrow(g,directionLeft+5,top+9,target.getX()-origin.getX(),
                    target.getY()-origin.getY(),target.getZ()-origin.getZ(),AQUA);
            centered(g,font,WaystoneMenu.bearing(origin,target).getString(),directionLeft+13+(directionWidth-13)/2,
                    top+6,directionWidth-13,AQUA);
            centered(g,font,Integer.toString((int)Math.ceil(Travel.distance(origin,target))),
                    rangeLeft+rangeWidth/2,top+6,rangeWidth,0xffffff);
            centered(g,font,missing ? "-" : Integer.toString(fee),feeLeft+feeWidth/2,top+6,
                    feeWidth,poor || missing ? RED : GREEN);
            if (rows[i].isHovered()) hover = icon;
        }
        boolean checking = stack(22).is(Items.CLOCK);
        if (checking) {
            g.renderItem(stack(22),x+12,y+167);
            hint = text("loading");
            color = GOLD;
        }
        label(g,font,hint.getString(),x+(checking ? 31 : 12),y+173,checking ? 257 : 276,color);
        label(g,font,text(editing == 20 ? "here" : "chosen").getString(),x+12,y+191,48,GOLD);
        centered(g,font,(visiblePage()+1) + " / " + pages(),x+59,y+213,52,0xffffff);
        if (mx >= x+10 && mx < balanceX-18 && my >= y+6 && my < y+25) hover = stack(20);
        if (!hover.isEmpty()) g.renderTooltip(font, hover, mx, my);
    }
}
