package dev.theancientsouls.remains;

import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.travel.WaystoneScreen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.Panels.centered;
import static dev.theancientsouls.clienthud.Panels.label;

/** Read-only, owner-specific remains list. Entries never leave this screen instance. */
public final class MemorialScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 230, ROW_HEIGHT = 34;
    private static final int GOLD = 0xffffdf83, AQUA = 0xff91eaff, GREEN = 0xffb2ffac;
    private static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    private static final String[] DIRECTIONS = {
        "north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"
    };

    private final ItemStack overworld = Items.GRASS_BLOCK.getDefaultInstance();
    private final ItemStack nether = Items.NETHERRACK.getDefaultInstance();
    private final ItemStack end = Items.END_STONE.getDefaultInstance();
    private final ItemStack other = Items.COMPASS.getDefaultInstance();
    private final ItemStack swap = Items.GOLDEN_CHESTPLATE.getDefaultInstance();
    private final ItemStack take = Items.CHEST.getDefaultInstance();
    private final ItemStack overflow = Items.BARREL.getDefaultInstance();
    private final ItemStack waiting = Items.CLOCK.getDefaultInstance();
    private final ItemStack empty = Items.SOUL_LANTERN.getDefaultInstance();

    private static Component stateName(MemorialPage.Entry entry) {
        return text(switch (entry.state()) {
            case PENDING -> "swap_all";
            case EXCHANGED -> "inspect";
            case LOGOUT -> "logout";
        });
    }

    private ItemStack icon(String id) {
        return switch (id) {
            case "minecraft:overworld" -> overworld;
            case "minecraft:the_nether" -> nether;
            case "minecraft:the_end" -> end;
            default -> other;
        };
    }

    private Screen parent;
    private LocalPlayer openingPlayer;
    private MemorialPage page;
    private Button previous, next;
    private int left, top, selectedPage;
    private boolean loading = true;

    public MemorialPage page() { return loading ? null : page; }

    private static Component text(String name, Object... args) {
        return Component.translatable("memorial." + MOD_ID + "." + name, args);
    }

    public MemorialScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
        this.openingPlayer = Minecraft.getInstance().player;
    }

    /** Called after a server reply; an old connection cannot populate a new player's screen. */
    public void accept(MemorialPage updated) {
        if (updated == null || openingPlayer == null || Minecraft.getInstance().player != openingPlayer
                || Minecraft.getInstance().screen != this) return;
        page = updated;
        selectedPage = Math.max(0, Math.min(updated.page(), updated.pages() - 1));
        loading = false;
        updateButtons();
    }

    @Override protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        previous = addRenderableWidget(Button.builder(text("previous"), b -> turn(-1))
            .bounds(left + 10, top + 200, 61, 20).build());
        next = addRenderableWidget(Button.builder(text("next"), b -> turn(1))
            .bounds(left + 76, top + 200, 61, 20).build());
        addRenderableWidget(Button.builder(text("refresh"), b -> request(selectedPage))
            .bounds(left + 142, top + 200, 64, 20).build());
        addRenderableWidget(Button.builder(text("back"), b -> onClose())
            .bounds(left + 211, top + 200, 83, 20).build());
        updateButtons();
    }

    private void updateButtons() {
        if (previous == null || next == null) return;
        previous.active = page != null && selectedPage > 0;
        next.active = page != null && selectedPage + 1 < page.pages();
    }

    private void request(int requested) {
        if (openingPlayer == null || Minecraft.getInstance().player != openingPlayer) return;
        selectedPage = requested;
        loading = true;
        updateButtons();
        Memorials.request(requested);
    }

    private void turn(int direction) {
        if (page == null) return;
        int requested = selectedPage + direction;
        if (requested >= 0 && requested < page.pages()) request(requested);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (dy != 0 && mx>=left && mx<left+WIDTH && my>=top && my<top+HEIGHT) { turn(dy > 0 ? -1 : 1); return true; }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP || key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP?-1:1);
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }

    @Override public void tick() {
        if (openingPlayer == null || minecraft.player != openingPlayer || !openingPlayer.isAlive() || minecraft.getConnection()==null) minecraft.setScreen(null);
    }

    @Override public void onClose() {
        Screen destination = minecraft.player == openingPlayer ? parent : null;
        minecraft.setScreen(destination);
    }

    @Override public void removed() {
        page = null;
        parent = null;
        openingPlayer = null;
        previous = null;
        next = null;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        renderTransparentBackground(g);
        g.blitSprite(PANEL, left, top, WIDTH, HEIGHT);
    }

    private static boolean local(LocalPlayer player, MemorialPage.Entry entry) {
        return player != null && player.level().dimension().location().toString().equals(entry.dimension())
                && (player.level().dimension() != AbyssGates.ABYSS
                || entry.position() != null && AbyssSite.same(player.blockPosition(), entry.position()));
    }

    private static long distance(LocalPlayer player, BlockPos pos) {
        double dx = pos.getX() + .5 - player.getX();
        double dy = pos.getY() + .5 - player.getY();
        double dz = pos.getZ() + .5 - player.getZ();
        return Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    private static boolean sameColumn(LocalPlayer player, BlockPos pos) {
        BlockPos current = player.blockPosition();
        return current.getX() == pos.getX() && current.getZ() == pos.getZ();
    }

    private static Component bearing(LocalPlayer player, BlockPos pos) {
        double dx = pos.getX() + .5 - player.getX();
        double dz = pos.getZ() + .5 - player.getZ();
        double angle = Math.atan2(dx, -dz);
        int sector = (int)Math.floor((angle + Math.PI / 8) / (Math.PI / 4)) & 7;
        return text(DIRECTIONS[sector]);
    }

    private String location(MemorialPage.Entry entry) {
        if (entry.entrance() != null && !local(openingPlayer, entry))
            return MemorialPage.entranceLabel(entry.entrance()).getString();
        BlockPos pos = entry.position();
        if (pos == null) return text("safe_point").getString();
        String coordinates = pos.toShortString();
        if (!local(openingPlayer, entry)) return coordinates;
        String blocks = text("blocks", distance(openingPlayer, pos)).getString();
        if (sameColumn(openingPlayer, pos)) return coordinates + " · " + blocks;
        return coordinates + " · " + bearing(openingPlayer, pos).getString() + " " + blocks;
    }

    private List<Component> details(MemorialPage.Entry entry) {
        var lines = new ArrayList<Component>();
        lines.add(Component.literal("#" + entry.id() + " · ").append(stateName(entry)));
        lines.add(text(entry.exchanged() ? "take_action" : "swap_action", Component.keybind("key.use")));
        lines.add(text("gather_action",Component.keybind("key.sneak"),Component.keybind("key.use")));
        lines.add(text("dimension", MemorialPage.dimensionLabel(entry.dimension())));
        if (entry.entrance() != null) lines.add(MemorialPage.entranceLabel(entry.entrance()));
        BlockPos pos = entry.position();
        if (pos == null) lines.add(text("safe_point"));
        else {
            lines.add(text("position", pos.getX(), pos.getY(), pos.getZ()));
            if (local(openingPlayer, entry)) {
                if (!sameColumn(openingPlayer, pos)) lines.add(text("bearing", bearing(openingPlayer, pos)));
                lines.add(text("distance", distance(openingPlayer, pos)));
            }
        }
        lines.add(text("souls", entry.souls()));
        lines.add(text("items", entry.items()));
        lines.add(text("accessories", entry.accessories()));
        return lines;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        if (openingPlayer == null || minecraft.player != openingPlayer) return;
        super.render(g, mx, my, tick);
        label(g, font, title.getString(), left + 12, top + 10, 280, 0xffffffff);
        boolean hasSwap = page != null && page.entries().stream().anyMatch(entry -> !entry.exchanged());
        Component guidance = page == null || page.total() == 0 ? text("private")
                : text(hasSwap ? "swap_action" : "take_action", Component.keybind("key.use"));
        label(g, font, guidance.getString(),
                left + 12, top + 24, 280, hasSwap ? GOLD : 0xffbfbfbf);
        List<Component> hover = null;
        if (page != null) {
            int index = 0;
            for (MemorialPage.Entry entry : page.entries()) {
                if (index >= MemorialPage.PAGE_SIZE) break;
                int row = top + 40 + index * ROW_HEIGHT;
                g.fill(left + 10, row, left + 294, row + 32, index % 2 == 0 ? 0x503a4054 : 0x50303949);
                if (mx >= left + 10 && mx < left + 294 && my >= row && my < row + 32) {
                    g.fill(left + 10, row, left + 294, row + 32, 0x30ffffff);
                    hover = details(entry);
                }
                int color = entry.logout() ? AQUA : entry.exchanged() ? GREEN : GOLD;
                g.fill(left+10,row,left+12,row+32,color);
                g.renderItem(icon(entry.dimension()), left + 15, row + 8);
                g.renderItem(switch (entry.state()) {
                    case PENDING -> swap;
                    case EXCHANGED -> take;
                    case LOGOUT -> overflow;
                },left+33,row+8);
                int start = left + 53, end = left + 288;
                String name = "#" + entry.id() + "  " + MemorialPage.dimensionLabel(entry.dimension()).getString();
                String state = stateName(entry).getString();
                String position = location(entry);
                String counts = text("summary", entry.souls(), entry.items(), entry.accessories()).getString();
                // Give distant coordinates their own line without changing row or click bounds.
                BlockPos pos = entry.position();
                boolean arrow = pos != null && local(openingPlayer,entry);
                int positionX = start + (arrow ? 14 : 0);
                boolean separate = font.width(position) + 5 + font.width(counts) > end - positionX;
                int firstY = row + (separate ? 2 : 5);
                int stateX = end - Math.min(font.width(state), 116);
                label(g, font, name, start, firstY, stateX - start - 5, 0xffffffff);
                label(g, font, state, stateX, firstY, end - stateX, color);
                int countsX = end - Math.min(font.width(counts), end - start);
                int positionY = row + (separate ? 12 : 19);
                if (arrow) {
                    boolean column = sameColumn(openingPlayer,pos);
                    WaystoneScreen.bearingArrow(g,start+5,positionY+3,
                            column ? 0 : pos.getX()+.5-openingPlayer.getX(),
                            pos.getY()-openingPlayer.blockPosition().getY(),
                            column ? 0 : pos.getZ()+.5-openingPlayer.getZ(),AQUA);
                }
                label(g, font, position, positionX, positionY,
                        (separate ? end : countsX - 5) - positionX, AQUA);
                label(g, font, counts, countsX, row + (separate ? 22 : 19), end - countsX, 0xffd2d9e0);
                index++;
            }
        }
        if (page == null || page.total() == 0) {
            g.renderItem(loading ? waiting : empty,left + WIDTH / 2 - 8,top + 80);
            centered(g,font,text(loading ? "loading" : "empty").getString(),left + WIDTH / 2,top + 101,280,
                    loading ? GOLD : AQUA);
        }
        if (page != null) {
            Component counter = loading ? text("loading")
                : text("page", selectedPage + 1, page.pages(), page.total());
            centered(g, font, counter.getString(), left + WIDTH / 2, top + 181, 280, loading ? GOLD : 0xffffffff);
        }
        if (hover != null) {
            var wrapped = new ArrayList<net.minecraft.util.FormattedCharSequence>();
            for (var line : hover) wrapped.addAll(font.split(line,Math.min(260,width-20)));
            g.renderTooltip(font, wrapped, mx, my);
        }
    }
}
