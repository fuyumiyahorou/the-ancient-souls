package dev.theancientsouls.enchant;

import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.equipment.Fittings;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.enchant.Enchanting.text;

/** A view over the server's synchronized offers, layout, cursor and preview. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RuneScreen extends AbstractContainerScreen<RuneMenu> {
    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Enchanting.RUNE_MENU.get(), RuneScreen::new);
        event.register(Enchanting.GRIND_MENU.get(), RuneScreen::new);
    }

    private static final int CELL = 17, ROW_X = 103, ROW_W = 200, ROW_Y = 36, ROW_STEP = 30;
    private static final int GOLD = 0xffdf83, AQUA = 0x91ecff, GREEN = 0xb2ffac, RED = 0xff9988;
    private final Inventory inv;
    private final boolean grind;
    private final Button[] rows = new Button[3];
    private Button prev, next, rotate, cancel, store, confirm;
    private final ItemStack station;
    private final ItemStack partHint;
    private final ItemStack dictionaryHint = new ItemStack(Enchanting.LEDGER.get());
    private final ItemStack lapisHint = new ItemStack(Items.LAPIS_LAZULI);
    private final ItemStack levelsHint = new ItemStack(Items.EXPERIENCE_BOTTLE);
    private boolean shelfVisible;
    private int page, pick;
    private Offer chosen;
    private int shownConfirm = -1, shownStore = -1;

    private RuneScreen(RuneMenu menu, Inventory inventory, Component title) {
        super(menu,inventory,title);
        imageWidth = 312;
        imageHeight = 234;
        inv = inventory;
        grind = menu.grinding();
        station = new ItemStack(grind ? Items.GRINDSTONE : Items.ENCHANTING_TABLE);
        partHint = grind ? Fittings.core("iron_chestplate") : new ItemStack(Items.BOOK);
    }

    private static Component ui(String key, Object... args) { return text("ui." + key, args); }
    private ItemStack slot(int i) { return menu.getContainer().getItem(i); }
    private ItemStack choice(int index) { return slot(RuneMenu.choiceSlot(index)); }
    private ItemStack input(int id) { return menu.getSlot(id).getItem(); }
    private boolean ledger() { return input(RuneMenu.DICTIONARY).is(Enchanting.LEDGER.get()); }
    private boolean book() { return input(RuneMenu.TARGET).is(Items.BOOK); }
    private boolean hasTarget() {
        var target = input(RuneMenu.TARGET);
        return !target.isEmpty() && menu.getSlot(RuneMenu.TARGET).mayPlace(target)
                && ItemStack.matches(target,slot(45));
    }
    private boolean ready() { return menu.request(53)>=0 && ledger() && hasTarget(); }
    private boolean finishedBook() { return !grind && input(RuneMenu.TARGET).is(Items.ENCHANTED_BOOK); }

    private void click(int id, int button) {
        if (minecraft.gameMode != null && inv.player.containerMenu == menu && menu.getCarried().isEmpty()
                && ready() && shownStore == menu.request(53))
            minecraft.gameMode.handleInventoryMouseClick(menu.containerId, id, button, ClickType.PICKUP, inv.player);
    }

    private void submit(int action) {
        if (action >= 0 && minecraft.gameMode != null && inv.player.containerMenu == menu && menu.getCarried().isEmpty() && ready()
                && (!grind || pick>=0 && pick/3==page) && action == menu.request(action & 63))
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
    }

    private Button button(Component label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(new Button(Button.builder(label,b -> action.run())
                .bounds(leftPos+x,topPos+y,width,18)) {
            @Override public void renderString(GuiGraphics g, Font font, int color) {
                Panels.centered(g,font,getMessage().getString(),getX()+getWidth()/2,getY()+5,getWidth()-6,color);
            }
        });
    }

    @Override protected void init() {
        super.init();
        for (int row=0; row<rows.length; row++) {
            int r = row;
            rows[r] = addRenderableWidget(Button.builder(Component.empty(), b -> click(RuneMenu.choiceSlot(3*page+r),0))
                    .bounds(leftPos+ROW_X,topPos+ROW_Y+ROW_STEP*r,ROW_W,28)
                    .createNarration(s -> choice(page*3+r).getHoverName().copy()).build());
        }
        if (grind) {
            prev = button(Component.literal("<"),182,147,22,() -> turn(-1));
            next = button(Component.literal(">"),280,147,22,() -> turn(1));
        } else {
            rotate = button(ui("turn"),182,147,57,() -> click(42,0));
            cancel = button(ui("reset"),242,147,60,() -> click(43,0));
            store = button(ui("store"),182,167,120,() -> submit(shownStore));
        }
        button(CommonComponents.GUI_BACK,182,207,120,this::onClose);
        confirm = button(ui(grind ? "recover" : "apply"),182,187,120,
                () -> submit(shownConfirm));
    }

    private int count() {
        if (!ready()) return 0;
        int n = 0;
        while (n < (grind ? 12 : 3) && !choice(n).isEmpty()) n++;
        return n;
    }

    private void turn(int delta) { page = Math.clamp(page + delta, 0, Math.max(0,(count()-1)/3)); }
    private boolean saving() { return slot(49).is(Items.WRITABLE_BOOK); }
    private boolean moving() { return slot(42).is(Items.ARROW); }

    private record Offer(Holder<Enchantment> key, int level, int fee, boolean ledgerOnly) {
        Component name() {
            return key.value().description().copy().append(" ").append(level > 10 ? Component.literal(Integer.toString(level))
                    : Component.translatable("enchantment.level." + level));
        }
    }

    private Offer offer(int index) {
        var runes = choice(index).getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY);
        if (runes.isEmpty()) return null;
        var entry = runes.entrySet().iterator().next();
        return new Offer(entry.getKey(),entry.getIntValue(),RuneMenu.shownFee(choice(index), grind, index),
                RuneMenu.ledgerOnly(choice(index)));
    }

    private boolean affordable(Offer offer) {
        return inv.player.hasInfiniteMaterials() || inv.player.experienceLevel >= offer.fee
                && (grind || input(RuneMenu.LAPIS).getCount() >= offer.fee);
    }

    private int gridWidth() { return EnchantmentGrid.visibleWidth(slot(45)); }
    private int gridHeight() { return EnchantmentGrid.visibleHeight(slot(45)); }
    private int gridX() { return leftPos + 52 - gridWidth()*CELL/2; }
    private int gridY() { return topPos + 79 - gridHeight()*CELL/2; }

    private int hoveredCell(double mx, double my) {
        if (!ready() || book()) return -1;
        int col = (int)Math.floor((mx-gridX())/CELL), row = (int)Math.floor((my-gridY())/CELL);
        return col >= 0 && col < gridWidth() && row >= 0 && row < gridHeight() ? row*9+col : -1;
    }

    private PieceCursor placement(double mx, double my) {
        return PieceCursor.at(cursor(),mx,my,gridX(),gridY(),CELL,
                EnchantmentGrid.width(slot(45)),EnchantmentGrid.height(slot(45)));
    }

    private boolean conflict() { return chosen!=null && conflict(chosen); }

    private boolean conflict(Offer candidate) {
        if (grind || book()) return false;
        for (var existing : slot(45).getTagEnchantments().keySet())
            if (!existing.equals(candidate.key) && !RuneTiers.compatible(existing,candidate.key)) return true;
        return false;
    }

    private boolean fits(PieceCursor piece) {
        if (!piece.fits() || conflict()) return false;
        for (int bits=piece.mask(); bits!=0; bits&=bits-1) {
            int i=Integer.numberOfTrailingZeros(bits);
            var tile=slot(i%5+9*(i/5));
            if (!tile.is(Items.GRAY_STAINED_GLASS_PANE) && !tile.is(Items.LIME_STAINED_GLASS_PANE)) return false;
        }
        return true;
    }

    // Grid slots have a stride of nine; saved masks use five. Match the actual enchantment,
    // not the colour or display name (both may repeat on a modded part).
    private void selectRecovery(int cell) {
        if (shownStore != menu.request(53) || slot(cell).isEmpty() || slot(cell).is(Items.GRAY_STAINED_GLASS_PANE)) return;
        var source=slot(45);
        var layout=EnchantmentGrid.layout(source,source.getTagEnchantments());
        if (layout==null) return;
        int bit=1<<(cell%9+5*(cell/9));
        for (int i=0,n=count();i<n;i++) {
            var row=offer(i);
            if (row==null || (layout.getOrDefault(row.key,0)&bit)==0) continue;
            page=i/3;
            // A selection only refreshes the preview. Recovery has its own quoted button.
            click(RuneMenu.choiceSlot(i),0);
            return;
        }
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (grind && button==0 && menu.getCarried().isEmpty()) {
            int cell=hoveredCell(mx,my);
            if (cell>=0) {
                selectRecovery(cell);
                return true;
            }
        }
        if (!grind && menu.getCarried().isEmpty() && (button==0 || button==1)) {
            int cell=hoveredCell(mx,my);
            if (cell>=0) {
                if (!moving()) click(cell,button);
                else if (button==1) click(42,0);
                else {
                    var piece=placement(mx,my);
                    if (fits(piece)) click(piece.row()*9+piece.col(),0);
                }
                return true;
            }
        }
        return super.mouseClicked(mx,my,button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (grind && dy!=0 && count()>3 && menu.getCarried().isEmpty()
                && (isHovering(ROW_X,ROW_Y,ROW_W,88,mx,my) || isHovering(182,147,120,18,mx,my))) {
            turn(dy<0?1:-1);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    private void emptySlotHint(GuiGraphics g,int id,ItemStack hint) {
        var slot=menu.getSlot(id);
        if (!slot.isActive() || slot.hasItem()) return;
        int x=leftPos+slot.x, y=topPos+slot.y;
        g.renderItem(hint,x,y);
        g.pose().pushPose();
        g.pose().translate(0,0,160);
        g.fill(x,y,x+16,y+16,0x888b8b8b);
        g.pose().popPose();
    }

    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        g.blitSprite(Panels.PANEL,leftPos,topPos,imageWidth,imageHeight);
        for (var slot : menu.slots) if (slot.isActive())
            g.blitSprite(Panels.SLOT,leftPos+slot.x-1,topPos+slot.y-1,18,18);
        emptySlotHint(g,RuneMenu.TARGET,partHint);
        emptySlotHint(g,RuneMenu.DICTIONARY,dictionaryHint);
        emptySlotHint(g,RuneMenu.LAPIS,lapisHint);
        if (grind) g.renderItem(station,leftPos+78,topPos+11);
        Panels.inset(g,leftPos+8,topPos+35,88,88);
        if (!ready() || book()) {
            var icon=finishedBook() ? input(RuneMenu.TARGET)
                    : book() && ready() ? (slot(47).isEmpty() ? partHint : slot(47)) : station;
            g.renderItem(icon,leftPos+44,topPos+71);
        } else {
            int hovered=hoveredCell(mx,my);
            board(g,hovered,hovered>=0 && moving() && menu.getCarried().isEmpty() ? placement(mx,my) : null);
        }
    }

    private void line(GuiGraphics g, Component label, int x, int y, int width, int color) {
        Panels.label(g,font,label.getString(),x,y,width,color);
    }

    private void heading(GuiGraphics g) {
        var resources=grind ? ui("levels",inv.player.experienceLevel)
                : ui("resources",inv.player.experienceLevel,input(RuneMenu.LAPIS).getCount());
        int resourceWidth=Math.min(124,font.width(resources));
        line(g,ui(grind ? "grind" : "table"),ROW_X,9,ROW_W-resourceWidth-5,0xffffff);
        line(g,resources,ROW_X+ROW_W-resourceWidth,9,resourceWidth,GREEN);
        var target=input(RuneMenu.TARGET);
        line(g,target.isEmpty() ? ui(grind ? "applied" : "offers") : target.getHoverName(),ROW_X,22,ROW_W,GOLD);
    }

    private int cursor() {
        if (!moving()) return 0;
        int mask = 0;
        for (int y=0; y<3; y++) for (int x=0; x<3; x++)
            if (!slot(15+9*y+x).isEmpty()) mask |= 1 << (x+5*y);
        return mask;
    }

    private static void glyph(GuiGraphics g,int x,int y,int mask,int color) {
        for (int r=0; r<3; r++) for (int c=0; c<3; c++) {
            if ((mask & 1 << (c+5*r)) == 0) continue;
            int l=x+5*c, t=y+5*r;
            g.fill(l,t,l+4,t+4,0xff000000|color);
        }
    }

    static void mark(GuiGraphics g, int x, int y, int pixels, int size, int color) {
        for (int bits = pixels; bits != 0; bits &= bits - 1) {
            int i = Integer.numberOfTrailingZeros(bits);
            int left = x + (i % 5) * size, top = y + (i / 5) * size;
            g.fill(left, top, left + size, top + size, 0xff000000 | color);
        }
    }

    private static int color(ItemStack cell) {
        if (cell.is(Items.GRAY_STAINED_GLASS_PANE)) return 0xff595959;
        if (cell.is(Items.LIME_STAINED_GLASS_PANE)) return 0xff82c75f;
        if (cell.is(Items.RED_STAINED_GLASS_PANE)) return 0xffcd5544;
        if (cell.is(Items.BLUE_STAINED_GLASS_PANE)) return 0xff5387d8;
        if (cell.is(Items.YELLOW_STAINED_GLASS_PANE)) return 0xffdfb64c;
        if (cell.is(Items.MAGENTA_STAINED_GLASS_PANE)) return 0xffcf69b7;
        if (cell.is(Items.GREEN_STAINED_GLASS_PANE)) return 0xff4f9755;
        if (cell.is(Items.ORANGE_STAINED_GLASS_PANE)) return 0xffdf873d;
        if (cell.is(Items.CYAN_STAINED_GLASS_PANE)) return 0xff39a7bd;
        if (cell.is(Items.BROWN_STAINED_GLASS_PANE)) return 0xffac7250;
        return 0xff996dcc;
    }

    private void board(GuiGraphics g, int hovered, PieceCursor piece) {
        int w=gridWidth(), h=gridHeight(), left=gridX(), top=gridY();
        int mask=piece==null ? 0 : piece.mask();
        boolean fits=piece!=null && fits(piece);
        for (int r=0; r<h; r++) for (int c=0; c<w; c++) {
            int x=left+c*CELL, y=top+r*CELL;
            int index = c+9*r;
            var cell = slot(index);
            g.fill(x,y,x+16,y+16,cell.isEmpty()?0xff272727:color(cell));
            g.fill(x,y,x+16,y+1,0x55ffffff);
            g.fill(x,y,x+1,y+16,0x44ffffff);
            g.fill(x,y+15,x+16,y+16,0x66000000);
            g.fill(x+15,y,x+16,y+16,0x44000000);
            int symbol = RuneMenu.mark(cell);
            if (symbol != 0) {
                g.fill(x+2,y+2,x+14,y+14,0x99000000);
                mark(g,x+3,y+3,symbol,2,0xffffff);
            }
            if ((mask & 1 << (c+5*r)) != 0) {
                g.fill(x,y,x+16,y+16,fits ? 0x6065deed : 0x70c32010);
                g.renderOutline(x,y,16,16,fits ? 0xffa0f4ff : 0xffff9281);
            } else {
                if (grind && cell.is(Items.RED_STAINED_GLASS_PANE)) {
                    // Corner notch also distinguishes removal without relying on the red fill.
                    for (int i=0;i<5;i++) g.fill(x+10+i,y+1,x+11+i,y+6-i,0xffffe4bc);
                }
                if (piece==null && index==hovered && (!grind || !cell.isEmpty() && !cell.is(Items.GRAY_STAINED_GLASS_PANE)))
                    g.renderOutline(x,y,16,16,0xffffffff);
            }
        }
    }

    private void mini(GuiGraphics g, ItemStack item, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x,y,0);
        g.pose().scale(.625f,.625f,1);
        g.renderItem(item,0,0);
        g.pose().popPose();
    }

    private void payment(GuiGraphics g,int x,int y,Offer offer,int shape) {
        boolean free=inv.player.hasInfiniteMaterials();
        int fee=offer.fee;
        mini(g,levelsHint,x,y-1);
        line(g,ui("level_cost",fee),x+12,y,grind ? 76 : 40,free || inv.player.experienceLevel>=fee ? GREEN : RED);
        if (grind) {
            mini(g,dictionaryHint,x+97,y-1);
            line(g,ui("stock_gain"),x+109,y,47,AQUA);
        } else {
            mini(g,lapisHint,x+56,y-1);
            Panels.label(g,font,"×"+fee,x+68,y,24,free || input(RuneMenu.LAPIS).getCount()>=fee ? AQUA : RED);
            if (offer.ledgerOnly || conflict(offer)) {
                mini(g,dictionaryHint,x+94,y-1);
                line(g,ui("only"),x+106,y,49,GOLD);
            } else if (!book()) {
                int cells=Integer.bitCount(shape);
                Panels.pips(g,x+96,y+2,35,6,cells,5,0xff91ecff);
                Panels.label(g,font,Integer.toString(cells),x+135,y,15,Panels.MUTED);
            } else mini(g,input(RuneMenu.TARGET),x+135,y-1);
        }
    }

    private void row(GuiGraphics g, int row, Offer offer, boolean active) {
        int x=ROW_X, y=ROW_Y+ROW_STEP*row;
        if (active) {
            g.fill(x+2,y+2,x+ROW_W-2,y+26,0x902a2414);
            g.renderOutline(x,y,ROW_W,28,0xffffdf83);
        }
        int shape=active && moving() ? cursor() : RuneMenu.shownGlyph(choice(page*3+row));
        glyph(g,x+6,y+7,shape,active ? GOLD : AQUA);
        mark(g,x+23,y+9,RuneMark.forId(offer.key.getRegisteredName()),2,0xffffff);
        var tier = RuneTiers.label(offer.key);
        int tierWidth = Math.min(52,font.width(tier))+6;
        line(g,tier,x+38,y+4,tierWidth-6,RuneTooltip.color(RuneTiers.tier(offer.key)));
        Panels.label(g,font,RuneTooltip.shortName(offer.key)+" "+offer.level,x+38+tierWidth,y+4,
                ROW_W-43-tierWidth,active ? GOLD : 0xffffff);
        payment(g,x+38,y+16,offer,shape);
    }

    private void actions(int count) {
        // Bind every action to the rendered preview, including the selected page on the grinder.
        shownConfirm=menu.request(grind ? 53 : saving() ? 49 : 51);
        shownStore=menu.request(53);
        boolean enabled=ready() && menu.getCarried().isEmpty() && shownStore>=0;
        boolean paid=enabled && chosen!=null && affordable(chosen);
        for (int r=0;r<rows.length;r++) {
            rows[r].visible=page*3+r<count;
            rows[r].active=enabled && rows[r].visible;
        }
        if (grind) {
            prev.visible=next.visible=count>3;
            prev.active=enabled && page>0;
            next.active=enabled && page*3+3<count;
            confirm.active=paid && !slot(47).isEmpty();
        } else {
            rotate.active=enabled && moving();
            cancel.active=enabled && (chosen!=null || moving());
            store.active=paid;
            confirm.setMessage(saving() ? text("save") : ui("apply"));
            confirm.active=enabled && (saving() || paid && slot(51).is(Items.LIME_DYE) && !slot(47).isEmpty());
        }
    }

    private Component hint() {
        if (finishedBook()) return text("confirm_take");
        if (!ledger()) return ui("decode");
        if (!hasTarget()) return ui("dictionary");
        if (!ready()) return text("invalid_ledger");
        if (chosen!=null && chosen.ledgerOnly) return ui("ledger_only");
        if (conflict()) return ui("conflict_store");
        if (chosen!=null && !affordable(chosen)) return ui(grind ? "need_levels" : "need_payment");
        if (grind) {
            if (chosen==null) return count()==0 ? text("no_runes") : ui("select");
            return slot(47).isEmpty() ? text("invalid") : ui("recovering",chosen.name());
        }
        if (book() && chosen==null) return ui("book");
        if (moving() && (chosen==null || !placed())) return ui("move");
        if (chosen!=null && slot(47).isEmpty()) return text("invalid");
        if (chosen!=null) {
            var data=book() ? DataComponents.STORED_ENCHANTMENTS : DataComponents.ENCHANTMENTS;
            int level=slot(47).getOrDefault(data,ItemEnchantments.EMPTY).getLevel(chosen.key);
            return ui("preview",level>10 ? chosen.key.value().description().copy().append(" "+level)
                    : Enchantment.getFullname(chosen.key,level));
        }
        return saving() ? ui("arrange") : ui("choose");
    }

    private boolean placed() {
        int h=gridHeight(), w=gridWidth();
        for (int y=0;y<h;y++) for (int x=0;x<w;x++)
            if (slot(x+9*y).is(Items.LIME_STAINED_GLASS_PANE)) return true;
        return false;
    }

    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        heading(g);
        for (int r=0;r<rows.length;r++) if (rows[r].visible) {
            int index=page*3+r;
            var offer=offer(index);
            if (offer!=null) row(g,r,offer,index==pick);
        }
        if (!rows[0].visible) {
            Panels.inset(g,ROW_X,35,ROW_W,88);
            var empty=finishedBook() ? input(RuneMenu.TARGET).getHoverName()
                    : !hasTarget() ? ui(grind ? "part" : "target")
                    : !ready() ? ui("dictionary") : ui("empty");
            var message=font.split(empty,ROW_W-12);
            for (int i=0;i<message.size();i++) {
                var line=message.get(i);
                g.drawString(font,line,ROW_X+(ROW_W-font.width(line))/2,79-message.size()*5+10*i,0xffffff);
            }
        }
        if (grind) {
            if (prev.visible) Panels.centered(g,font,(page+1)+" / "+Math.ceilDiv(count(),3),242,152,70,0xffffff);
            else Panels.centered(g,font,ui("applied").getString(),242,152,120,0xffffff);
            if (chosen!=null) Panels.centered(g,font,ui("removed").getString(),242,172,120,RED);
        }
        int color=chosen!=null && (!affordable(chosen) || conflict()) ? RED : AQUA;
        var hint=hint();
        var lines=font.split(hint,294);
        shelfVisible=false;
        if (lines.size()==2) {
            for (int i=0;i<2;i++) {
                var line=lines.get(i);
                g.drawString(font,line,(imageWidth-font.width(line))/2,126+i*10,color);
            }
        } else {
            Panels.centered(g,font,hint.getString(),156,126,294,color);
            line(g,playerInventoryTitle,10,138,100,0xffffff);
            if (ready() && !book()) line(g,ui("grid",EnchantmentGrid.width(slot(45)),EnchantmentGrid.height(slot(45))),
                    113,138,81,Panels.MUTED);
            if (ready() && !grind && !slot(46).isEmpty()) {
                int power=RuneMenu.shownPower(slot(46));
                if (power<0) Panels.centered(g,font,slot(46).getHoverName().getString(),249,138,106,Panels.MUTED);
                else {
                    shelfVisible=true;
                    mini(g,slot(46),194,136);
                    Panels.pips(g,206,139,60,6,power,15,power>=RuneTiers.ADVANCED_POWER?0xff91ecff:0xffffdf83);
                    Panels.centered(g,font,power+"/15",285,138,36,Panels.MUTED);
                }
            }
        }
    }

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        int count=count();
        page=Math.min(page,Math.max(0,(count-1)/3));
        pick=-1;
        for (int i=0;i<count;i++) if (choice(i).is(Items.ENCHANTED_BOOK)) pick=i;
        chosen=pick<0 || pick/3!=page ? null : offer(pick);
        actions(count);
        super.render(g,mx,my,partial);
        if (!menu.getCarried().isEmpty()) return;
        if (hoveredSlot!=null) {
            if (hoveredSlot.hasItem()) renderTooltip(g,mx,my);
            else if (hoveredSlot.index==RuneMenu.TARGET) g.renderTooltip(font,ui(grind ? "part" : "target"),mx,my);
            else if (hoveredSlot.index==RuneMenu.DICTIONARY) g.renderTooltip(font,ui("dictionary"),mx,my);
            else if (hoveredSlot.index==RuneMenu.LAPIS) g.renderTooltip(font,lapisHint.getHoverName(),mx,my);
            return;
        }
        if (shelfVisible && isHovering(194,136,109,11,mx,my))
            g.renderTooltip(font,font.split(slot(46).getHoverName().copy().append("\n")
                    .append(ui("threshold",RuneTiers.ADVANCED_POWER)),width-32),mx,my);
        else if (finishedBook() && isHovering(44,71,16,16,mx,my))
            g.renderTooltip(font,input(RuneMenu.TARGET),mx,my);
        else if (book() && ready() && isHovering(44,71,16,16,mx,my) && !slot(47).isEmpty())
            g.renderTooltip(font,slot(47),mx,my);
        else if (isHovering(ROW_X,20,ROW_W,12,mx,my) && !input(RuneMenu.TARGET).isEmpty())
            g.renderTooltip(font,input(RuneMenu.TARGET),mx,my);
        else if (!grind && chosen!=null && store.isHovered()) {
            int before=Ledger.read(input(RuneMenu.DICTIONARY))
                    .getInt(chosen.key.getRegisteredName()+"#"+chosen.level);
            var message=before==Integer.MAX_VALUE ? text("invalid_ledger")
                    : ui("store_preview",chosen.name(),before,before+1);
            g.renderTooltip(font,font.split(message,width-32),mx,my);
        }
        else if (confirm.isHovered() && chosen!=null && !slot(47).isEmpty())
            g.renderTooltip(font,slot(47),mx,my);
        else {
            int hovered=hoveredCell(mx,my);
            if (hovered>=0 && !moving() && !slot(hovered).isEmpty() && !slot(hovered).is(Items.GRAY_STAINED_GLASS_PANE))
                g.renderTooltip(font,font.split(grind ? slot(hovered).getHoverName().copy().append("\n")
                        .append(ui("select_piece")) : slot(hovered).getHoverName(),width-32),mx,my);
            else for (int r=0;r<rows.length;r++) if (rows[r].visible && rows[r].isHovered()) {
                var entry=offer(page*3+r);
                if (entry!=null) {
                    var shape=EnchantmentGrid.existing(entry.key,RuneMenu.shownGlyph(choice(page*3+r)));
                    var detail=entry.name().copy().append("\n").append(RuneTooltip.detail(entry.key,shape))
                            .append("\n").append(ui(grind ? "price" : entry.ledgerOnly ? "ledger_price" : "fee",entry.fee));
                    g.renderTooltip(font,font.split(detail,Math.min(208,width-32)),mx,my);
                }
            }
        }
    }
}
