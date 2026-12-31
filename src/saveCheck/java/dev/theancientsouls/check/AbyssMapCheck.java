package dev.theancientsouls.check;

import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.clientmap.ParchmentScreen;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.nio.file.Files;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Pause the fixture at its first real Abyss landing, before it approaches the boss. */
final class AbyssMapCheck {
    private static int age,frames;
    private static MapSurvey.Stats before;
    private static MapSurvey.Pin pin;
    private static CompletableFuture<Void> capture;
    private static boolean done;

    static boolean ready(Minecraft mc) {
        if (done || mc.level.dimension()!=AbyssGates.ABYSS) return true;
        expect(++age<500,"Abyss map timeout "+mc.screen+" "+MapSurvey.stats());
        if (mc.getOverlay()!=null || mc.player.tickCount<6 || !MapSurvey.ready()) return false;
        if (before==null) {
            if (mc.screen!=null) return false;
            before=MapSurvey.stats();
            KeyMapping.click(ClientKeys.MAP.getKey());
            return false;
        }
        if (!(mc.screen instanceof ParchmentScreen map)) return false;
        if (capture==null) {
            int x=map.centerX(),z=map.centerZ();
            expect(!MapSurvey.explored(x,z) && MapSurvey.height(x,z)==Integer.MIN_VALUE,"Abyss recorded terrain");
            expect(!MapSurvey.savePin(0,x+AbyssSite.SPACING,z,1,"Other"),"cross-site pin");
            expect(map.mouseScrolled(map.screenX(x),map.screenY(z),0,1) && map.zoom()==4,"Abyss zoom");
            expect(MapSurvey.savePin(0,x+10,z,4,"Abyss"),"Abyss pin failed");
            pin=MapSurvey.pins().getLast();
            capture=new CompletableFuture<>();
            NeoForge.EVENT_BUS.addListener(AbyssMapCheck::frame);
            return false;
        }
        if (!capture.isDone()) return false;
        capture.join();
        var stats=MapSurvey.stats();
        expect(stats.samples()==before.samples() && stats.uploads()==before.uploads()
                && stats.chunks()==0 && stats.regions()==0 && stats.textures()==0 && stats.dirty()==0,
                "Abyss terrain work "+stats);
        expect(map.mouseClicked(map.screenX(pin.x()),map.screenY(pin.z()),1) && map.editing(),"Abyss pin picking");
        expect(MapSurvey.removePin(pin.id()),"Abyss pin removal");
        map.onClose();
        done=true;
        return true;
    }

    private static void frame(RenderFrameEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (capture.isDone() || mc.getOverlay()!=null || !(mc.screen instanceof ParchmentScreen map)
                || ++frames<3) return;
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
            image.writeToFile(dir.resolve("abyss_map.png"));
            double scale=mc.getWindow().getGuiScale();
            int black=0,total=0,arrow=0,star=0;
            int playerX=map.screenX(mc.player.getBlockX()),playerY=map.screenY(mc.player.getBlockZ());
            for (int y=map.mapY()+6;y<map.mapY()+map.mapHeight()-6;y++) {
                for (int x=map.mapX()+6;x<map.mapX()+map.mapWidth()-6;x++) {
                    if (x<map.mapX()+40 && y<map.mapY()+40) continue; // compass
                    boolean ink=(image.getPixelRGBA((int)((x+.5)*scale),(int)((y+.5)*scale))&0xffffff)!=0;
                    if (Math.abs(x-playerX)<=13 && Math.abs(y-playerY)<=13) {
                        if (ink) arrow++;
                    } else if (Math.abs(x-map.screenX(pin.x()))<=9 && Math.abs(y-map.screenY(pin.z()))<=9) {
                        if (ink) star++;
                    } else {
                        total++;
                        if (!ink) black++;
                    }
                }
            }
            expect(total>1000 && black==total && arrow>0 && star>0,
                    "Abyss pixels "+black+"/"+total+" player="+arrow+" pin="+star);
            System.out.println("TAS_ABYSS_MAP black="+black+" player="+arrow+" pin="+star);
            capture.complete(null);
        } catch (IOException|RuntimeException|AssertionError failure) {
            capture.completeExceptionally(failure);
        }
    }
}
