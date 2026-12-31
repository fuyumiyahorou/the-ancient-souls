package dev.theancientsouls.clienthud;

import dev.theancientsouls.balance.Balance;
import dev.theancientsouls.balance.Rules;
import java.util.List;
import java.util.function.ToIntFunction;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Read-only field guide. No command permission or client-side settings file is required. */
public final class BalanceScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 230;
    private final Screen parent;
    private final net.minecraft.client.player.LocalPlayer owner=net.minecraft.client.Minecraft.getInstance().player;
    private int inspected=-1;
    private boolean valid() { return JournalScreen.current(minecraft,owner); }
    @Override public void tick() { if (!valid()) minecraft.setScreen(null); }
    @Override public void mouseMoved(double mx,double my) {
        inspected=-1;
        super.mouseMoved(mx,my);
    }
    private boolean defaults;
    private int x, y;
    private static Component tr(String name, Object... args) {
        return Component.translatable("balance."+MOD_ID+"."+name,args);
    }
    private record Row(String name, ToIntFunction<Rules> read, boolean percent) {
        Row(String key, ToIntFunction<Rules> getter) { this(key,getter,false); }
        String value(Rules rules) { return read.applyAsInt(rules)+(percent?"%":""); }
    }
    private record Section(String title, ItemStack icon, Row... entries) {}
    private final List<Section> sections = List.of(
        new Section("water",Items.WATER_BUCKET.getDefaultInstance(),
            new Row("drink", Rules::waterPerDrink),new Row("seconds", Rules::waterSeconds),
            new Row("thirst", Rules::thirstPercent,true),new Row("infection", Rules::infectionPercent,true),
            new Row("hit", Rules::parasiteHitPercent,true)),
        new Section("stamina",Items.RABBIT_FOOT.getDefaultInstance(),
            new Row("heavy",Rules::heavyCost),new Row("dodge",Rules::dodgeCost),
            new Row("sprint",Rules::sprintPerSecond),new Row("regen",Rules::regenPerSecond),
            new Row("delay",Rules::regenDelayTicks)),
        new Section("souls",Items.SOUL_LANTERN.getDefaultInstance(),
            new Row("animal",Rules::animalSouls),new Row("enemy",Rules::enemySouls),
            new Row("elite",Rules::eliteSouls),new Row("boss",Rules::bossSouls)),
        new Section("fees",Items.ENCHANTED_BOOK.getDefaultInstance(),
            new Row("skill",Rules::skillBase),new Row("perk",Rules::perkBase),
            new Row("distance",Rules::blocksPerLevel),new Row("cap",Rules::maxFare),
            new Row("anvil",Rules::anvilPercent,true)));

    BalanceScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(valid()?parent:null); }

    @Override protected void init() {
        x=(width-WIDTH)/2;
        y=(height-HEIGHT)/2;
        addRenderableWidget(Button.builder(tr(defaults?"current":"compare"),b -> {
            defaults=!defaults;
            b.setMessage(tr(defaults?"current":"compare"));
        }).bounds(x+10,y+201,80,20).build());
        addRenderableWidget(Button.builder(WorkshopScreen.tr("title"),b -> minecraft.setScreen(new WorkshopScreen(this)))
                .bounds(x+92,y+201,62,20).build());
        addRenderableWidget(Button.builder(Component.translatable("ui.the_ancient_souls.pressure.open"),
                b -> PressureScreen.open(this)).bounds(x+156,y+201,60,20).build());
        addRenderableWidget(Button.builder(net.minecraft.network.chat.CommonComponents.GUI_BACK,b -> onClose()).bounds(x+218,y+201,76,20).build());
    }

    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (key==org.lwjgl.glfw.GLFW.GLFW_KEY_UP || key==org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
            int count=sections.stream().mapToInt(section->section.entries.length).sum();
            boolean down=key==org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN;
            inspected=inspected<0 ? (down?0:count-1) : Math.floorMod(inspected+(down?1:-1),count);
            clearFocus();
            return true;
        }
        inspected=-1;
        return super.keyPressed(key,scan,mods);
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        super.renderBackground(g,mx,my,tick);
        g.blitSprite(Panels.PANEL,x,y,WIDTH,HEIGHT);
    }

    // Keep a common scale when toggling defaults. Only probabilities and soul counts
    // are comparable. The anvil percentage is a multiplier and can exceed 100.
    private static int scale(Section section,Row row,Rules live) {
        if (section.title.equals("water") && row.percent) return 100;
        if (!section.title.equals("souls")) return 0;
        int max=1;
        for (var entry:section.entries)
            max=Math.max(max,Math.max(entry.read.applyAsInt(live),entry.read.applyAsInt(Rules.DEFAULTS)));
        return max;
    }

    private static void comparison(GuiGraphics g,int x,int y,int value,int base,int max,boolean changed) {
        Panels.meter(g,x,y,128,2,(double)value/max,changed?0xff80cf87:0xff5493a5);
        if (changed) {
            int marker=x+Math.round(127f*base/max);
            g.fill(marker,y-1,marker+1,y+2,0xffffdc85);
        }
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        if (!valid()) return;
        super.render(g,mx,my,tick);
        var live=Rules.client();
        var shown=defaults?Rules.DEFAULTS:live;
        boolean fallback=!defaults && Balance.clientFallback();
        var status=tr(defaults?"default":fallback?"fallback":live.equals(Rules.DEFAULTS)?"standard":"custom");
        Panels.label(g,font,title.getString(),x+11,y+9,136,0xffffff);
        Panels.label(g,font,status.getString(),x+293-Math.min(141,font.width(status)),y+9,141,fallback?Panels.RED:Panels.AQUA);

        Row hover=null;
        int at=0, tipX=mx, tipY=my;
        for(int i=0;i<sections.size();i++) {
            Section section=sections.get(i);
            int left=x+10+144*(i%2),top=y+23+89*(i/2);
            Panels.inset(g,left,top,140,85);
            g.renderItem(section.icon,left+4,top+3);
            g.drawString(font,tr(section.title),left+24,top+7,Panels.GOLD);
            int rowY=top+21;
            for (Row row:section.entries) {
                boolean highlight=inspected>=0 ? inspected==at : mx>=left+2 && mx<left+138 && my>=rowY-1 && my<rowY+10;
                at++;
                if (highlight) {
                    g.fill(left+2,rowY-1,left+138,rowY+10,0x38ffffff);
                    hover=row;
                    if (inspected>=0) { tipX=left+70; tipY=rowY; }
                }
                String value=row.value(shown);
                int wide=Math.min(50,font.width(value));
                int number=row.read.applyAsInt(shown), base=row.read.applyAsInt(Rules.DEFAULTS);
                boolean changed=number!=base;
                Panels.label(g,font,tr(row.name).getString(),left+6,rowY,124-wide-(changed?8:0),Panels.MUTED);
                Panels.label(g,font,value,left+134-wide,rowY,wide,changed?Panels.GREEN:0xffffff);
                if (changed) {
                    int cx=left+128-wide;
                    for (int step=0;step<3;step++) {
                        int py=rowY+(number>base?2+step:5-step);
                        g.fill(cx-step,py,cx+step+1,py+1,0xffb2ffac);
                    }
                }
                int max=scale(section,row,live);
                if (max>0) comparison(g,left+6,rowY+10,number,base,max,changed);
                rowY+=12;
            }
        }
        if (hover!=null) {
            var info=tr("detail",tr(hover.name),hover.value(live),hover.value(Rules.DEFAULTS));
            var lines=new java.util.ArrayList<>(font.split(info,156));
            int difference=hover.read.applyAsInt(live)-hover.read.applyAsInt(Rules.DEFAULTS);
            if (difference!=0) {
                String delta=(difference>0?"+":"")+difference;
                lines.addAll(font.split(tr(hover.percent?"delta_points":"delta",delta),156));
            }
            lines.addAll(font.split(tr(hover.name+".hint"),156));
            g.renderTooltip(font,lines,tipX,tipY);
        }
    }
}
