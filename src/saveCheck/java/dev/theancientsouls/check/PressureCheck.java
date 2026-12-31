package dev.theancientsouls.check;

import dev.theancientsouls.adventure.EventStatusScreen;
import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.clienthud.PressureScreen;
import dev.theancientsouls.expedition.PressureView;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.world.Climate;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Disposable integrated world. Feed saved ledgers to the server, then use the real query and refresh button. */
final class PressureCheck {
    private static final boolean WIDE=Boolean.getBoolean("tas.mapWide");
    private static final String LANG=Boolean.getBoolean("tas.uiEnglish")?"en":"zh";
    private static final String[] FRAMES={"fresh","boss_gate","score_gate","legacy","last_gate","complete"};
    private static final int[] BOSSES={0,0,3,1,6,10};
    private static final int[] ADVENTURE={0,3300,4666,4250,6750,7166};
    private static CompletableFuture<Void> pending;
    private static PressureScreen page;
    private static int step,ticks;
    private static String capture;

    private static void install(ServerLevel world,int stage) {
        var tag=new CompoundTag();
        // IV comes from an unversioned 0.44 ledger with 51.50 points and only one boss.
        if (stage!=3) tag.putInt("ProgressVersion",1);
        tag.putBoolean("Nether",true);
        tag.putBoolean("End",true);
        tag.putLong("Elapsed",9L*24000*Climate.DAYS_PER_YEAR);
        var bosses=new CompoundTag();
        for (int i=0;i<BOSSES[stage];i++) bosses.putInt("pressureui_"+i,stage==2?1:stage==3?2:3);
        tag.put("boss",bosses);
        if (stage==1) {
            var special=new CompoundTag();
            special.putInt("one",3);
            special.putInt("two",3);
            tag.put("special",special);
        }
        // Keep the non-public ledger and publication methods out of the shipped API.
        try {
            var load=Class.forName("dev.theancientsouls.expedition.PressureData")
                    .getDeclaredMethod("load",CompoundTag.class,HolderLookup.Provider.class);
            load.setAccessible(true);
            var data=(SavedData)load.invoke(null,tag,world.registryAccess());
            world.getDataStorage().set("the_ancient_souls_world_pressure",data);
            var refresh=WorldPressure.class.getDeclaredMethod("refresh",ServerLevel.class);
            refresh.setAccessible(true);
            refresh.invoke(null,world);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        expect(WorldPressure.stage(world)==stage,"server stage "+stage);
    }

    private static void verify(Minecraft mc,int stage) {
        var view=page.progress();
        expect(view.stage()==stage && view.adventureHundredths()==ADVENTURE[stage]
                && view.bossCount()==BOSSES[stage] && view.retainedUnlocks()==(stage==3)
                && (stage==0 ? view.hundredths()<1500 : view.hundredths()==ADVENTURE[stage]+900)
                && (view.hint()==PressureView.Hint.COMPLETE)==(stage==5),"pressure reply "+stage+" "+view);
        expect(mc.font.split(view.hint().message(),280).size()<=2,"expedition advice overflows "+view.hint());
        expect(page.selectedStage()==stage,"wrong stage selected");
        for (int i=0;i<=PressureView.LAST_STAGE;i++) {
            expect(page.routeFits(i),"route overflow "+i+" at stage "+stage);
            int ores=i==0?0:i<4?1:2;
            for (int j=ores;j<5;j++)
                expect(I18n.exists("ui.the_ancient_souls.pressure.route."+i+"."+j),"missing route "+i+"/"+j);
        }
        expect(page.width==(WIDE?640:320) && page.height==(WIDE?360:240),"expedition GUI size");
        System.out.println("TAS_PRESSURE_VIEW "+LANG+" wide="+WIDE+" "+FRAMES[stage]+" "+view);
    }

    private static void click(int x) {
        expect(page.mouseClicked((page.width-304)/2+x,(page.height-230)/2+210,0),"expedition button "+x);
    }

    private static void shot(Minecraft mc,String name,int x,int y) {
        // Only the isolated client's cached coordinates, without moving or grabbing the system pointer.
        try {
            for (var key:new String[]{"xpos","ypos"}) {
                var field=mc.mouseHandler.getClass().getDeclaredField(key);
                field.setAccessible(true);
                int coord=key.equals("xpos")?(page.width-304)/2+x:(page.height-230)/2+y;
                field.setDouble(mc.mouseHandler,coord*mc.getWindow().getGuiScale());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        capture="pressure_"+LANG+(WIDE?"_wide_":"_")+name;
        pending=new CompletableFuture<>();
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        expect(mc.screen==page,"expedition closed during capture");
        var save=pending;
        Screenshot.grab(mc.gameDirectory,capture+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                save.complete(null);
            else save.completeExceptionally(new IllegalStateException(message.getString()));
        });
        capture=null;
    }

    private static void pixels(ScreenshotEvent event) {
        if (capture==null) return;
        var image=event.getImage();
        expect(image.getWidth()==2*page.width && image.getHeight()==2*page.height,"expedition capture size");
        int x=page.width-304+2*174, y=page.height-230+2*9;
        int found=0;
        for (int i=x;i<x+240;i++) for (int j=y;j<y+22;j++) {
            int pixel=image.getPixelRGBA(i,j), ink=Panels.GREEN;
            if (Math.abs((pixel&255)-(ink>>16&255))<=3 && Math.abs((pixel>>8&255)-(ink>>8&255))<=3
                    && Math.abs((pixel>>16&255)-(ink&255))<=3) found++;
        }
        expect(found>=12,"missing current stage label "+capture);
    }

    static boolean tick(Minecraft mc) {
        if (mc.player.tickCount<30 || mc.getOverlay()!=null) return false;
        expect(++ticks<300,"pressure UI timed out "+step+" "+mc.screen);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (step==0) {
            if (mc.screen!=null) return false;
            for (int i=0;i<6;i++) {
                expect(I18n.exists("ui.the_ancient_souls.pressure.stage."+i),"missing stage "+i);
                if (i>0) expect(I18n.exists("pressure.the_ancient_souls.unlock."+i),"missing unlock "+i);
            }
            NeoForge.EVENT_BUS.addListener(PressureCheck::frame);
            NeoForge.EVENT_BUS.addListener(PressureCheck::pixels);
            PressureScreen.open(null);
            page=(PressureScreen)mc.screen;
            expect(!page.isPauseScreen() && page.progress()==null,"query skipped or paused");
            click(152);
            expect(mc.screen instanceof EventStatusScreen,"event entry");
        } else if (step==1) {
            if (ticks<15) return false;
            mc.screen.onClose();
            expect(mc.screen==page && page.progress()==null,"reply accepted behind events page");
        } else if (step<=17) {
            int stage=step/3;
            expect(mc.screen==page,"lost expedition page");
            switch (step%3) {
                case 2 -> {
                    if (page.progress()==null) return false;
                    verify(mc,stage);
                    shot(mc,FRAMES[stage],3,3);
                }
                case 0 -> {
                    var server=mc.getSingleplayerServer();
                    pending=server.submit(()->install(server.overworld(),stage));
                }
                case 1 -> {
                    var stale=page.progress();
                    click(54);
                    page.accept(Integer.MIN_VALUE,stale);
                    expect(page.progress()==null,"stale reply filled refreshed page");
                }
            }
        } else if (step==18) {
            int x=(page.width-304)/2,y=(page.height-230)/2;
            expect(page.mouseClicked(x+80,y+41,0) && page.selectedStage()==1,"select unlocked ore");
            shot(mc,"ore",152,113);
        }
        else if (step==19) {
            expect(page.mouseScrolled(page.width/2,page.height/2,0,1) && page.selectedStage()==0,"scroll to dawn");
            expect(page.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP,0,0) && page.selectedStage()==5,"wrap to VI");
            expect(page.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP,0,0) && page.selectedStage()==4,"key to V");
            shot(mc,"stage_v",223,41);
        }
        else if (step==20) {
            expect(page.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN,0,0) && page.selectedStage()==5,"key to VI");
            shot(mc,"stage_vi",271,41);
        }
        else {
            click(241);
            expect(mc.screen==null,"expedition back");
            System.out.println("TAS_PRESSURE_UI_OK "+LANG+" wide="+WIDE+" six stages, legacy floor, refresh, tooltips");
            return true;
        }
        step++;
        ticks=0;
        return false;
    }
}
