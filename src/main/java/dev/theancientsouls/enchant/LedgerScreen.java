package dev.theancientsouls.enchant;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import static dev.theancientsouls.clienthud.Panels.*;
import dev.theancientsouls.enchant.Ledger.Action;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import org.lwjgl.glfw.GLFW;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.enchant.Enchanting.text;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class LedgerScreen extends Screen implements MenuAccess<Ledger> {
    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Enchanting.LEDGER_MENU.get(), LedgerScreen::new);
    }

    @SubscribeEvent public static void ledgerHint(ItemTooltipEvent event) {
        if (!event.getItemStack().is(Enchanting.LEDGER.get())) return;
        event.getToolTip().add(text("ui.deposit_hint").copy().withStyle(ChatFormatting.GOLD));
        event.getToolTip().add(text("ui.withdraw_hint").copy().withStyle(ChatFormatting.AQUA));
    }

    private static final int COLS = 3, ROWS = 5, PAGE = COLS * ROWS;
    private static final int CELL_W = 94, CELL_H = 31, NAME_W = CELL_W - 25 - 4;
    private final Ledger menu;
    private final Inventory inventory;
    private final List<Button> tiles = new ArrayList<>();
    private final List<Integer> matches = new ArrayList<>();
    private List<Ledger.Entry> catalog = List.of();
    private CompoundTag stock;
    private EditBox query;
    private RuneAtlas atlas;
    private EditBox atlasQuery;
    private Button atlasOpen;
    private int atlasKnowledge;
    private boolean restoreSearchFocus;
    private static int nextSerial;
    private Button prev, next, clear, confirm, cancel, done, take, merge, split, grade;
    private static final String[] GRADES = {"all", RuneTiers.STANDARD, RuneTiers.ADVANCED, RuneTiers.PINNACLE};
    private int tier;
    private Action mode = Action.TAKE;
    private Ledger.Conversion plan;
    private final ItemStack plainBook = new ItemStack(Items.BOOK);
    private ItemStack outputBook = ItemStack.EMPTY;
    private int x, y, page, version = -1;
    private int selected = -1, selectedVersion = -1;
    private String selectedId;

    private LedgerScreen(Ledger menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.inventory = inventory;
    }

    @Override public Ledger getMenu() { return menu; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { inventory.player.closeContainer(); }
    @Override public void removed() { menu.removed(inventory.player); }

    @Override protected void init() {
        x = width/2 - 154;
        y = height/2 - 111;
        if (atlas!=null) {
            initAtlas();
            return;
        }
        atlasOpen=addRenderableWidget(Button.builder(text("atlas.open"), b -> openAtlas())
                .bounds(x+109,y+9,34,19).tooltip(Tooltip.create(text("atlas.title"))).build());
        String saved = query == null ? "" : query.getValue();
        query = addRenderableWidget(new EditBox(font,x+148,y+10,128,17,text("search")));
        query.setHint(text("search"));
        query.setMaxLength(64);
        query.setValue(saved);
        query.setResponder(value -> { page = 0; filter(); });
        clear = addRenderableWidget(Button.builder(Component.literal("×"), b -> {
            query.setValue("");
            setFocused(query);
        }).tooltip(Tooltip.create(text("clear"))).bounds(x+280,y+9,18,19).build());
        tiles.clear();
        for (int i=0; i<PAGE; i++) {
            int index = i;
            tiles.add(addRenderableWidget(Button.builder(Component.empty(), button -> select(index))
                .bounds(x+10+(i%COLS)*(CELL_W+3),y+31+(i/COLS)*(CELL_H+1),CELL_W,CELL_H).build()));
        }
        prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1)).bounds(x+10,y+193,23,18).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1)).bounds(x+81,y+193,23,18).build());
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(x+219,y+193,79,18).build());
        grade = addRenderableWidget(Button.builder(text("tier."+GRADES[tier]), b -> {
            tier=(tier+1)%GRADES.length;
            b.setMessage(text("tier."+GRADES[tier]));
            page=0;
            filter();
        }).bounds(x+111,y+193,102,18).tooltip(Tooltip.create(text("tier.filter"))).build());
        take = tab("preview", Action.TAKE, 63);
        merge = tab("merge_preview", Action.MERGE, 154);
        split = tab("split_preview", Action.SPLIT, 245);
        confirm = addRenderableWidget(Button.builder(text("confirm_take"), b -> submit())
            .bounds(x+111,y+193,102,18).build());
        cancel = addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> dismiss())
            .bounds(x+219,y+193,79,18).build());
        dismiss();
        reload();
    }

    private Button tab(String key, Action action, int center) {
        return addRenderableWidget(Button.builder(text(key), b -> choose(action))
                .bounds(x+center-44,y+39,88,20).build());
    }

    private void openAtlas() {
        if (atlas!=null || selected>=0 || version<=0 || version!=menu.revision() || menu.knowledgeVersion()<=0
                || inventory.player.containerMenu!=menu || minecraft.getConnection()==null) return;
        restoreSearchFocus=query.isFocused();
        atlas=new RuneAtlas(inventory.player);
        atlasKnowledge=menu.knowledgeVersion();
        atlas.load(menu,++nextSerial);
        rebuildWidgets();
        setFocused(atlasQuery);
    }

    private void initAtlas() {
        String saved=atlasQuery==null ? "" : atlasQuery.getValue();
        int prior=atlas.page;
        atlasQuery=addRenderableWidget(new EditBox(font,x+148,y+10,128,17,text("search")));
        atlasQuery.setHint(text("search"));
        atlasQuery.setMaxLength(128);
        atlasQuery.setValue(saved);
        atlasQuery.setResponder(value -> {
            atlas.filter(value);
            atlasPage(0);
        });
        clear=addRenderableWidget(Button.builder(Component.literal("×"),b -> {
            atlasQuery.setValue("");
            setFocused(atlasQuery);
        }).tooltip(Tooltip.create(text("clear"))).bounds(x+280,y+9,18,19).build());
        prev=addRenderableWidget(Button.builder(Component.literal("<"),b -> atlasPage(-1)).bounds(x+10,y+193,23,18).build());
        next=addRenderableWidget(Button.builder(Component.literal(">"),b -> atlasPage(1)).bounds(x+81,y+193,23,18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK,b -> leaveAtlas()).bounds(x+219,y+193,79,18).build());
        atlas.filter(saved);
        atlasPage(prior);
    }

    private void atlasPage(int delta) {
        atlas.page=Math.clamp(atlas.page+delta,0,atlas.last());
        prev.active=atlas.page>0;
        next.active=atlas.page<atlas.last();
    }

    private void leaveAtlas() {
        atlas=null;
        atlasQuery=null;
        rebuildWidgets();
        setFocused(restoreSearchFocus ? query : null);
    }

    void atlasReply(int serial,List<String> learned) {
        if (atlas!=null && atlasKnowledge==menu.knowledgeVersion()) atlas.receive(serial,learned);
    }

    public boolean atlasReady() { return atlas!=null && atlas.ready(); }
    public boolean atlasLearned(String id) { return atlas!=null && atlas.learned(id); }

    @Override public void tick() {
        if (!inventory.player.isAlive()) onClose();
        else if (atlas!=null) {
            if (menu.revision()>0 && menu.knowledgeVersion()>0
                    && (menu.revision()!=version || menu.knowledgeVersion()!=atlasKnowledge)) {
                version=menu.revision();
                atlasKnowledge=menu.knowledgeVersion();
                atlas.load(menu,++nextSerial);
            }
        }
        else if (version != menu.revision()) reload();
        else updateConfirm();
    }

    private void reload() {
        dismiss();
        version = menu.revision();
        stock = Ledger.read(inventory.player.getMainHandItem());
        catalog = Ledger.catalog(inventory.player, stock);
        filter();
    }

    private String name(int index) { return catalog.get(index).key().value().description().getString(); }

    private void filter() {
        matches.clear();
        String q = query.getValue().strip().toLowerCase(Locale.ROOT);
        for (int i=0; i<catalog.size(); i++) {
            var row = catalog.get(i);
            if (tier!=0 && !GRADES[tier].equals(row.tier())) continue;
            if (name(i).toLowerCase(Locale.ROOT).contains(q) || row.id().contains(q)
                || RuneTiers.label(row.tier()).getString().equalsIgnoreCase(q)) matches.add(i);
        }
        matches.sort(Comparator.comparing(this::name));
        turn(0);
    }

    private int lastPage() { return Math.max(0, (matches.size()-1)/PAGE); }

    private void turn(int delta) {
        dismiss();
        page = Math.clamp(page+delta,0,lastPage());
        prev.active = page > 0;
        next.active = page < lastPage();
        for (int i=0; i<PAGE; i++) {
            int pos = page*PAGE+i;
            tiles.get(i).visible = pos < matches.size();
            tiles.get(i).active = pos < matches.size();
            if (pos < matches.size()) {
                int index = matches.get(pos);
                String name = name(index);
                var item = catalog.get(index);
                String hint = name+"  "+text("level").getString()+" "+item.level()+"  ×"+item.count();
                tiles.get(i).setTooltip(Tooltip.create(Component.literal(hint+"\n")
                    .append(RuneTooltip.detail(item.key(),EnchantmentGrid.piece(item.key())))));
            }
        }
    }

    private void select(int row) {
        int pos = page*PAGE + row;
        if (selected >= 0 || version <= 0 || version != menu.revision() || pos >= matches.size()) return;
        selected = matches.get(pos);
        selectedVersion = version;
        selectedId = catalog.get(selected).id();
        var entry = catalog.get(selected);
        outputBook = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(entry.key(),entry.level()));
        for (Button tile : tiles) tile.visible = tile.active = false;
        take.visible = merge.visible = split.visible = true;
        confirm.visible = cancel.visible = true;
        grade.visible = done.visible = false;
        atlasOpen.visible=false;
        query.visible=clear.visible=prev.visible=next.visible=false;
        setFocused(null);
        choose(Action.TAKE);
    }

    private void choose(Action action) {
        if (!selectedValid()) return;
        mode = action;
        plan = mode == Action.TAKE ? null : Ledger.conversion(catalog.get(selected), stock, mode);
        take.active = mode != Action.TAKE;
        merge.active = mode != Action.MERGE;
        split.active = mode != Action.SPLIT;
        confirm.setMessage(text(switch (mode) {
            case TAKE -> "confirm_take";
            case MERGE -> "confirm_merge";
            case SPLIT -> "confirm_split";
        }));
        updateConfirm();
    }

    private boolean selectedValid() {
        return selected >= 0 && selected < catalog.size() && selectedVersion > 0
            && selectedVersion == version && selectedVersion == menu.revision()
            && selectedId != null && selectedId.equals(catalog.get(selected).id())
            && catalog.get(selected).count() > 0;
    }

    private void updateConfirm() {
        if (confirm != null) confirm.active = selectedValid() && minecraft.screen == this
            && inventory.player.containerMenu == menu && inventory.player.isAlive() && minecraft.gameMode != null
            && (mode == Action.TAKE ? Ledger.books(inventory.player) > 0 && !Ledger.full(inventory.player)
                                    : plan != null && plan.reason() == null);
    }

    private void dismiss() {
        selected = -1;
        selectedVersion = -1;
        selectedId = null;
        outputBook = ItemStack.EMPTY;
        plan = null;
        if (take != null) take.visible = merge.visible = split.visible = false;
        if (confirm != null) confirm.visible = false;
        if (cancel != null) cancel.visible = false;
        if (done != null) done.visible = true;
        if (grade != null) grade.visible = true;
        if (atlasOpen!=null) atlasOpen.visible=true;
        query.visible=clear.visible=prev.visible=next.visible=true;
        if (getFocused() instanceof Button b && !b.visible) setFocused(null);
        for (int i = 0; i < tiles.size(); i++) {
            var tile = tiles.get(i);
            tile.active = tile.visible = page * PAGE + i < matches.size();
        }
    }

    private void submit() {
        updateConfirm();
        if (!confirm.active || minecraft.screen != this || inventory.player.containerMenu != menu
            || !inventory.player.isAlive()) return;
        int action = menu.request(selected, mode);
        dismiss();
        if (action != -1) minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action);
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button>=2 && minecraft.options.keyInventory.matchesMouse(button)) {
            back();
            return true;
        }
        var before=atlas;
        boolean clearing=button==0 && clear.active && clear.visible && clear.isMouseOver(mx,my);
        boolean handled=super.mouseClicked(mx,my,button);
        // Vanilla focuses the clicked widget *after* its callback, even if that widget
        // was just removed by rebuildWidgets(). Never type into a detached search box.
        if (handled && (clearing || before!=atlas)) {
            setDragging(false);
            if (atlas!=null) setFocused(atlasQuery);
            else setFocused(clearing || restoreSearchFocus ? query : null);
        }
        if (handled && getFocused() instanceof Button b && !b.visible) setFocused(null);
        return handled;
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (selected>=0 || dy==0 || hasControlDown()) return false;
        if (atlas!=null) atlasPage(-(int)Math.signum(dy));
        else turn(-(int)Math.signum(dy));
        return true;
    }

    private void back() {
        if (atlas!=null) leaveAtlas();
        else if (selected>=0) dismiss();
        else onClose();
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        EditBox input=atlas!=null ? atlasQuery : query;
        if (key==GLFW.GLFW_KEY_ESCAPE || !input.isFocused() && minecraft.options.keyInventory.matches(key,scan)) {
            if (atlas==null && selected<0 && input.isFocused()) setFocused(null);
            else back();
            return true;
        }
        if (selected<0 && (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN)) {
            int delta=key==GLFW.GLFW_KEY_PAGE_UP?-1:1;
            if (atlas!=null) atlasPage(delta);
            else turn(delta);
            return true;
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        renderTransparentBackground(g);
        g.blitSprite(PANEL,x,y,308,222);
        if (selected >= 0) {
            g.blitSprite(PANEL,x+10,y+31,288,158);
            inset(g,x+20,y+107,268,44);
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        if (atlas!=null) {
            clear.active=!atlasQuery.getValue().isEmpty();
            super.render(g,mx,my,tick);
            atlas.draw(g,font,x,y,mx,my);
            return;
        }
        atlasOpen.active=version>0 && version==menu.revision() && menu.knowledgeVersion()>0;
        clear.active = !query.getValue().isEmpty();
        if (selected >= 0 && !selectedValid()) dismiss();
        updateConfirm();
        super.render(g,mx,my,tick);
        String stock = text("stock",matches.size()).getString();
        int right=atlasOpen.visible?105:141;
        int stockWidth = Math.min(34,font.width(stock));
        label(g,font,title.getString(),x+11,y+14,right-15-stockWidth,0xffffff);
        label(g,font,stock,x+right-stockWidth,y+14,stockWidth,AQUA);
        if (catalog.isEmpty()) {
            centered(g,font,text("empty").getString(),x+154,y+87,288,0xffffff);
            centered(g,font,text("ui.deposit_hint").getString(),x+154,y+105,288,GOLD);
        } else if (matches.isEmpty()) centered(g,font,text("none").getString(),x+154,y+99,288,0xffffff);
        for (int i=0; i<PAGE && tiles.get(i).visible; i++) {
            int index = matches.get(page*PAGE+i);
            var entry = catalog.get(index);
            var tile = tiles.get(i);
            int left = tile.getX(), top = tile.getY();
            inset(g,left+4,top+3,18,24);
            for (var cell : EnchantmentGrid.piece(entry.key()).cells) {
                int px = left+7+cell[0]*4, py = top+5+cell[1]*4;
                g.fill(px,py,px+3,py+3,0xff90efff);
            }
            RuneScreen.mark(g,left+10,top+19,RuneMark.forId(entry.key().getRegisteredName()),1,0xffffff);
            label(g,font,RuneTooltip.shortName(entry.key()),left+25,top+5,NAME_W,0xffffff);
            String level = Integer.toString(entry.level()), count = "×"+entry.count();
            int levelWidth = Math.min(22,font.width(level));
            int countWidth = Math.min(NAME_W-levelWidth-17,font.width(count));
            label(g,font,text("tier.badge."+entry.tier()).getString(),left+25,top+17,11,RuneTooltip.color(entry.tier()));
            label(g,font,level,left+38,top+17,levelWidth,GOLD);
            label(g,font,count,left+CELL_W-4-countWidth,top+17,countWidth,GREEN);
            // Two copies of this exact grade/level fund a merge. This is not a storage cap.
            if (entry.level()<Enchanting.cap(entry.key()))
                pips(g,left+CELL_W-17,top+26,13,2,Math.min(2,entry.count()),2,0xffa2e098);
        }
        String pages = (page+1)+" / "+(lastPage()+1);
        if (selected<0) centered(g,font,pages,x+57,y+198,44,0xffffff);
        if (selected >= 0) preview(g,mx,my);
    }

    private void preview(GuiGraphics g, int mx, int my) {
        var entry = catalog.get(selected);
        String fullName = RuneTiers.label(entry.key()).getString()+" · "+RuneTooltip.shortName(entry.key());
        int nameX = x+64, nameY = y+71;
        label(g,font,fullName,nameX,nameY,129,GOLD);
        if (mx >= nameX && mx < nameX+129 && my >= nameY && my < nameY+11 && font.width(fullName)>129)
            g.renderTooltip(font,Component.literal(fullName),mx,my);
        label(g,font,text("level").getString()+" "+entry.level(),nameX,y+87,49,0xffffff);
        label(g,font,text("count").getString()+" ×"+entry.count(),x+118,y+87,75,GREEN);
        int iconX=x+24, iconY=y+70;
        inset(g,iconX-4,iconY-4,36,36);
        for (var cell : EnchantmentGrid.piece(entry.key()).cells) {
            int px=iconX+cell[0]*9, py=iconY+cell[1]*9;
            g.fill(px,py,px+8,py+8,0xff90efff);
        }
        var first = EnchantmentGrid.piece(entry.key()).cells[0];
        RuneScreen.mark(g,iconX+1+first[0]*9,iconY+1+first[1]*9,
                RuneMark.forId(entry.key().getRegisteredName()),1,0x163044);
        if (mode == Action.TAKE) {
            int books = Ledger.books(inventory.player);
            bookFlow(g,books,mx,my);
            delta(g,entry.level(),entry.count(),entry.count()-1,115);
            centered(g,font,text("offhand_books",books).getString(),x+154,y+133,252,books > 0 ? GREEN : RED);
            Component status = books <= 0 ? text("book") : Ledger.full(inventory.player) ? text("full") : text("fee_book");
            centered(g,font,status.getString(),x+154,y+165,268,confirm.active ? AQUA : RED);
        } else {
            conversionFlow(g,entry);
            if (plan.reason() != null) {
                centered(g,font,plan.reason().getString(),x+154,y+125,252,RED);
            } else {
                delta(g,entry.level(),entry.count(),entry.count()-plan.cost(),115);
                delta(g,plan.level(),plan.prior(),plan.prior()+plan.gain(),133);
            }
            centered(g,font,text("conversion_free").getString(),x+154,y+165,268,AQUA);
        }
    }

    private void bookFlow(GuiGraphics g,int books,int mx,int my) {
        int left=x+204, top=y+74;
        g.blitSprite(SLOT,left,top,18,18);
        g.renderItem(plainBook,left+1,top+1);
        g.renderItemDecorations(font,plainBook,left+1,top+1,Integer.toString(books));
        if (books==0) g.renderOutline(left,top,18,18,0xffff9988);
        centered(g,font,"→",left+37,top+5,20,confirm.active ? GREEN : RED);
        g.blitSprite(SLOT,left+56,top,18,18);
        g.renderItem(outputBook,left+57,top+1);
        if (!confirm.active) g.renderOutline(left+56,top,18,18,0xffff9988);
        if (mx>=left+56 && mx<left+74 && my>=top && my<top+18) g.renderTooltip(font,outputBook,mx,my);
    }

    private void conversionFlow(GuiGraphics g,Ledger.Entry entry) {
        int left=x+199, top=y+74;
        int tint=RuneTooltip.color(entry.tier());
        for (int i=0;i<plan.cost();i++) unit(g,entry,left+36-19*plan.cost()+i*19,top,
                i<entry.count() ? tint : RED);
        centered(g,font,"→",left+43,top+5,13,plan.reason()==null ? GREEN : RED);
        for (int i=0;i<plan.gain();i++) unit(g,entry,left+51+19*i,top,plan.reason()==null ? tint : RED);
    }

    private static void unit(GuiGraphics g,Ledger.Entry entry,int left,int top,int tint) {
        inset(g,left,top,17,18);
        RuneScreen.mark(g,left+3,top+4,RuneMark.forId(entry.key().getRegisteredName()),2,tint);
    }

    private void delta(GuiGraphics g, int level, int before, int after, int top) {
        label(g,font,text("level").getString()+" "+level,x+28,y+top,74,GOLD);
        centered(g,font,"×"+before,x+143,y+top,76,0xffffff);
        centered(g,font,"→",x+192,y+top,16,MUTED);
        centered(g,font,"×"+after,x+242,y+top,76,after > before ? GREEN : AQUA);
    }
}
