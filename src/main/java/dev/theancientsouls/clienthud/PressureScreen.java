package dev.theancientsouls.clienthud;

import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.expedition.PressureView;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.List;
import java.util.ArrayList;
import dev.theancientsouls.expedition.deposits.ExpeditionDeposits;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.Panels.*;

/** A single, read-only expedition report. A later reply cannot fill a reopened screen. */
public final class PressureScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 230;
    private static final String[] RANKS = {"I","II","III","IV","V","VI"};
    private static int nextSequence;
    private final Screen parent;
    private final LocalPlayer owner;
    private int selected;
    private boolean inspecting;
    private final Button[] stages=new Button[RANKS.length];
    private record Ore(int stage,ItemStack icon,String region,int low,int high) {
        Ore(int stage,ExpeditionOres.Seam seam,ItemStack icon,String region) {
            this(stage,icon,region,seam.minY(),seam.maxY());
        }
        Ore(ExpeditionDeposits.Seam seam,String region) {
            this(seam.stage(),new ItemStack(seam.block()),region,seam.minY(),seam.maxY());
        }
    }
    private final List<Ore> ores=List.of(
            new Ore(1,ExpeditionOres.Seam.RIME,new ItemStack(ExpeditionOres.RIME_ORE.get()),"snow"),
            new Ore(2,ExpeditionOres.Seam.PYRE,new ItemStack(ExpeditionOres.PYRE_ORE.get()),"wastes"),
            new Ore(3,ExpeditionOres.Seam.CHIME,new ItemStack(ExpeditionOres.CHIME_ORE.get()),"outer"),
            new Ore(ExpeditionDeposits.Seam.SKYHEART,"high"),
            new Ore(ExpeditionDeposits.Seam.ASTRAL,"outer"),
            new Ore(ExpeditionDeposits.Seam.ANCIENT,"deep"),
            new Ore(ExpeditionDeposits.Seam.INFERNO,"nether"));
    private Button refresh;
    private int x, y, sequence, waitTicks;
    private boolean awaiting, returning;
    private PressureView.Progress progress;

    private static Component tr(String key, Object... args) {
        return Component.translatable("ui."+MOD_ID+".pressure."+key,args);
    }

    private PressureScreen(Screen parent, LocalPlayer owner) {
        super(tr("title"));
        this.parent = parent;
        this.owner = owner;
    }

    public static void open(Screen parent) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive() || mc.getConnection() == null) return;
        mc.setScreen(new PressureScreen(parent,mc.player));
    }

    public PressureView.Progress progress() { return progress; }

    private void request() { request(false); }
    private void request(boolean background) {
        if (minecraft.screen != this || minecraft.player != owner || minecraft.getConnection() == null) return;
        sequence = ++nextSequence;
        awaiting = true;
        if (!background) progress = null;
        updateStages();
        waitTicks = 0;
        refresh.active = false;
        PressureView.request(sequence);
    }

    public void accept(int sequence, PressureView.Progress result) {
        if (this.sequence != sequence || !awaiting || minecraft.screen != this || !JournalScreen.current(minecraft,owner)) return;
        awaiting=false;
        waitTicks=0;
        progress = result;
        if (!inspecting) selected = result.stage();
        updateStages();
        refresh.active = true;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        minecraft.setScreen(JournalScreen.current(minecraft,owner) ? parent : null);
    }

    @Override public void tick() {
        if (!JournalScreen.current(minecraft,owner)) {
            minecraft.setScreen(null);
            return;
        }
        if (!awaiting && progress==null || ++waitTicks<100) return;
        if (awaiting) {
            awaiting=false;
            refresh.active=true;
            progress=null;
            updateStages();
        } else if (progress!=null) request(true);
    }

    @Override public void removed() {
        returning=true;
        super.removed();
    }

    @Override protected void init() {
        x = (width-WIDTH)/2;
        y = (height-HEIGHT)/2;
        for (int i=0;i<RANKS.length;i++) {
            int rank=i;
            stages[i]=addRenderableWidget(new Button(x+10+285*i/RANKS.length,y+33,
                    285*(i+1)/RANKS.length-285*i/RANKS.length-1,16,Component.literal(RANKS[i]),
                    b->inspect(rank),supplier->supplier.get()) {
                @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
                    // Shared stage strip draws the hover, selection, lock and focus states.
                }
            });
        }
        updateStages();
        refresh = addRenderableWidget(Button.builder(tr("refresh"),b -> request())
                .bounds(x+10,y+201,91,20).build());
        addRenderableWidget(dev.theancientsouls.adventure.EventStatusScreen.entry(this,x+105,y+201));
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK,b -> onClose())
                .bounds(x+203,y+201,91,20).build());
        // A reply received while the events page was open was deliberately ignored.
        if (returning || sequence==0) request();
        else refresh.active=!awaiting;
        returning=false;
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        renderTransparentBackground(g);
        g.blitSprite(PANEL,x,y,WIDTH,HEIGHT);
    }

    private void right(GuiGraphics g,Component text,int top,int limit,int ink) {
        String value=text.getString();
        label(g,font,value,x+293-Math.min(limit,font.width(value)),top,limit,ink);
    }

    private void inspect(int rank) {
        selected=Math.floorMod(rank,RANKS.length);
        inspecting=true;
    }

    private void updateStages() {
        for (int i=0;i<stages.length;i++) {
            stages[i].active=progress!=null;
            if (progress!=null) stages[i].setMessage(state(i));
        }
    }

    private int stages(GuiGraphics g,int mx,int my) {
        int hover=-1;
        for (int i=0;i<RANKS.length;i++) {
            var tab=stages[i];
            int left=tab.getX(), right=tab.getRight();
            int ink=color(i);
            inset(g,left,y+33,right-left,16);
            if (mx>=left && mx<right && my>=y+33 && my<y+49) {
                g.fill(left,y+34,right,y+48,0x30ffffff);
                hover=i;
            }
            if (tab.isFocused() && minecraft.getLastInputType().isKeyboard()) {
                g.renderOutline(left-1,y+32,right-left+2,18,0xffffffff);
            }
            if (i==selected) {
                g.fill(left,y+34,right,y+48,0x60518fbb);
                g.renderOutline(left,y+33,right-left,16,0xff000000|AQUA);
            }
            centered(g,font,RANKS[i],(left+right)/2,y+36,right-left-2,ink);
            g.fill(left+1,y+46,right-1,y+48,0xff000000|(progress.unlocked(i)?0x449d87:0x484848));
        }
        return hover;
    }

    private void requirements(GuiGraphics g) {
        int next=progress.stage()+1;
        boolean complete=next>PressureView.LAST_STAGE;
        Component goal=complete ? tr("final") : tr("target",tr("stage."+next));
        label(g,font,goal.getString(),x+11,y+52,164,complete ? GREEN : GOLD);
        if (progress.retainedUnlocks()) right(g,tr("retained"),y+52,114,GREEN);

        int points=complete ? 0 : WorldPressure.threshold(next);
        int kinds=complete ? 0 : WorldPressure.requiredBosses(next);
        boolean scoreMet=progress.adventureHundredths()>=points*100;
        boolean kindsMet=progress.bossCount()>=kinds;
        var adventure=tr("adventure",progress.adventureText()+(complete?"":" / "+points));
        var bosses=complete ? tr("bosses",progress.bossCount()) : kinds==0
                ? tr("no_bosses",progress.bossCount()) : tr("bosses",progress.bossCount()+" / "+kinds);
        label(g,font,adventure.getString(),x+11,y+64,138,scoreMet?GREEN:AQUA);
        label(g,font,bosses.getString(),x+155,y+64,138,kindsMet?GREEN:AQUA);
        meter(g,x+10,y+74,140,5,complete?1:progress.adventureHundredths()/(100.0*points),
                scoreMet?0x449d87:0x4086a1);
        if (kinds==0) meter(g,x+154,y+74,140,5,1,0x449d87);
        else pips(g,x+154,y+74,140,5,progress.bossCount(),kinds,kindsMet?0x449d87:0x4086a1);
    }

    private int color(int stage) {
        return progress.unlocked(stage) ? GREEN : stage == progress.stage()+1 ? GOLD : MUTED;
    }

    private Component state(int stage) {
        boolean unlocked=progress.unlocked(stage), next=stage==progress.stage()+1;
        return tr(unlocked ? "available" : next ? "next" : "later",tr("stage."+stage));
    }

    public int selectedStage() { return selected; }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (progress!=null && (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN)) {
            inspect(selected+(key==GLFW.GLFW_KEY_PAGE_UP?-1:1));
            return true;
        }
        return super.keyPressed(key,scan,modifiers);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (progress!=null && dy!=0 && mx>=x && mx<x+WIDTH && my>=y && my<y+HEIGHT) {
            inspect(selected+(dy>0?-1:1));
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    private Component gate(int stage) {
        return tr("requirements",WorldPressure.threshold(stage),WorldPressure.requiredBosses(stage));
    }

    private record Line(String text,ItemStack icon,int ink) {}
    private List<Line> routes(int stage) {
        List<Line> lines=new ArrayList<>();
        for (Ore ore:ores) if (ore.stage()==stage) {
            String text=tr(ore.region(),ore.icon().getHoverName(),ore.low(),ore.high()).getString();
            lines.add(new Line(text,ore.icon(),AQUA));
        }
        for (int i=lines.size();i<5;i++)
            lines.add(new Line(tr("route."+stage+"."+i).getString(),ItemStack.EMPTY,i==4?GOLD:0xffffff));
        return lines;
    }

    /** Check against the live font and translation, including actual item names and Y ranges. */
    public boolean routeFits(int stage) {
        return font.width(state(stage))+font.width(gate(stage))<=268 &&
                routes(stage).stream().allMatch(line -> font.width(line.text())<=(line.icon().isEmpty()?272:258));
    }

    private void report(GuiGraphics g) {
        inset(g,x+10,y+103,284,72);
        int ink=color(selected);
        g.fill(x+10,y+104,x+12,y+174,0xff000000|ink);
        var title=state(selected);
        label(g,font,title.getString(),x+16,y+106,136,ink);
        right(g,gate(selected),y+106,276-font.width(title),MUTED);
        int top=y+118;
        for (Line line:routes(selected)) {
            boolean ore=!line.icon().isEmpty();
            if (ore) {
                g.pose().pushPose();
                g.pose().translate(x+16,top-1,0);
                g.pose().scale(.625f,.625f,1);
                g.renderItem(line.icon(),0,0);
                g.pose().popPose();
            }
            label(g,font,line.text(),x+(ore?30:16),top,ore?258:272,line.ink());
            top+=11;
        }
    }

    private void tooltip(GuiGraphics g,int stage,int mx,int my) {
        var details=state(stage).copy().withColor(color(stage)).append("\n")
                .append(gate(stage).copy().withColor(AQUA)).append("\n").append(tr("choose"));
        g.renderTooltip(font,font.split(details,Math.min(248,Math.max(mx,width-mx)-24)),mx,my);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        label(g,font,title.getString(),x+11,y+10,156,0xffffff);
        if (progress == null) {
            centered(g,font,tr(waitTicks < 100 ? "waiting" : "retry").getString(),x+152,y+108,278,GOLD);
            return;
        }
        right(g,tr("stage."+progress.stage()),y+10,120,GREEN);
        label(g,font,tr("difficulty",progress.pointsText()).getString(),x+11,y+22,134,AQUA);
        right(g,tr("time"),y+22,144,MUTED);
        int hover=stages(g,mx,my);
        requirements(g);
        var advice=font.split(progress.hint().message(),280);
        for (int i=0;i<Math.min(2,advice.size());i++)
            g.drawString(font,advice.get(i),x+12,y+82+i*10,0xffffff);
        report(g);
        centered(g,font,tr("new_chunks").getString(),x+152,y+177,282,GOLD);
        centered(g,font,tr("choose").getString(),x+152,y+188,282,MUTED);
        if (minecraft.getLastInputType().isKeyboard()) {
            for (int i=0;i<stages.length;i++) if (stages[i].isFocused()) {
                tooltip(g,i,stages[i].getX()+22,y+41);
                return;
            }
        }
        if (hover>=0) tooltip(g,hover,mx,my);
    }
}
