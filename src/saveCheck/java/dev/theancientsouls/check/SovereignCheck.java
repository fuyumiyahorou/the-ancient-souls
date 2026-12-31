package dev.theancientsouls.check;

import dev.theancientsouls.golden.GoldenSovereign;
import dev.theancientsouls.golden.GoldenSovereign.Move;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Server-staged art frames in the isolated world. GameTests cover the actual combat timings. */
final class SovereignCheck {
    private record Shot(String suffix,Move move,float yaw) {}
    private static final Shot[] SHOTS={
            new Shot("",Move.IDLE,14), new Shot("_turn",Move.IDLE,-96),
            new Shot("_windup",Move.CLEAVE,-28),new Shot("_charge",Move.CHARGE,42),
            new Shot("_stomp",Move.STOMP,-34),new Shot("_grab",Move.GRAB,24)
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
            mc.options.fov().set(32);
            NeoForge.EVENT_BUS.addListener(SovereignCheck::capture);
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
                System.out.println("TAS_SOVEREIGN_ART_OK poses=6");
                return true;
            }
        }
        expect(++ticks<350,"sovereign pose timed out "+index);
        var shot=SHOTS[index];
        if (ticks==1) {
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            int old=setup==null?-1:setup.join();
            setup=server.submit(()->stage(server.getPlayerList().getPlayer(player),old,shot));
            return false;
        }
        if (!setup.isDone()) return false;
        ready=false;
        if (!(mc.level.getEntity(setup.join()) instanceof GoldenSovereign boss)
                || boss.move()!=shot.move || Math.abs(Mth.wrapDegrees(boss.yBodyRot-shot.yaw))>=4
                || mc.player.getEyeY()<248) {
            stable=0;
            return false;
        }
        int wait=index==0?52:18;
        if (++stable==wait) {
            if (index==0) MobPixelCheck.verify(mc,boss.getId());
            else MobPixelCheck.alternate(mc,boss);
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
        String file=GoldenSovereign.ID+SHOTS[index].suffix+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static int stage(ServerPlayer player,int old,Shot shot) {
        var level=player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign world");
        GoldenSovereign boss;
        if (old<0) {
            var center=player.chunkPosition().getBlockAt(8,248,8);
            player.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(4400);
            level.updateSkyBrightness();
            for (int x=-10;x<=10;x++) for (int z=-7;z<=11;z++) {
                level.setBlock(center.offset(x,-1,z),Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),2);
                if (z!=-6) continue;
                for (int y=0;y<9;y++) {
                    var block=Math.abs(x)%5==4?Blocks.CHISELED_POLISHED_BLACKSTONE:Blocks.DEEPSLATE_TILES;
                    if (Math.abs(x)==4 && y==2) block=Blocks.OCHRE_FROGLIGHT;
                    level.setBlock(center.offset(x,y,z),block.defaultBlockState(),2);
                }
            }
            boss=(GoldenSovereign)GoldenSovereign.create(level);
            boss.setNoAi(true);
            boss.moveTo(center.getX()+.5,center.getY(),center.getZ()+.5,shot.yaw,0);
            expect(level.addFreshEntity(boss),"cannot stage sovereign");
        } else boss=(GoldenSovereign)level.getEntity(old);
        expect(boss!=null && boss.isAlive(),"lost sovereign");
        boss.setYRot(shot.yaw);
        boss.setYBodyRot(shot.yaw);
        boss.setYHeadRot(shot.yaw);
        try {
            var pose=GoldenSovereign.class.getDeclaredMethod("pose",Move.class,int.class);
            pose.setAccessible(true);
            pose.invoke(boss,shot.move,Math.max(0,shot.move.windup-5));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        double distance=shot.move==Move.CLEAVE?10.5:8.35;
        double aim=shot.move==Move.CLEAVE?2.25:1.77;
        player.teleportTo(level,boss.getX(),boss.getY()+aim+.43-player.getEyeHeight(),boss.getZ()+distance,
                180,(float)Math.toDegrees(Math.atan2(.43,distance)));
        return boss.getId();
    }
}
