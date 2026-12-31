package dev.theancientsouls.clienthud;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.GuideBook.*;
import static dev.theancientsouls.clienthud.SurvivalHud.label;

import dev.theancientsouls.clientmap.ParchmentScreen;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.LocalArmorTooltip;
import dev.theancientsouls.golden.gear.RoyalGear;
import dev.theancientsouls.guide.GuideProgression;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.remains.Memorials;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/** A field guide, not an inventory menu. All interactions here are local navigation. */
public final class GuideScreen extends Screen {
    private static final ResourceLocation FOUND = sprite("task_frame_obtained");
    private static final ResourceLocation OPEN = sprite("task_frame_unobtained");
    private static final ResourceLocation TAB = sprite("tab_left_middle");
    private static final ResourceLocation SELECTED = sprite("tab_left_middle_selected");
    private final Screen parent;
    private final net.minecraft.client.player.LocalPlayer owner=net.minecraft.client.Minecraft.getInstance().player;
    private final EnumMap<Milestone, ItemStack> icons = new EnumMap<>(Milestone.class);
    private final java.util.Map<String,ItemStack> plates = new java.util.HashMap<>();
    private int x, y, w, h, left, top, bw, bh, index;
    private int page, taskPrefix;
    private GuideLayout layout;
    private ResourceLocation backdrop;
    private Milestone detail;
    private boolean shortcut;
    private record Article(Milestone node,int page,GuideRecipes recipe,GuideSteps steps) {}
    private final java.util.ArrayDeque<Article> links=new java.util.ArrayDeque<>();
    private GuideRecipes recipe;
    private GuideSteps steps;
    private List<FormattedCharSequence> need = List.of();
    private List<FormattedCharSequence> text = List.of();
    private Button earlier, later, map;
    private static final int[] START = {0, 6, 11};
    private long bits, extra, phase2;
    private Button volume;
    public int chapterPage() { return index < START[1] ? 0 : index < START[2] ? 1 : 2; }
    private int firstTab() { return START[chapterPage()]; }
    private int endTab() { return chapterPage()+1 == START.length ? CHAPTERS.size() : START[chapterPage()+1]; }
    private Component hint;
    private static ResourceLocation sprite(String name) {
        return ResourceLocation.withDefaultNamespace("advancements/"+name);
    }
    private static Component tr(String key, Object... args) {
        return Component.translatable("guide."+MOD_ID+"."+key,args);
    }
    private static Component name(Milestone id) { return tr(id.key()); }
    private static Component task(Milestone id) { return tr(id.key()+".task"); }
    private static Component heading(Chapter ch) { return tr("chapter."+ch.name()); }
    private Chapter chapter() { return CHAPTERS.get(index); }
    private ItemStack image(Milestone id) { return icons.computeIfAbsent(id,GuideBook::icon); }
    private boolean found(Milestone id) { return id.done(bits, extra, phase2); }

    GuideScreen(Screen parent) {
        super(label("guide"));
        this.parent = parent;
    }

    static GuideScreen bandages(Screen parent) {
        return openAt(parent,Milestone.BANDAGE);
    }

    public static GuideScreen openAt(Screen parent,Milestone target) {
        var guide = new GuideScreen(parent);
        for (int i = 0; i < CHAPTERS.size(); i++) {
            if (CHAPTERS.get(i).entries().stream().anyMatch(e -> e.id() == target)) {
                guide.index = i;
                guide.detail = target;
                guide.shortcut = true;
                break;
            }
        }
        return guide;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (!JournalScreen.current(minecraft,owner)) { minecraft.setScreen(null); return; }
        if (!links.isEmpty()) {
            var back=links.removeLast();
            detail=back.node();
            page=back.page();
            recipe=back.recipe();
            steps=back.steps();
            rebuildWidgets();
        } else if (shortcut || detail==null) minecraft.setScreen(parent);
        else show(index,null);
    }
    private void show(int chapter, Milestone entry) {
        if (detail!=null && entry!=null && chapter==index) {
            if (links.size()==12) links.removeFirst();
            links.addLast(new Article(detail,page,recipe,steps));
        } else {
            links.clear();
            shortcut=false;
        }
        index = Math.floorMod(chapter, CHAPTERS.size());
        detail = entry;
        page = 0;
        recipe = null;
        steps = null;
        rebuildWidgets();
    }
    private Button button(Component caption, int bx, int by, int width, Runnable action) {
        return addRenderableWidget(new ReadingButton(bx,by,width,18,caption,b -> action.run()));
    }

    @Override protected void init() {
        w = Math.min(width-8,436);
        h = Math.min(height-8,286);
        x = (width-w)/2;
        y = (height-h)/2;
        left = x+38;
        top = y+28;
        bw = w-47;
        bh = h-73;
        backdrop = ResourceLocation.withDefaultNamespace("textures/gui/advancements/backgrounds/"+chapter().texture()+".png");
        int volumes = START.length;
        volume = button(tr("volume",chapterPage()+1,volumes),x+9,y+6,81,
                () -> show(START[(chapterPage()+1) % volumes],null));
        for (int i=firstTab(); i<endTab(); i++) addRenderableWidget(new Tab(i));

        if (detail == null) {
            button(tr("routes.open"),x+w-154,y+6,65,() ->
                    minecraft.setScreen(parent instanceof OpeningRoutesScreen ? parent : new OpeningRoutesScreen(this)));
            for (var entry : chapter().entries()) addRenderableWidget(new Point(entry));
        } else {
            if (recipe == null) recipe = GuideRecipes.find(minecraft,detail);
            if (steps == null) steps = GuideSteps.forNode(detail);
            if (recipe != null) recipe.resume();
            need = font.split(task(detail),bw-47);
            layout = GuideLayout.measure(bw,bh,recipe == null ? 0 : recipe.headingWidth(font),need.size());
            // Long tasks share pagination with the note instead of drawing through the divider.
            var body = new ArrayList<FormattedCharSequence>();
            if (layout.longTask()) body.addAll(font.split(task(detail),layout.textWidth()));
            taskPrefix = body.size();
            body.addAll(font.split(note(detail),layout.textWidth()));
            text = body;
            page = Math.min(page,pageCount()-1);
            if (pageCount() > 1) {
                earlier = button(Component.literal("<"),left+bw-47,top+bh-24,19,() -> turn(-1));
                later = button(Component.literal(">"),left+bw-26,top+bh-24,19,() -> turn(1));
                turn(0);
            } else earlier = later = null;
            var nearby = new ArrayList<Milestone>();
            for (var e : chapter().entries()) if (e.leads().contains(detail)) nearby.add(e.id());
            nearby.addAll(chapter().at(detail).leads());
            for (int i=0; i<nearby.size(); i++) addRenderableWidget(new Link(nearby.get(i), i));
        }
        button(Component.translatable("balance."+MOD_ID+".title"),x+w-86,y+6,77,
                () -> minecraft.setScreen(new BalanceScreen(this)));
        int bottom = y+h-26;
        // At 320×240 the footer has 294 pixels including four 3-pixel gaps.
        int space = (w-312)/4;
        boolean exits=links.isEmpty() && (detail==null || shortcut);
        Component destination=parent instanceof OpeningRoutesScreen ? tr("routes.open")
                : parent instanceof JournalScreen ? JournalScreen.text("title") : label("title");
        button(exits ? destination : tr("back"),x+9,bottom,67+space,this::onClose);
        button(label("almanac.title"),x+79+space,bottom,49+space,() -> minecraft.setScreen(new AlmanacScreen(this)));
        button(label("memorials"),x+131+2*space,bottom,51+space,Memorials::request);
        map = button(Component.translatable("key."+MOD_ID+".map").append(" ").append(ClientKeys.map()),
                x+185+3*space,bottom,w-238-3*space,() -> ParchmentScreen.open(this));
        button(tr("close"),x+w-50,bottom,41,() -> minecraft.setScreen(null));
    }

    /** Positional arguments keep control hints local to the player, including alternate and unbound keys. */
    public static Component note(Milestone node) {
        var note = tr(node.key()+".note",ClientKeys.use(),ClientKeys.sneak(),ClientKeys.status(),ClientKeys.pack(),
                ClientKeys.heavy(),ClientKeys.dodge(),ClientKeys.attack(),
                ClientKeys.bestiary(),ClientKeys.map(),
                KeyCaps.key(net.minecraft.client.Minecraft.getInstance().options.keyJump),
                KeyCaps.key(net.minecraft.client.Minecraft.getInstance().options.keySprint));
        return node == Milestone.WAYSTONE ? note.copy().append("\n").append(tr("parchment.note",ClientKeys.map())) : note;
    }

    /** Keep the hint in sync with the two independent wheel targets below. */
    public Component navigationHint() {
        if (detail == null) return tr("free");
        if (comparingSets()) return tr("sets.hint");
        if (earlier == null) return tr(recipeSteps() > 1 ? "recipe" : "return");
        return tr(recipeSteps() > 1 ? "scroll.both" : "scroll.text");
    }

    public Milestone selectedNode() { return detail; }
    public int recipeIndex() { return recipe == null ? -1 : recipe.step(); }
    public ItemStack recipeProduct() { return recipe == null ? ItemStack.EMPTY : recipe.product(); }
    public int recipeSteps() { return detail == null || recipe == null ? 0 : recipe.size(); }

    @Override public void tick() {
        if (!JournalScreen.current(minecraft,owner)) { minecraft.setScreen(null); return; }
        // A reload can remove the last diagram or restore one. Reflow its note in either direction.
        if (recipe != null && recipe.refresh(minecraft)) rebuildWidgets();
    }

    // Set comparisons use the whole article width. Keep two header lines on every page.
    private int setRows() { return Math.max(1, layout.rows()-2); }
    private boolean comparingSets() { return detail==Milestone.SETS && page>=layout.pages(text.size()); }
    private int pageCount() {
        return layout.pages(text.size()) + (detail==Milestone.SETS ?
                Math.ceilDiv(GuideProgression.PLATES.size(),setRows()) : 0);
    }

    private void turn(int delta) {
        int last = pageCount()-1;
        page = Math.clamp(page+delta,0,last);
        if (recipe != null) recipe.resume();
        earlier.active = page>0;
        later.active = page<last;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (ClientKeys.MAP.matches(key,scan)) { ParchmentScreen.open(this); return true; }
        int requested = firstTab() + key - GLFW.GLFW_KEY_1;
        if (key>=GLFW.GLFW_KEY_1 && requested<endTab()) {
            show(requested,null);
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            show(index + (key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1),null);
            return true;
        }
        if (detail != null && key == GLFW.GLFW_KEY_BACKSPACE) { onClose(); return true; }
        return super.keyPressed(key,scan,mods);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (detail != null && dy != 0) {
            if (!comparingSets() && recipe != null && layout.overRecipe(mx-left,my-top)) return recipe.turn(dy<0?1:-1);
            boolean reading = comparingSets() ? mx>=left && mx<left+bw && my>top+layout.divider() && my<top+bh-28
                    : layout.overText(mx-left,my-top);
            if (earlier != null && reading) {
                turn(dy<0?1:-1);
                return true;
            }
        }
        if (detail==null && dy!=0 && mx>=x && mx<x+w && my>=top && my<top+bh) {
            show(index+(dy<0?1:-1),null);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button >= 2 && ClientKeys.MAP.matchesMouse(button)) { ParchmentScreen.open(this); return true; }
        if (detail!=null && button==1) { onClose(); return true; }
        return super.mouseClicked(mx,my,button);
    }

    private int centerX(Entry e) { return left+35+e.col()*(bw-70)/3; }
    private int centerY(Entry e) { return top+21+e.row()*(bh-53)/4; }

    private void lines(GuiGraphics g, boolean shadow) {
        int d = shadow ? 1 : 0;
        for (var src : chapter().entries()) for (var next : src.leads()) {
            var dst = chapter().at(next);
            int a = centerX(src), b = centerX(dst), u = centerY(src), v = centerY(dst);
            int mid = (a+b)/2;
            int c = shadow ? 0xff100e0e : found(src.id()) && found(next) ? 0xff98d67c : 0xffd8cbb0;
            g.fill(a,u-d,mid+d+1,u+1+d,c);
            g.fill(mid-d,Math.min(u,v)-d,mid+d+1,Math.max(u,v)+d+1,c);
            g.fill(mid-d,v-d,b-15,v+d+1,c);
            for (int j=0; j<4; j++)
                g.fill(b-16-j-d,v-j-d,b-15-j+d,v+j+1+d,c);
        }
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        super.renderBackground(g,mx,my,tick);
        g.blitSprite(Panels.PANEL,x,y,w,h);
        Panels.inset(g,left-1,top-1,bw+2,bh+2);
        if (detail == null) {
            for (int i=0; i<bw; i+=16) for (int j=0; j<bh; j+=16)
                g.blit(backdrop,left+i,top+j,0,0,Math.min(16,bw-i),Math.min(16,bh-j),16,16);
            g.fill(left,top,left+bw,top+bh,0x75000000);
            lines(g,true);
            lines(g,false);
        }
    }

    private void mark(GuiGraphics g, int ix, int iy) {
        g.fill(ix-1,iy-1,ix+9,iy+8,0xff18341c);
        for (int n=0; n<8; n++) {
            int row = n<3 ? n+2 : 7-n;
            g.fill(ix+n,iy+row,ix+n+1,iy+row+2,0xff98ff79);
        }
    }

    private final class Tab extends Button {
        final int id;
        Tab(int i) {
            super(GuideScreen.this.x+8,top+(i-firstTab())*(bh-26)/(endTab()-firstTab()-1),30,26,heading(CHAPTERS.get(i)),b -> show(i,null),DEFAULT_NARRATION);
            id=i;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
            var ch=CHAPTERS.get(id);
            int px=getX(), py=getY();
            g.blitSprite(index==id ? SELECTED : TAB,px,py,30,26);
            g.renderItem(image(ch.emblem()),px+7,py+5);
            if (index==id) g.fill(px+1,py+3,px+3,py+23,0xffffd568);
            if (ch.count(bits,extra,phase2)==ch.entries().size()) mark(g,px+18,py+16);
            if (isHoveredOrFocused()) {
                g.renderOutline(px,py,29,26,0xffffffff);
                hint=tr("tab",id-firstTab()+1,heading(ch),ch.count(bits,extra,phase2),ch.entries().size());
            }
        }
    }

    private final class Point extends Button {
        final Milestone node;
        Point(Entry e) {
            super(centerX(e)-30,centerY(e)-13,60,39,name(e.id()),b->show(index,e.id()),DEFAULT_NARRATION);
            node=e.id();
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
            int px=getX()+30, py=getY()+13;
            boolean done=found(node);
            boolean hot=isHoveredOrFocused();
            if (hot) {
                g.renderOutline(px-14,py-14,28,28,0xffffffff);
                hint=task(node);
            }
            g.blitSprite(done?FOUND:OPEN,px-13,py-13,26,26);
            g.renderItem(image(node),px-8,py-8);
            if (done) mark(g,px+6,py+6);
            String caption=getMessage().getString();
            int available=Math.min(62,(bw-70)/3-7);
            int half=(Math.min(font.width(caption),available)+1)/2+3;
            g.fill(px-half,py+14,px+half,py+25,0xb0111010);
            Panels.centered(g,font,caption,px,py+15,available,hot?Panels.GOLD:done?Panels.GREEN:0xffffff);
        }
    }

    private final class Link extends Button {
        final Milestone node;
        Link(Milestone id,int i) {
            super(left+69+i*25,top+bh-26,22,22,name(id),b -> show(index,id),DEFAULT_NARRATION);
            node=id;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
            int px=getX(),py=getY();
            g.blitSprite(found(node)?FOUND:OPEN,px,py,22,22);
            g.renderItem(image(node),px+3,py+3);
            if (isHoveredOrFocused()) {
                g.renderOutline(px-1,py-1,24,24,0xffffffff);
                hint=name(node).copy().append("  ").append(task(node));
            }
        }
    }

    private void setValues(GuiGraphics g,int x,int y,int width,String pair,String full) {
        int center=x+width/2;
        if (pair==null) {
            Panels.centered(g,font,"—",center,y,width-4,Panels.MUTED);
            return;
        }
        int half=width/2-5;
        Panels.centered(g,font,pair,center-4-half/2,y,half,Panels.AQUA);
        Panels.centered(g,font,"/",center,y,7,Panels.MUTED);
        Panels.centered(g,font,full,center+4+half/2,y,half,Panels.GOLD);
    }

    private void setTable(GuiGraphics g,int mx,int my) {
        int y=top+layout.textStart();
        int col=(bw-110)/3, values=left+bw-10-3*col;
        Panels.label(g,font,tr("sets.core").getString(),left+10,y+11,values-left-14,0xffffff);
        Panels.centered(g,font,tr("sets.hp").getString(),values+col/2,y+11,col-3,0xffffff);
        Panels.centered(g,font,tr("sets.dodge").getString(),values+col+col/2,y+11,col-3,0xffffff);
        Panels.centered(g,font,tr("sets.toughness").getString(),values+2*col+col/2,y+11,col-3,0xffffff);
        Panels.pips(g,left+10,y+2,19,5,2,4,0xff000000|Panels.AQUA);
        Panels.pips(g,left+bw-29,y+2,19,5,4,4,0xff000000|Panels.GOLD);
        Panels.centered(g,font,tr("sets.title").getString(),left+bw/2,y,bw-64,Panels.MUTED);
        int first=(page-layout.pages(text.size()))*setRows();
        for (int i=0;i<setRows() && first+i<GuideProgression.PLATES.size();i++) {
            String key=GuideProgression.PLATES.get(first+i);
            var pair=ArmorSets.benefit(key,2);
            var full=ArmorSets.benefit(key,4);
            String name=Component.translatable("workshop."+MOD_ID+".material."+key).getString();
            int row=y+22+i*11;
            boolean hot=mx>=left+7 && mx<left+bw-7 && my>=row-1 && my<row+10;
            if (hot || (i&1)==0) g.fill(left+7,row-1,left+bw-7,row+9,hot?0x44ffffff:0x20ffffff);
            var plate=plates.computeIfAbsent(key,id->Fittings.core((id.equals("gold")?"golden":id)+"_helmet"));
            g.pose().pushPose();
            g.pose().translate(left+9,row-1,0);
            g.pose().scale(.625f,.625f,1);
            g.renderItem(plate,0,0);
            g.pose().popPose();
            Panels.label(g,font,name,left+21,row,values-left-25,0xffffff);
            boolean royal=ArmorSets.goldKind(key)==ArmorSets.GoldKind.ROYAL;
            if (royal) {
                Panels.centered(g,font,tr("sets.royal").getString(),values+col,row,2*col-4,0xffffff);
                setValues(g,values+2*col,row,col,RoyalGear.percent(2)+"%",RoyalGear.percent(4)+"%");
            } else {
                setValues(g,values,row,col,pair.life()==0?null:""+pair.life(),""+full.life());
                setValues(g,values+col,row,col,pair.dodgeDelta()==0?null:""+pair.dodgeDelta(),""+full.dodgeDelta());
                setValues(g,values+2*col,row,col,pair.toughness()==0?null:""+pair.toughness(),""+full.toughness());
            }
            // Keep the numeric columns clear when comparing rows. Hover the plate or
            // material name to inspect the family and the player's active set tier.
            if (hot && mx<values) {
                var parts=new ArrayList<Component>();
                String kind=pair.life()==0?"single":pair.dodgeDelta()!=0?"agile":pair.toughness()>0?"sturdy":"vital";
                if (!royal) parts.add(tr("sets."+kind,name));
                LocalArmorTooltip.describeMaterial(parts,key,minecraft.player);
                var lines=new ArrayList<FormattedCharSequence>();
                for (var part:parts) lines.addAll(font.split(part,175));
                setTooltipForNextRenderPass(lines);
            }
        }
    }

    private void article(GuiGraphics g,int mx,int my) {
        boolean done=found(detail);
        g.blitSprite(done?FOUND:OPEN,left+6,top+5,26,26);
        g.renderItem(image(detail),left+11,top+10);
        if (done) mark(g,left+25,top+22);
        var state=tr(done?"done":"open");
        int stateWidth=Math.min(bw/2,font.width(state));
        int headingY=top+(layout.longTask()?14:8);
        Panels.label(g,font,name(detail).getString(),left+39,headingY,bw-54-stateWidth,Panels.GOLD);
        Panels.label(g,font,state.getString(),left+bw-9-stateWidth,headingY,stateWidth,done?Panels.GREEN:Panels.MUTED);
        if (!layout.longTask()) for(int i=0;i<need.size();i++)
            g.drawString(font,need.get(i),left+39,top+21+i*10,0xffffff);
        g.hLine(left+7,left+bw-8,top+layout.divider(),0xff504b46);
        int offset=page*layout.rows();
        if (steps!=null && recipeSteps()==0) {
            int end=top+layout.textStart()+11*Math.min(layout.rows(),text.size()-offset);
            int start=left+45+font.width(name(detail));
            Component caption=steps.render(g,font,left+10,end,bw-20,top+bh-30-end,
                    start,headingY,left+bw-15-stateWidth-start,mx,my);
            if (caption!=null) hint=caption;
        }
        for(int i=0; i<layout.rows() && offset+i<text.size(); i++)
            g.drawString(font,text.get(offset+i),left+10,top+layout.textStart()+i*11,
                    offset+i<taskPrefix ? 0xffffff : 0xe2e2e2);
        Panels.label(g,font,tr("near").getString(),left+9,top+bh-19,56,Panels.MUTED);
        if (earlier != null) Panels.centered(g,font,tr("text_page",page+1,pageCount()).getString(),
                left+bw-72,top+bh-19,42,Panels.MUTED);
        if (comparingSets()) setTable(g,mx,my);
        else if(recipeSteps()>0) {
            int start = left+layout.recipeX();
            g.vLine(start-4,top+layout.divider()+3,top+bh-30,0xff504b46);
            recipe.render(g,start,top+layout.recipeY(),layout.recipeWidth(),layout.overRecipe(mx-left,my-top),mx,my);
        }
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        bits=minecraft.player==null?0:Milestone.bits(minecraft.player);
        phase2=minecraft.player==null?0:Milestone.phase2Bits(minecraft.player);
        extra=minecraft.player==null?0:Milestone.extraBits(minecraft.player);
        hint=null;
        super.render(g,mx,my,tick);
        var ch=chapter();
        int pivot=x+95;
        var count=ch.count(bits,extra,phase2)+"/"+ch.entries().size();
        int room=x+w-(detail==null?158:90)-pivot;
        String titleText=heading(ch).getString()+"  "+count;
        if (detail==null && font.width(titleText)>room) {
            Panels.centered(g,font,heading(ch).getString(),pivot+room/2,y+5,room,0xffffff);
            Panels.centered(g,font,count,pivot+room/2,y+15,room,Panels.GOLD);
        } else Panels.label(g,font,titleText,pivot,y+11,room,0xffffff);
        if (detail!=null) article(g,mx,my);
        if (volume.isHoveredOrFocused()) hint=tr("volume."+chapterPage());
        if (map.isHoveredOrFocused()) hint=tr("parchment.hint",ClientKeys.map());
        if (hint!=null && font.width(hint)>w-18) {
            setTooltipForNextRenderPass(font.split(hint,Math.min(228,width-32)));
            hint=null;
        }
        var line=hint==null?navigationHint():hint;
        Panels.centered(g,font,line.getString(),x+w/2,y+h-40,w-18,
                hint==null?Panels.MUTED:Panels.GOLD);
    }
}
