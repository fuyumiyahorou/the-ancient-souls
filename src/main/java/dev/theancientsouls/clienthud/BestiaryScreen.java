package dev.theancientsouls.clienthud;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.bestiary.Bestiary.Entry;
import dev.theancientsouls.bestiary.BestiarySync;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.clienthud.Panels.*;

/** Read-only journal. Only the initial, owner-scoped snapshot request goes to the server. */
public final class BestiaryScreen extends Screen {
    private static final String[][] OPTIONS={
        {"all","known","unknown"},
        {"worlds","overworld","nether","end","abyss"},
        {"tiers","wild","elite","boss","myth"},
        {"affinities","illager","curse","mythic","nature","ender","gold","aquatic"}
    };
    private static final String[] FORMS={"normal","elite","flame","champion","boss","subtype"};
    private static final String[] STAGES={"–","I","II","III","IV","V","VI"};
    private static final int ROW=20, LIST_Y=84;
    private final Screen parent;
    private final LocalPlayer owner;
    private final Button[] filters=new Button[4];
    private final int[] indices=new int[4];
    private final List<Entry> matches=new ArrayList<>();
    private final List<FormattedCharSequence> notes=new ArrayList<>();
    private List<ItemStack> drops=List.of();
    private EditBox search;
    private int left,top,w,h,split,listW,cardW,rows,bodyY,lines,dropSlots;
    private Button prev,next,back,forward;
    private int listPage,page,pages=1,discovered;
    private boolean dragging,requested;
    private long revision=-1;
    private Entry current;
    private BestiaryPreview preview;
    private Component tooltip;

    static Component tr(String key,Object... values) {
        return Component.translatable("bestiary.the_ancient_souls."+key,values);
    }

    public BestiaryScreen(Screen parent) {
        super(tr("title"));
        this.parent=parent;
        owner=Minecraft.getInstance().player;
    }

    public String selectedId() { return revealed()?current.id():""; }
    public int unlocked() { return discovered; }
    public int results() { return matches.size(); }
    public int detailPages() { return pages; }
    public boolean previewReady() { return preview!=null && preview.ready(); }
    public ScreenRectangle previewBox() { return new ScreenRectangle(split,top+44,cardW-66,bodyY-top-48); }
    public ScreenRectangle modelBounds() { return previewReady()?preview.occupied():ScreenRectangle.empty(); }
    public EditBox searchBox() { return search; }
    public Button filter(int column) { return filters[column]; }
    public boolean select(String id) {
        for (int i=0;i<matches.size();i++) {
            var e=matches.get(i);
            if (known(e) && e.id().equals(id)) {
                listPage=i/rows;
                choose(e);
                return true;
            }
        }
        return false;
    }

    @Override protected void init() {
        w=Math.min(width-8,482); h=Math.min(height-8,336);
        left=(width-w)/2; top=(height-h)/2;
        listW=Math.min(174,w*39/100);
        split=left+listW+13; cardW=left+w-8-split;
        rows=Math.max(1,(h-LIST_Y-26)/ROW);
        bodyY=top+128+(h-232)/2;
        lines=Math.max(1,(top+h-54-bodyY)/10);
        dropSlots=Math.max(1,(cardW-40)/18);
        var query=search==null?"":search.getValue();
        search=addRenderableWidget(new EditBox(font,left+9,top+27,listW-21,15,tr("search")));
        search.setMaxLength(64);
        search.setHint(tr("search").copy().withStyle(ChatFormatting.GRAY));
        search.setValue(query);
        search.setResponder(s->refresh(true));
        var reset=addRenderableWidget(new ReadingButton(left+listW-8,top+26,16,17,Component.literal("×"),b->{
            java.util.Arrays.fill(indices,0);
            search.setValue("");
            refresh(true);
        }));
        reset.setTooltip(Tooltip.create(tr("reset")));
        for (int i=0;i<4;i++) {
            int column=i;
            filters[i]=addRenderableWidget(new ReadingButton(left+8+i%2*(listW/2+1),top+45+i/2*19,
                    listW/2-1,17,Component.empty(),b->{
                indices[column]=Math.floorMod(indices[column]+(hasShiftDown()?-1:1),OPTIONS[column].length);
                refresh(true);
            }));
            filters[i].setTooltip(Tooltip.create(tr("filterHint")));
        }
        prev=arrow(left+8,-1,true); next=arrow(left+listW-11,1,true);
        back=arrow(left+w-63,-1,false); forward=arrow(left+w-24,1,false);
        addRenderableWidget(new ReadingButton(left+8,top+5,41,17,
                parent==null?CommonComponents.GUI_DONE:CommonComponents.GUI_BACK,b->onClose()));
        if (!requested) {
            requested=true;
            BestiarySync.request();
        }
        int oldPage=page;
        var oldEntry=current;
        refresh(false);
        if (current==oldEntry) { page=Math.min(oldPage,pages-1); navigation(); }
    }

    // Opening with the keyboard must not focus the search box and swallow a second K.
    @Override protected void setInitialFocus() {}

    private Button arrow(int x,int amount,boolean list) {
        return addRenderableWidget(new ReadingButton(x,top+h-24,list?19:16,17,
                Component.literal(amount<0?"<":">"),b->turn(amount,list)));
    }

    private void turn(int amount,boolean list) {
        if (list) {
            listPage=Math.clamp(listPage+amount,0,listPages()-1);
            if (!matches.isEmpty()) choose(matches.get(listPage*rows));
        } else {
            page=Math.clamp(page+amount,0,pages-1);
            navigation();
        }
    }

    private int listPages() { return Math.max(1,(matches.size()+rows-1)/rows); }

    private void navigation() {
        prev.active=listPage>0;
        next.active=listPage+1<listPages();
        back.visible=forward.visible=pages>1;
        back.active=page>0;
        forward.active=page+1<pages;
    }

    private static boolean known(Entry e) { return BestiarySync.kills(e.id())>0; }
    private boolean revealed() { return current!=null && known(current); }

    private boolean accepts(Entry e,String term) {
        boolean seen=known(e);
        if (indices[0]==1 && !seen || indices[0]==2 && seen) return false;
        if (indices[1]!=0 && !OPTIONS[1][indices[1]].equals(e.dimension())) return false;
        if (indices[2]!=0 && !OPTIONS[2][indices[2]].equals(e.tier())) return false;
        // Do not turn the search engine into an oracle for names, locations or hidden weaknesses.
        if (!seen) return term.isEmpty() && indices[3]==0;
        if (indices[3]!=0 && !e.affinities().contains(Affinity.values()[indices[3]-1])) return false;
        if (term.isEmpty() || e.search().toLowerCase(Locale.ROOT).contains(term)
                || e.name().getString().toLowerCase(Locale.ROOT).contains(term)
                || e.habitat().getString().toLowerCase(Locale.ROOT).contains(term)) return true;
        for (var a:e.affinities()) if (affinity(a).getString().toLowerCase(Locale.ROOT).contains(term)) return true;
        return false;
    }

    private static Component affinity(Affinity a) { return tr(OPTIONS[3][a.ordinal()+1]); }

    private long total() {
        if (!BestiarySync.ready()) return -1;
        long sum=0;
        for (var e:Bestiary.entries()) sum+=BestiarySync.kills(e.id());
        return sum;
    }

    private void refresh(boolean reset) {
        revision=total();
        discovered=0;
        matches.clear();
        for (int i=0;i<4;i++) filters[i].setMessage(tr(OPTIONS[i][indices[i]]));
        String term=search.getValue().strip().toLowerCase(Locale.ROOT);
        if (revision>=0) for (var e:Bestiary.entries()) {
            if (known(e)) discovered++;
            if (accepts(e,term)) matches.add(e);
        }
        if (reset || current==null || !matches.contains(current)) {
            listPage=0;
            choose(matches.isEmpty()?null:matches.getFirst());
        } else {
            listPage=matches.indexOf(current)/rows;
            if (revealed() && preview!=null) {
                describe();
                navigation();
            } else choose(current);
        }
    }

    private void choose(Entry entry) {
        if (entry!=current || !revealed()) preview=null;
        current=entry;
        dragging=false;
        page=0;
        describe();
        navigation();
    }

    private void describe() {
        notes.clear(); drops=List.of();
        if (revealed()) {
            addText("region",current.habitat());
            addText("strategy",current.counter());
            addText("trait",current.traits());
            drops=current.drops();
        }
        pages=Math.max(1,Math.max((notes.size()+lines-1)/lines,(drops.size()+dropSlots-1)/dropSlots));
        page=Math.min(page,pages-1);
    }

    private void addText(String label,Component value) {
        if (!value.getString().isBlank())
            notes.addAll(font.split(tr(label).copy().withStyle(ChatFormatting.GOLD)
                    .append(Component.literal(" ").append(value).withStyle(ChatFormatting.WHITE)),cardW-3));
    }

    @Override public void tick() {
        if (minecraft.player!=owner || owner==null || owner.isRemoved() || !owner.isAlive()
                || owner.isSpectator() || minecraft.level!=owner.level()) {
            minecraft.setScreen(null);
        } else if (total()!=revision) refresh(false);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(owner==minecraft.player?parent:null); }
    @Override public void removed() {
        preview=null;
        dragging=false;
        super.removed();
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (search.isFocused() && key==GLFW.GLFW_KEY_ESCAPE) { clearFocus(); return true; }
        if (key==GLFW.GLFW_KEY_ESCAPE || (!search.isFocused() && ClientKeys.BESTIARY.matches(key,scan))) {
            onClose(); return true;
        }
        if (search.isFocused() && (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER)) {
            clearFocus(); return true;
        }
        if (search.isFocused()) return super.keyPressed(key,scan,mods);
        if (!matches.isEmpty() && (key==GLFW.GLFW_KEY_UP || key==GLFW.GLFW_KEY_DOWN)) {
            int i=Math.clamp(matches.indexOf(current)+(key==GLFW.GLFW_KEY_UP?-1:1),0,matches.size()-1);
            listPage=i/rows;
            choose(matches.get(i));
            clearFocus();
            return true;
        }
        if (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(key==GLFW.GLFW_KEY_PAGE_UP?-1:1,!hasShiftDown());
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (dy!=0 && mx>=left && mx<left+w && my>=top && my<top+h) {
            turn(dy>0?-1:1,mx<split);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (button>=2 && ClientKeys.BESTIARY.matchesMouse(button)) {
            if (search.isFocused()) clearFocus(); else onClose();
            return true;
        }
        if (!search.isMouseOver(mx,my)) clearFocus();
        if (button==0) {
            if (revealed() && preview!=null && inside(previewBox(),mx,my)) {
                dragging=true;
                return true;
            }
            if (mx>=left+8 && mx<left+8+listW && my>=top+LIST_Y && my<top+LIST_Y+rows*ROW) {
                int index=listPage*rows+(int)(my-top-LIST_Y)/ROW;
                if (index<matches.size()) choose(matches.get(index));
                return true;
            }
        }
        return super.mouseClicked(mx,my,button);
    }

    private static boolean inside(ScreenRectangle r,double x,double y) {
        return x>=r.left() && x<r.right() && y>=r.top() && y<r.bottom();
    }

    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy) {
        if (dragging && button==0 && preview!=null) { preview.turn(dx,dy); return true; }
        return super.mouseDragged(mx,my,button,dx,dy);
    }

    @Override public boolean mouseReleased(double mx,double my,int button) {
        dragging=false;
        return super.mouseReleased(mx,my,button);
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        super.renderBackground(g,mx,my,tick);
        g.blitSprite(PANEL,left,top,w,h);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        tooltip=null;
        // The advancement toast covers the right side at minimum GUI size.
        HudIcons.draw(g,"bestiary",left+53,top+6,16);
        String caption=tr("open",ClientKeys.bestiary()).getString();
        int available=listW-63;
        label(g,font,font.width(caption)<=available?caption:title.getString(),left+71,top+10,available,GOLD);
        if (mx>=left+52 && mx<split && my>=top+5 && my<top+22) tooltip=tr("help",ClientKeys.bestiary());
        int tw=cardW;
        label(g,font,(revision<0?tr("loading"):tr("progress",discovered,Bestiary.entries().size())).getString(),
                split,top+7,tw,AQUA);
        meter(g,split,top+18,tw,4,discovered/(double)Math.max(1,Bestiary.entries().size()),0x50d5b6);
        g.fill(split-3,top+25,split-2,top+h-7,0xff636363);
        directory(g,mx,my);
        if (current==null) centered(g,font,tr(revision<0?"loading":"empty").getString(),split+cardW/2,top+h/2,cardW,MUTED);
        else if (revealed()) details(g,mx,my);
        else unknown(g);
        if (tooltip!=null) g.renderTooltip(font,font.split(tooltip,Math.min(width-42,163)),mx,my);
    }

    public String stageLabel() {
        if (!revealed()) return "";
        return current.dimension().equals("abyss") ? tr("seals").getString()
                : tr("stage",STAGES[Math.clamp(current.stage(),0,6)]).getString();
    }

    // Keep at most four digits in the badge. Never round up to an unearned milestone.
    private String compact(int kills) {
        if (kills<10_000) return Integer.toString(kills);
        boolean chinese=minecraft.getLanguageManager().getSelected().equals("zh_cn");
        int unit=chinese ? (kills>=100_000_000?100_000_000:10_000)
                : kills>=1_000_000_000?1_000_000_000:kills>=1_000_000?1_000_000:1_000;
        int whole=kills/unit, tenth=(kills%unit)/(unit/10);
        String value=whole<100 && tenth>0?whole+"."+tenth:Integer.toString(whole);
        return value+tr("unit."+unit).getString();
    }

    private Component exactCount(Entry e,int kills) { return tr("count",e.name(),kills); }

    public record KillDisplay(String badge,String caption,Component hint,int iconSize,int captionWidth) {}

    public KillDisplay selectedKills() {
        if (!revealed()) return null;
        int kills=BestiarySync.kills(current.id());
        String count=compact(kills);
        String caption=tr("kills",count).getString();
        int badges=Integer.bitCount(BestiarySync.variants(current.id())&63);
        int available=cardW-(pages>1?59:0)-2;
        int size=badges==0?16:Math.clamp((available-font.width(caption))/badges,8,16);
        int width=available-badges*size;
        if (font.width(caption)>width) caption=count;
        return new KillDisplay(count,caption,exactCount(current,kills),size,width);
    }

    private void directory(GuiGraphics g,int mx,int my) {
        int x=left+8;
        inset(g,x,top+LIST_Y-1,listW,rows*ROW+1);
        for (int row=0;row<rows;row++) {
            int index=rows*listPage+row;
            if (index>=matches.size()) break;
            var e=matches.get(index);
            int y=top+LIST_Y+row*ROW;
            boolean selected=current==e;
            boolean hot=mx>=x && mx<x+listW && my>=y && my<y+ROW;
            if (selected || hot || row%2==0)
                g.fill(x,y,x+listW,y+ROW-1,selected?0xff4b3f29:hot?0xff45474b:0xff2e2e2e);
            if (selected || hot) g.renderOutline(x,y,listW,ROW-1,hot?0xffffffff:0xffffdc85);
            int kills=BestiarySync.kills(e.id());
            String icon=kills==0?"unknown_mob":switch(e.tier()) {
                case "boss" -> "form_boss";
                case "elite" -> "form_elite";
                case "myth" -> "aff_myth";
                default -> "form_normal";
            };
            HudIcons.draw(g,icon,x+2,y+2,15);
            String caption=kills==0?"???":e.name().getString();
            String count=kills==0?"":compact(kills);
            int cap=font.width(count)+5;
            label(g,font,caption,x+19,y+6,listW-24-cap,selected?GOLD:kills==0?MUTED:0xffffff);
            if (kills>0) {
                g.fill(x+listW-cap-3,y+4,x+listW-3,y+15,0xff141815);
                centered(g,font,count,x+listW-cap/2-3,y+6,cap-3,GREEN);
            }
            if (hot) tooltip=kills>0?exactCount(e,kills):tr("hint",tr(e.tier()),tr(e.dimension()));
        }
        centered(g,font,(listPage+1)+" / "+listPages(),x+listW/2,top+h-19,listW-43,MUTED);
    }

    private void unknown(GuiGraphics g) {
        int mid=split+cardW/2,y=top+h/2;
        inset(g,split,top+27,cardW,h-35);
        HudIcons.draw(g,"unknown_mob",mid-22,y-54,44);
        centered(g,font,"???",mid,y-4,cardW-8,GOLD);
        centered(g,font,tr("hint",tr(current.tier()),tr(current.dimension())).getString(),mid,y+13,cardW-8,AQUA);
        int line=y+31;
        for (var part:font.split(tr("unlock"),cardW-16)) {
            g.drawString(font,part,mid-font.width(part)/2,line,MUTED);
            line+=10;
        }
    }

    private void details(GuiGraphics g,int mx,int my) {
        if (preview==null) preview=new BestiaryPreview(current);
        int right=split+cardW;
        int fx=right;
        for (var a:current.affinities()) {
            fx-=18;
            HudIcons.draw(g,"aff_"+a.name().toLowerCase(Locale.ROOT),fx+1,top+26,16);
            if (mx>=fx && mx<fx+18 && my>=top+25 && my<top+43) tooltip=tr("weak",affinity(a));
        }
        label(g,font,current.name().getString(),split,top+30,fx-split-3,GOLD);
        if (mx>=split && mx<fx && my>=top+25 && my<top+43) tooltip=current.name();
        var box=previewBox();
        inset(g,box.left(),box.top(),box.width(),box.height());
        if (!preview.draw(g,box))
            centered(g,font,tr("unavailable").getString(),box.left()+box.width()/2,box.top()+box.height()/2,box.width()-6,RED);
        if (!dragging && inside(box,mx,my) && my<box.top()+10) tooltip=tr("rotate");
        int sx=right-62;
        label(g,font,tr(current.dimension()).getString(),sx,top+46,62,AQUA);
        label(g,font,tr(current.tier()).getString(),sx,top+58,62,MUTED);
        label(g,font,stageLabel(),sx,top+70,62,GOLD);
        for (int i=0;i<3;i++) {
            int y=top+84+i*13;
            String stat=switch (i) { case 0->"life"; case 1->"armor"; default->"attack"; };
            label(g,font,tr(stat).getString(),sx,y,31,MUTED);
            label(g,font,preview.attribute(i),sx+34,y,28,i==0?GREEN:0xffffff);
        }
        if (mx>=sx && mx<right && my>=top+82 && my<top+123) tooltip=tr("base");
        int first=page*lines;
        for (int i=0;i<lines && first+i<notes.size();i++)
            g.drawString(font,notes.get(first+i),split+1,bodyY+i*10,0xffffff);

        int lootY=top+h-50;
        label(g,font,tr("drops").getString(),split,lootY+6,34,GOLD);
        int offset=Math.min(page*dropSlots,Math.max(0,(drops.size()-1)/dropSlots*dropSlots));
        if (drops.isEmpty()) label(g,font,tr("none").getString(),split+38,lootY+6,cardW-38,MUTED);
        for (int i=0;i<dropSlots && i+offset<drops.size();i++) {
            int x=split+38+i*18;
            var drop=drops.get(i+offset);
            g.blitSprite(SLOT,x,lootY,18,18);
            g.renderItem(drop,x+1,lootY+1);
            if (mx>=x && mx<x+18 && my>=lootY && my<lootY+18) tooltip=drop.getHoverName();
        }

        int mask=BestiarySync.variants(current.id());
        var count=selectedKills();
        int badgeSize=count.iconSize();
        int bx=split+count.captionWidth()+2;
        label(g,font,count.caption(),split,top+h-19,count.captionWidth(),GREEN);
        if (mx>=split && mx<bx && my>=top+h-24 && my<top+h-6) tooltip=count.hint();
        for (int i=0;i<6;i++) if ((mask&(1<<i))!=0) {
            int y=top+h-15-badgeSize/2;
            HudIcons.draw(g,"form_"+FORMS[i],bx,y,badgeSize);
            if (mx>=bx && mx<bx+badgeSize && my>=y && my<y+badgeSize) tooltip=tr("form."+FORMS[i]);
            bx+=badgeSize;
        }
        if (pages>1) centered(g,font,(page+1)+"/"+pages,right-27,top+h-19,21,MUTED);
    }
}

