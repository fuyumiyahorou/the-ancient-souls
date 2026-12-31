package dev.theancientsouls.enchant;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.clienthud.Panels;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

import static dev.theancientsouls.enchant.Enchanting.text;

/** Keep the name, inventory and result in the native anvil. The side panel edits only the preview. */
public final class BookOverlay {
    private static final int CELL = 11;
    private static final int[] COLORS = {0x537fc1,0xc278b7,0xb88b44,0x438d83,0x87609b,0x639548,0x7579ab,0xbd674d};
    private final AnvilMenu menu;
    private final Font font;
    private final int x,y;
    private final Button next, turn, board;
    private BookPlan plan;
    private ItemStack seen = ItemStack.EMPTY;
    private int selected, turns, width, height, gx, gy, usableWidth, usableHeight;
    private Map<Holder<Enchantment>,Integer> saved = Map.of();
    private final Map<Holder<Enchantment>,Integer> shades = new java.util.HashMap<>();
    private List<Component> details = List.of();

    public BookOverlay(AnvilMenu menu, Font font, int left, int top) {
        this.menu=menu;
        this.font=font;
        x=left;
        y=top;
        next=Button.builder(Component.empty(),b->{
            selected=(selected+1)%plan.movable().size();
            turns=0;
        }).bounds(x-64,y+90,56,18).tooltip(Tooltip.create(text("forge_switch"))).build();
        turn=Button.builder(text("forge_rotate"),b->rotate()).bounds(x-64,y+70,56,18)
                .tooltip(Tooltip.create(text("forge_help"))).build();
        board=new Button(x-64,y+10,55,55,text("forge_grid"),b->rotate(),supplier->supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partialTick) {}
            @Override public boolean mouseClicked(double mx,double my,int button) {
                if (!active || !visible || !isMouseOver(mx,my) || button<0 || button>1) return false;
                if (button==1) rotate();
                else place(mx,my);
                return true;
            }
        };
        board.visible=turn.visible=next.visible=false;
    }

    public List<Button> widgets() { return List.of(board,turn,next); }

    private void rotate() { turns=(turns+1)%4; }

    private boolean ready() {
        return plan!=null && (plan.issue()!=null || menu.getCost()==plan.cost() && menu.getSlot(2).hasItem());
    }

    private boolean editable() {
        return ready() && plan.issue()==null && !plan.movable().isEmpty() && saved.containsKey(key());
    }

    private Holder<Enchantment> key() { return plan.movable().get(selected); }

    private int cell(double mx,double my) {
        if (mx<gx || my<gy || mx>=gx+width*CELL || my>=gy+height*CELL) return -1;
        return (int)(mx-gx)/CELL + 5*((int)(my-gy)/CELL);
    }

    private int shape() {
        return EnchantmentGrid.mask(EnchantmentGrid.existing(key(),saved.get(key())),turns,0,0,3,3);
    }

    private PieceCursor cursor(int shape,double mx,double my) {
        return PieceCursor.at(shape,mx,my,gx,gy,CELL,usableWidth,usableHeight);
    }

    private boolean fits(PieceCursor cursor) {
        if (!cursor.fits()) return false;
        for (var tile:saved.entrySet())
            if (!tile.getKey().equals(key()) && (tile.getValue()&cursor.mask())!=0) return false;
        return true;
    }

    private void place(double mx,double my) {
        var client=Minecraft.getInstance();
        if (!editable() || !menu.getCarried().isEmpty() || client.gameMode==null
                || client.player==null || client.player.containerMenu!=menu
                || !ItemStack.matches(seen,menu.getSlot(2).getItem())
                || !plan.matches(menu.getSlot(0).getItem(),menu.getSlot(1).getItem(),Rules.client())) return;
        if (cell(mx,my)<0) return;
        var cursor=cursor(shape(),mx,my);
        if (!fits(cursor)) return;
        int cell=cursor.col()+5*cursor.row();
        int version=((BookPlan.Access)menu).ancient$version();
        client.gameMode.handleInventoryButtonClick(menu.containerId,BookPlan.request(version,selected,turns,cell));
    }

    private Component change(BookPlan.Change row) {
        return RuneTiers.label(row.key()).copy().append(" · "+RuneTooltip.shortName(row.key()))
                .append("  "+(row.before()==0 ? "+" : row.before()+" → ")+row.after());
    }

    private void update() {
        var part=menu.getSlot(0).getItem();
        var book=menu.getSlot(1).getItem();
        board.visible=turn.visible=next.visible=false;
        if (!BookPlan.accepts(part,book)) {
            plan=null;
            seen=ItemStack.EMPTY;
            saved=Map.of();
            return;
        }
        Rules rules=Rules.client();
        if (plan==null || !plan.matches(part,book,rules)) {
            var cached=((BookPlan.Access)menu).ancient$book();
            plan=cached!=null && cached.matches(part,book,rules) ? cached : new BookPlan(part,book,rules);
            selected=turns=0;
            seen=ItemStack.EMPTY;
            width=EnchantmentGrid.visibleWidth(part);
            usableWidth=EnchantmentGrid.width(part);
            height=EnchantmentGrid.visibleHeight(part);
            usableHeight=EnchantmentGrid.height(part);
            gx=x-36-width*CELL/2;
            gy=y+37-height*CELL/2;
            board.setRectangle(width*CELL,height*CELL,gx,gy);
            var lines=new ArrayList<Component>();
            if (plan.issue()!=null) lines.add(plan.issue());
            else {
                for (var row : plan.changes()) {
                    var line = change(row).copy();
                    if (plan.changes().size() > 1) line.append(text("recover_cost",row.fee()));
                    lines.add(line);
                }
                lines.add(text(plan.capped() ? "forge_capped" : "forge_cost",plan.cost()));
                if (plan.repacked()) lines.add(text("forge_repacked"));
            }
            details=lines;
            saved=Map.of();
        }
        if (!ready() || !plan.grid()) return;
        var current=plan.issue()!=null ? part : menu.getSlot(2).getItem();
        if (!ItemStack.matches(seen,current)) {
            seen=current.copy();
            var layout=current.isEmpty()? null : EnchantmentGrid.layout(current,current.getTagEnchantments());
            saved=layout==null ? Map.of() : layout;
            shades.clear();
            saved.keySet().stream().sorted(java.util.Comparator.comparing(k->k.getRegisteredName()))
                    .forEach(k->shades.put(k,COLORS[shades.size()%COLORS.length]));
        }
        board.visible=turn.visible=editable();
        next.visible=editable() && plan.movable().size()>1;
        if (next.visible) next.setMessage(Component.literal((selected+1)+"/"+plan.movable().size()+" >"));
        board.active=turn.active=next.active=menu.getCarried().isEmpty();
    }

    public boolean contains(double mx,double my) {
        return plan!=null && (mx>=x && mx<x+176 && my>=y-35 && my<y
                || plan.grid() && mx>=x-70 && mx<x && my>=y && my<y+(next.visible?114:turn.visible?94:74));
    }

    public void draw(GuiGraphics g,int mx,int my) {
        update();
        if (!ready()) return;
        g.blitSprite(Panels.PANEL,x,y-35,176,33);
        var error=plan.issue();
        Component heading,sub;
        if (error!=null) {
            heading=error;
            sub=text("forge_kept");
        } else {
            heading=change(plan.changes().getFirst());
            if (editable()) {
                heading=RuneTiers.label(key()).copy().append(" · "+RuneTooltip.shortName(key())+" "
                        +seen.getTagEnchantments().getLevel(key()));
                for (var change:plan.changes()) if (change.key().equals(key())) heading=change(change);
            }
            sub=editable() ? text(plan.repacked() ? "forge_repacked" : "forge_place")
                    : plan.grid() ? text("forge_same") : text("forge_book",plan.changes().size());
        }
        Panels.label(g,font,heading.getString(),x+8,y-30,133,error==null?Panels.GOLD:Panels.RED);
        Panels.label(g,font,sub.getString(),x+8,y-19,133,Panels.MUTED);
        var player=Minecraft.getInstance().player;
        if (error==null && player!=null && plan.cost()>0) {
            double covered=player.hasInfiniteMaterials()?1:(double)player.experienceLevel/plan.cost();
            Panels.meter(g,x+8,y-9,133,3,covered,covered>=1 ? 0xff97df75 : 0xffff9c83);
        }
        int icon=editable()?shape():0;
        if (error==null && !editable()) {
            var first=plan.changes().getFirst().key();
            icon=EnchantmentGrid.previewMask(first,saved.getOrDefault(first,0));
        }
        if (icon!=0) {
            var key=editable() ? key() : plan.changes().getFirst().key();
            int tint=0xff000000|RuneTooltip.color(RuneTiers.tier(key));
            for (int i=0;i<15;i++) if ((icon & (1<<i))!=0)
                g.fill(x+147+i%5*6,y-27+i/5*6,x+152+i%5*6,y-22+i/5*6,tint);
            RuneScreen.mark(g,x+165,y-30,RuneMark.forId(key.getRegisteredName()),1,tint);
        } else {
            g.renderItem(menu.getSlot(1).getItem(),x+148,y-27);
        }
        if (!plan.grid()) return;
        g.blitSprite(Panels.PANEL,x-70,y,68,next.visible?114:turn.visible?94:74);
        Panels.inset(g,gx-2,gy-2,width*CELL+3,height*CELL+3);
        int hovered=cell(mx,my);
        var cursor=hovered>=0 && board.active && icon!=0 ? cursor(icon,mx,my) : null;
        int candidate=cursor==null ? 0 : cursor.mask();
        boolean fit=cursor!=null && fits(cursor);
        for (int row=0;row<height;row++) for (int col=0;col<width;col++) {
            int bit=1<<(row*5+col);
            int px=gx+col*CELL, py=gy+row*CELL;
            int shade=col>=usableWidth || row>=usableHeight ? 0x222222 : 0x505050;
            int symbol=0;
            for (var tile:saved.entrySet()) if ((tile.getValue()&bit)!=0) {
                shade=editable() && key().equals(tile.getKey())?0x4dc3cd:shades.get(tile.getKey());
                if (Integer.lowestOneBit(tile.getValue()) == bit) symbol=RuneMark.forId(tile.getKey().getRegisteredName());
                break;
            }
            g.fill(px,py,px+10,py+10,0xff000000|shade);
            g.hLine(px,px+9,py,0x50ffffff);
            g.vLine(px,py,py+10,0x30ffffff);
            if (symbol != 0) {
                g.fill(px+1,py+1,px+8,py+8,0x99000000);
                RuneScreen.mark(g,px+2,py+2,symbol,1,0xffffff);
            }
            if ((bit&candidate)!=0) g.renderOutline(px,py,10,10,fit?0xffaaffaa:0xffff7777);
            else if (hovered==row*5+col && cursor!=null && !fit) g.renderOutline(px,py,10,10,0xffff7777);
        }
    }

    public void tooltip(GuiGraphics g,int mx,int my) {
        if (!ready() || !menu.getCarried().isEmpty()) return;
        if (my<y && contains(mx,my)) {
            var lines=new ArrayList<net.minecraft.util.FormattedCharSequence>();
            for (var line:details) lines.addAll(font.split(line,Math.min(212,2*x+132)));
            var player=Minecraft.getInstance().player;
            if (plan.issue()==null && player!=null && !player.hasInfiniteMaterials())
                lines.add(text("ui.xp_held",player.experienceLevel,plan.cost()).getVisualOrderText());
            // Very large merged books may exceed the screen. Move across the header to page.
            int capacity=Math.max(1,(g.guiHeight()-36)/(font.lineHeight+1));
            if (lines.size()<=capacity) g.renderTooltip(font,lines,mx,my);
            else {
                int pages=Math.ceilDiv(lines.size(),capacity);
                int page=(mx-x)*pages/176, start=page*capacity;
                var visible=new ArrayList<>(lines.subList(start,Math.min(lines.size(),start+capacity)));
                visible.add(Component.literal("← "+(page+1)+" / "+pages+" →").getVisualOrderText());
                g.renderTooltip(font,visible,mx,my);
            }
        } else if (plan.grid() && !editable()) {
            int cell=cell(mx,my);
            if (cell<0) return;
            for (var slot:saved.entrySet()) if ((slot.getValue()&(1<<cell))!=0)
                g.renderTooltip(font,font.split(slot.getKey().value().description().copy().append("\n")
                    .append(RuneTooltip.detail(slot.getKey(),EnchantmentGrid.existing(slot.getKey(),slot.getValue()))),204),mx,my);
        }
    }
}
