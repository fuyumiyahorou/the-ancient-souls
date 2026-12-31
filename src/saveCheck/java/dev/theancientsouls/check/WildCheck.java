package dev.theancientsouls.check;

import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import dev.theancientsouls.infernal.wild.WildGuardian;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

final class WildCheck {
    private record Shot(String suffix,float yaw,int beat) {}
    private static CameraType camera;
    private static int fov,index,ticks,stable;
    private static boolean hidden,ready;
    private static double gamma;
    private static CompletableFuture<WildGallery.Frame> setup;
    private static CompletableFuture<Void> saved;

    private static Shot shot(Kind kind) {
        return switch (index%3) {
            case 0 -> new Shot("",16,0);
            case 1 -> new Shot("_turn",-89,0);
            default -> new Shot("_strike",-36,switch(kind) {
                case BONE -> 47;
                case LAVA -> 38;
                case BASIN -> 42;
            });
        };
    }

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<25) return false;
        if (camera==null) {
            camera=mc.options.getCameraType();
            fov=mc.options.fov().get();
            gamma=mc.options.gamma().get();
            hidden=mc.options.hideGui;
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(30);
            NeoForge.EVENT_BUS.addListener(WildCheck::capture);
        }
        mc.getToasts().clear();
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            ticks=stable=0;
            if (++index==Kind.values().length*3) {
                mc.options.setCameraType(camera);
                mc.options.hideGui=hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println("TAS_WILD_ART_OK lairs=3 poses=9");
                return true;
            }
        }
        expect(++ticks<400,"wild pose timed out "+index);
        var kind=Kind.values()[index/3];
        var shot=shot(kind);
        if (ticks==1 || ticks%5==0 && setup.isDone() && setup.join().id()<0) {
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            var previous=setup==null?null:setup.join();
            setup=server.submit(()->WildGallery.stage(server.getPlayerList().getPlayer(player),
                    SaveCheck.WORLD_LABEL,previous,kind,shot.yaw,shot.beat));
            return false;
        }
        if (!setup.isDone()) return false;
        ready=false;
        var frame=setup.join();
        if (frame.id()<0 || mc.level.dimension()!=Level.NETHER || !(mc.level.getEntity(frame.id()) instanceof WildGuardian mob)
                || mob.kind!=kind || mob.beat()!=shot.beat || Math.abs(Mth.wrapDegrees(mob.yBodyRot-shot.yaw))>=4
                || mc.player.getEyeY()<180) {
            stable=0;
            return false;
        }
        int wait=index%3==0?46:18;
        if (++stable==wait) {
            if (index%3==0) MobPixelCheck.verify(mc,mob.getId());
            else MobPixelCheck.alternate(mc,mob);
        }
        ready=stable>=wait;
        return false;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        ready=false;
        var result=new CompletableFuture<Void>();
        saved=result;
        var kind=Kind.values()[index/3];
        Screenshot.grab(mc.gameDirectory,kind.id+shot(kind).suffix+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
}
