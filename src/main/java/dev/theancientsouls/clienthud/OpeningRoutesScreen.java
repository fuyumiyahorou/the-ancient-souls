package dev.theancientsouls.clienthud;

import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.guide.OpeningRoute;
import dev.theancientsouls.materials.Materials;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A local view of actual guide discoveries. Selecting or reading a goal never marks it. */
public final class OpeningRoutesScreen extends Screen {
    private static final OpeningRoute[] ROUTES=OpeningRoute.values();
    private static final int HEIGHT=228, LINES=10;
    private final Screen parent;
    private boolean manual;
    private OpeningRoute route=OpeningRoute.TOOLS;
    private Milestone target;
    private long progress;
    private int x,y,w,page;
    private List<FormattedCharSequence> lines;
    private int taskLines;
    private Button earlier,later,next;
    private List<Need> supplies;

    OpeningRoutesScreen(Screen parent) {
        super(tr("routes.open"));
        this.parent=parent;
    }

    private static Component tr(String key,Object... args) {
        return Component.translatable("guide."+MOD_ID+"."+key,args);
    }

    public Milestone currentTarget() { return target; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }

    private record Need(Item item,int amount) {
        Need(Item item) { this(item,1); }
    }

    // Count only ordinary inventory contents. The full guide shows the other valid recipes.
    private List<Need> supplies() {
        var stone=Materials.STONE_BLANK.get();
        var fibre=Materials.PLANT_FIBER.get();
        return switch(target) {
            case TABLE,AXE -> List.of(new Need(stone),new Need(Items.STICK),new Need(fibre));
            case SOUL -> List.of(new Need(stone),new Need(Items.STICK,2),new Need(fibre));
            case PICK -> List.of(new Need(stone,2),new Need(Items.STICK),new Need(fibre));
            case FIRE -> List.of(new Need(Items.STICK,4),new Need(fibre,2));
            case CLAY,FLASK -> List.of(new Need(Items.CLAY_BALL,3));
            case BANDAGE -> List.of(new Need(fibre,3));
            default -> List.of();
        };
    }

    private long observed() {
        return minecraft.player==null?0:route.progress(Milestone.bits(minecraft.player));
    }

    private void chooseNext() {
        manual=false;
        progress=observed();
        target=route.next(progress);
        if (target==null) target=route.steps.getLast();
        page=0;
    }

    @Override protected void init() {
        w=Math.min(width-12,412);
        x=(width-w)/2;
        y=(height-HEIGHT)/2;
        if (target==null || !manual && observed()!=progress) chooseNext();
        else progress=observed();
        for (int i=0;i<ROUTES.length;i++) {
            OpeningRoute entry=ROUTES[i];
            int start=(w-18)*i/ROUTES.length;
            int end=(w-18)*(i+1)/ROUTES.length;
            addRenderableWidget(new ReadingButton(x+10+start,y+24,end-start-2,19,
                    tr("routes."+entry.key),b -> {
                        route=entry;
                        chooseNext();
                        rebuildWidgets();
                    })).active=route!=entry;
        }
        for (int i=0;i<route.steps.size();i++)
            addRenderableWidget(new Step(route.steps.get(i),x+10,y+49+24*i));
        earlier=addRenderableWidget(new ReadingButton(x+w-73,y+172,18,18,Component.literal("<"),b -> turn(-1)));
        later=addRenderableWidget(new ReadingButton(x+w-28,y+172,18,18,Component.literal(">"),b -> turn(1)));
        addRenderableWidget(new ReadingButton(x+10,y+199,70,20,CommonComponents.GUI_BACK,b -> onClose()));
        next=addRenderableWidget(new ReadingButton(x+83,y+199,90,20,tr("routes.next"),b -> {
            chooseNext();
            describe();
        }));
        addRenderableWidget(new ReadingButton(x+176,y+199,w-186,20,tr("routes.read"),
                b -> minecraft.setScreen(GuideScreen.openAt(this,target))));
        describe();
    }

    private void describe() {
        int available=w-138;
        var content=new ArrayList<>(font.split(tr(target.key()+".task"),available));
        taskLines=content.size();
        content.addAll(font.split(tr("routes.tip."+target.key(),ClientKeys.use(),ClientKeys.sneak(),
                ClientKeys.status(),ClientKeys.map(),ClientKeys.pack()),available));
        lines=content;
        supplies=supplies();
        turn(0);
        var goal=route.next(progress);
        next.setMessage(tr(goal==null?"routes.complete":"routes.next"));
        next.active=goal!=null && goal!=target;
    }

    private void turn(int delta) {
        page=Math.clamp(page+delta,0,Math.ceilDiv(lines.size(),LINES)-1);
        earlier.visible=later.visible=lines.size()>LINES;
        earlier.active=page>0;
        later.active=(page+1)*LINES<lines.size();
    }

    @Override public void tick() {
        if (minecraft.player==null || !minecraft.player.isAlive()) minecraft.setScreen(null);
        else if (observed()!=progress) {
            if (manual) progress=observed();
            else chooseNext();
            describe();
        }
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (dy!=0 && earlier.visible && mx>=x+122 && mx<x+w-10 && my>=y+49 && my<y+192) {
            turn(dy<0?1:-1);
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    private final class Step extends Button {
        private final Milestone id;
        private final ItemStack stack;
        Step(Milestone id,int left,int top) {
            super(left,top,107,22,tr(id.key()),b -> {
                manual=true;
                target=id;
                page=0;
                describe();
            },DEFAULT_NARRATION);
            this.id=id;
            stack=GuideBook.icon(id);
        }

        @Override public void renderString(GuiGraphics g,Font f,int color) {
            int sx=getX(),sy=getY();
            if (id==target) g.fill(sx+1,sy+1,sx+3,sy+21,0xffffdc85);
            g.renderItem(stack,sx+5,sy+3);
            Panels.label(g,f,getMessage().getString(),sx+23,sy+7,69,id==target?Panels.GOLD:color);
            if (id.done(progress,0,0)) g.drawString(f,"✔",sx+95,sy+7,Panels.GREEN);
            else if (id==route.next(progress)) g.drawString(f,">",sx+95,sy+7,Panels.GOLD);
        }
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {
        renderTransparentBackground(g);
        g.blitSprite(Panels.PANEL,x,y,w,HEIGHT);
        Panels.inset(g,x+122,y+49,w-132,143);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        if (minecraft.player==null) return;
        super.render(g,mx,my,partial);
        Panels.label(g,font,title.getString(),x+11,y+10,94,Panels.GOLD);
        int completed=route.count(progress);
        Panels.pips(g,x+112,y+12,w-169,5,completed,route.steps.size(),Panels.GREEN);
        Panels.centered(g,font,completed+" / "+route.steps.size(),x+w-32,y+10,43,0xffffff);
        for (int i=0;i<LINES && page*LINES+i<lines.size();i++) {
            int j=page*LINES+i;
            g.drawString(font,lines.get(j),x+126,y+55+i*11,j<taskLines?Panels.GOLD:0xffffff);
        }
        if (earlier.visible) Panels.centered(g,font,(page+1)+"/"+Math.ceilDiv(lines.size(),LINES),
                x+w-42,y+177,23,Panels.MUTED);
        if (supplies.isEmpty()) {
            Panels.label(g,font,tr(target.done(progress,0,0)?"routes.done":"routes.unseen").getString(),
                    x+126,y+177,w-(earlier.visible?202:141),Panels.AQUA);
        } else {
            int stride=(w-(earlier.visible?201:137))/supplies.size();
            for (int i=0;i<supplies.size();i++) {
                var need=supplies.get(i);
                var item=need.item().getDefaultInstance();
                int count=minecraft.player.getInventory().countItem(need.item());
                int start=x+126+i*stride;
                g.renderItem(item,start,y+172);
                String stock=count+"/"+need.amount();
                if (count>=need.amount() && font.width(stock)>stride-18) stock="✔";
                Panels.label(g,font,stock,start+17,y+176,stride-18,
                        count>=need.amount()?Panels.GREEN:Panels.GOLD);
                if (mx>=start && mx<start+stride && my>=y+171 && my<y+190)
                    setTooltipForNextRenderPass(tr("routes.stock",item.getHoverName(),count,need.amount()));
            }
        }
    }
}
