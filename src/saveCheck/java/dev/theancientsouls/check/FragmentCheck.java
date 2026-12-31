package dev.theancientsouls.check;

import dev.theancientsouls.abyss.fragment.SoulFragment;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.abyss.fragment.SoulFragment.*;
import static dev.theancientsouls.check.SaveCheck.expect;

final class FragmentCheck {
    private record Shot(String name,float yaw,int phase,int move,int age) {}
    private static final Shot[] SHOTS={
            new Shot("soul_fragment",8,1,0,0),
            new Shot("soul_fragment_turn",-87,1,0,0),
            new Shot("soul_fragment_sweep",29,1,SWEEP,18),
            new Shot("soul_fragment_volley",-28,2,VOLLEY,17),
            new Shot("soul_fragment_pulse",0,3,PULSE,22)
    };
    private static CameraType camera;
    private static int fov,index,ticks,stable;
    private static boolean hidden,ready;
    private static double gamma;
    private static CompletableFuture<Integer> setup;
    private static CompletableFuture<Void> saved;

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
            mc.options.fov().set(36);
            NeoForge.EVENT_BUS.addListener(FragmentCheck::capture);
        }
        mc.getToasts().clear();
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            ticks=stable=0;
            if (++index==SHOTS.length) {
                mc.options.setCameraType(camera);
                mc.options.hideGui=hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println("TAS_FRAGMENT_ART_OK poses="+index);
                return true;
            }
        }
        var shot=SHOTS[index];
        expect(++ticks<400,"fragment pose timed out "+shot);
        if (ticks==1) {
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            int previous=setup==null?-1:setup.join();
            setup=server.submit(()->stage(server.getPlayerList().getPlayer(player),previous,shot));
            return false;
        }
        if (!setup.isDone()) return false;
        ready=false;
        if (!(mc.level.getEntity(setup.join()) instanceof SoulFragment mob)
                || mob.phase()!=shot.phase || mob.action()!=shot.move || mob.age()!=shot.age
                || Math.abs(Mth.wrapDegrees(mob.yBodyRot-shot.yaw))>=4 || mc.player.getEyeY()<244) {
            stable=0;
            return false;
        }
        int wait=index==0?46:18;
        if (++stable==wait) {
            if (index==0) MobPixelCheck.verify(mc,mob.getId());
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
        Screenshot.grab(mc.gameDirectory,SHOTS[index].name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static int stage(ServerPlayer player,int previous,Shot shot) {
        var level=player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign world");
        var mob=previous<0?null:(SoulFragment)level.getEntity(previous);
        if (mob==null) {
            var c=player.chunkPosition().getBlockAt(8,244,8);
            player.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(5200);
            level.updateSkyBrightness();
            for (int x=-15;x<=15;x++) for (int z=-8;z<=13;z++) {
                var floor=(x*x+z*z>=45 && x*x+z*z<54)?Blocks.SCULK:Blocks.DEEPSLATE_TILES;
                level.setBlock(c.offset(x,-1,z),floor.defaultBlockState(),2);
                if (z==-8) for (int y=0;y<13;y++) level.setBlock(c.offset(x,y,z),
                        (Math.abs(x)%6==3?Blocks.POLISHED_BASALT:Blocks.TUFF_BRICKS).defaultBlockState(),2);
            }
            mob=SoulFragment.create(level,c);
            mob.setNoAi(true);
            expect(level.addFreshEntity(mob),"fragment gallery spawn");
        }
        mob.setYRot(shot.yaw);
        mob.setYBodyRot(shot.yaw);
        mob.setYHeadRot(shot.yaw);
        try {
            var method=SoulFragment.class.getDeclaredMethod("pose",int.class,int.class,int.class);
            method.setAccessible(true);
            method.invoke(mob,shot.phase,shot.move,shot.age);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        player.teleportTo(level,mob.getX(),mob.getY()+4.15-player.getEyeHeight(),mob.getZ()+16.4,180,0);
        return mob.getId();
    }
}
