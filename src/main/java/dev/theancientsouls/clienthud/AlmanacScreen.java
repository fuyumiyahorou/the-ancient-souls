package dev.theancientsouls.clienthud;

import dev.theancientsouls.food.Food;
import dev.theancientsouls.world.Climate;
import dev.theancientsouls.world.Climate.Season;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import static dev.theancientsouls.clienthud.SurvivalHud.label;

/** Client-side view of the shared world calendar. Selecting a date never changes world time. */
public final class AlmanacScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 230, PAGE = Climate.DAYS_PER_YEAR / 4;
    private static final int GOLD = 0xff000000 | Panels.GOLD, AQUA = 0xff000000 | Panels.AQUA;
    private static final int GREEN = 0xff000000 | Panels.GREEN;
    private final Screen parent;
    private final net.minecraft.client.player.LocalPlayer owner=net.minecraft.client.Minecraft.getInstance().player;
    private final ItemStack clock = Items.CLOCK.getDefaultInstance();
    private final Button[] cells = new Button[PAGE];
    private int left, top, selected;
    private boolean following = true;
    private Component range;

    // Representative temperatures feed the same seasonal boundaries as crops and the HUD.
    private enum Region {
        TEMPERATE("temperate", 0.7f, Items.OAK_SAPLING),
        TROPICAL("tropical", 1.0f, Items.COCOA_BEANS),
        COLD("cold", 0f, Items.SNOWBALL);

        final Component title;
        final ItemStack icon;
        final Season[] seasons = new Season[Climate.DAYS_PER_YEAR];

        Region(String key, float temperature, Item item) {
            title = text(key);
            icon = item.getDefaultInstance();
            for (int i = 0; i < seasons.length; i++)
                seasons[i] = Climate.seasonAt((long)i * Level.TICKS_PER_DAY, temperature);
        }

        boolean starts(int day) {
            return seasons[day - 1] != seasons[Math.floorMod(day - 2, seasons.length)];
        }
    }

    private static final Region[] REGIONS = Region.values();

    AlmanacScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
    }

    private static Component text(String key, Object... args) {
        return label("almanac." + key, args);
    }

    private static Component seasonName(Season season) {
        String key = season.name().toLowerCase(Locale.ROOT);
        return season == Season.LONG_WINTER || season == Season.SHORT_SUMMER ? text(key) : label("season." + key);
    }

    public int selectedDay() { return selected; }

    private int firstDay() { return 1 + (selected - 1) / PAGE * PAGE; }

    private int today() { return Climate.day(minecraft.player.level()); }

    private void select(int day, boolean follow) {
        following = follow;
        selected = 1 + Math.floorMod(day - 1, Climate.DAYS_PER_YEAR);
        int first = firstDay();
        range = text("range", first, first + PAGE - 1);
        for (int i = 0; i < PAGE; i++) cells[i].setMessage(Component.literal(Integer.toString(first + i)));
    }

    @Override protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> select(selected - PAGE, false))
                .bounds(left + 10, top + 22, 20, 20).createNarration(n -> text("prev").copy()).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> select(selected + PAGE, false))
                .bounds(left + 274, top + 22, 20, 20).createNarration(n -> text("next").copy()).build());
        for (int i = 0; i < cells.length; i++) {
            int index = i;
            cells[i] = addRenderableWidget(Button.builder(Component.empty(), b -> select(firstDay() + index, false))
                    .bounds(left + 10 + i % 7 * 41, top + 44 + i / 7 * 19, 38, 18)
                    .createNarration(n -> label("day", firstDay() + index).copy()).build());
        }
        addRenderableWidget(Button.builder(text("jump"), b -> select(today(), true))
                .bounds(left + 10, top + 201, 91, 20).build());
        addRenderableWidget(dev.theancientsouls.adventure.EventStatusScreen.entry(this,left+105,top+201));
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose())
                .bounds(left + 203, top + 201, 91, 20).build());
        select(following ? today() : selected, following);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() { if (!JournalScreen.current(minecraft,owner)) minecraft.setScreen(null); }
    @Override public void onClose() { minecraft.setScreen(JournalScreen.current(minecraft,owner)?parent:null); }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        int step=switch (key) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT -> -1;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT -> 1;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_UP -> -7;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN -> 7;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP -> -PAGE;
            case org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN -> PAGE;
            default -> 0;
        };
        if (step==0) return super.keyPressed(key,scan,modifiers);
        select(selected+step,false);
        setFocused(cells[selected-firstDay()]);
        return true;
    }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) {
        super.renderBackground(g, x, y, tick);
        g.blitSprite(Panels.PANEL, left, top, WIDTH, HEIGHT);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tick) {
        var player = minecraft.player;
        if (player == null) return;
        int day = today();
        if (following && selected != day) select(day, true);
        super.render(g, mouseX, mouseY, tick);
        Season here = Climate.season(player.level(), player.blockPosition());
        Region local = null;
        for (var region : REGIONS) if (region.seasons[day - 1] == here) local = region;
        g.renderItem(clock, left + 10, top + 5);
        Panels.label(g,font,title.getString(),left+30,top+9,87,0xffffff);
        var now = Component.empty().append(label("day", day)).append(" · ");
        if (local == null) now.append(text("no_season"));
        else now.append(local.title).append(" · ").append(seasonName(here));
        Panels.label(g,font,now.getString(),left+294-Math.min(172,font.width(now)),top+9,172,Panels.GOLD);
        var heading = Component.empty();
        if (local == null) heading.append(text("overworld")).append(" · ");
        heading.append(range).append("    " + ((selected - 1) / PAGE + 1) + " / 4");
        var notice = EventNotice.current(player);
        Panels.centered(g,font,heading.getString(),left+152,top+(notice==null ? 28 : 22),238,0xffffff);
        if (notice!=null) {
            // A selected future day affects only the crop table. The warning is always live.
            var alert = notice.summary().copy().append(" · ").append(notice.safety());
            Panels.centered(g,font,alert.getString(),left+152,top+33,238,notice.color());
        }
        markDays(g, day);
        forecast(g, local);
        if (mouseX>=left+178 && mouseX<left+290 && mouseY>=top+136 && mouseY<top+148)
            g.renderTooltip(font,font.split(text("baseline"),160),mouseX,mouseY);
    }

    private void markDays(GuiGraphics g, int day) {
        for (int i = 0; i < PAGE; i++) {
            int date = firstDay() + i, x = cells[i].getX(), y = cells[i].getY();
            if (date == selected) g.renderOutline(x, y, 38, 18, AQUA);
            if (date == day) g.fill(x + 3, y + 3, x + 6, y + 15, GOLD);
            for (var region : REGIONS) if (region.starts(date)) {
                g.fill(x + 31, y + 3, x + 35, y + 7, GREEN);
                break;
            }
        }
        int y = top + 123;
        g.fill(left + 15, y, left + 18, y + 9, GOLD);
        g.drawString(font, text("today"), left + 23, y, Panels.GOLD);
        g.renderOutline(left + 94, y, 10, 9, AQUA);
        g.drawString(font, text("selected"), left + 109, y, Panels.AQUA);
        g.fill(left + 201, y + 2, left + 206, y + 7, GREEN);
        g.drawString(font, text("change"), left + 211, y, Panels.GREEN);
    }

    private void forecast(GuiGraphics g, Region local) {
        int y = top + 137;
        g.drawString(font, label("day", selected), left + 15, y, Panels.AQUA);
        g.drawCenteredString(font, text("season"), left + 131, y, Panels.MUTED);
        g.drawCenteredString(font, text("growth"), left + 204, y, Panels.MUTED);
        g.drawCenteredString(font, text("yield"), left + 263, y, Panels.MUTED);
        for (int i = 0; i < REGIONS.length; i++) {
            var region = REGIONS[i];
            Season season = region.seasons[selected - 1];
            int row = top + 148 + i * 17;
            Panels.inset(g, left + 10, row, 284, 17);
            if (local == region) {
                g.fill(left + 11, row + 1, left + 293, row + 16, 0x20ffcc52);
                g.fill(left + 11, row + 1, left + 13, row + 16, GOLD);
            }
            g.renderItem(region.icon, left + 15, row + 1);
            g.drawString(font, region.title, left + 34, row + 5, local == region ? Panels.GOLD : 0xffffff);
            if (region.starts(selected)) g.fill(left + 89, row + 6, left + 94, row + 11, GREEN);
            g.drawCenteredString(font, seasonName(season), left + 131, row + 5, 0xffffff);
            rate(g, left + 204, row, Food.growthPercent(season));
            rate(g, left + 263, row, Food.yieldPercent(season));
        }
    }

    private void rate(GuiGraphics g, int x, int y, int percent) {
        int color=percent>100?Panels.GREEN:percent<100?Panels.RED:0xffffff;
        g.drawCenteredString(font,percent+"%",x,y+2,color);
        // 50 inner pixels span 0–125%, so the 100% reference is 40 pixels from zero.
        Panels.meter(g,x-26,y+12,52,4,percent/125.0,0xff000000 | (percent==100?Panels.AQUA:color));
        g.fill(x+15,y+11,x+16,y+16,0xffffdc85);
    }
}
