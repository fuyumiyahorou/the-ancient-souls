package dev.theancientsouls.check;

import dev.theancientsouls.end.nest.VoidDragon;
import dev.theancientsouls.end.nest.VoidNests;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Live End entities in the isolated profile. The fourth shot follows a genuine breath wind-up. */
final class VoidNestCheck {
    private record Shot(String name,boolean elder,float yaw,double distance) {}
    private static final Shot[] VIEWS={
            new Shot("void_dragon",false,28,11.6),new Shot("void_dragon_turn",false,71,12.6),
            new Shot("ancient_void_dragon",true,32,13.4),new Shot("ancient_void_dragon_breath",true,0,14.5)};
    private static final BlockPos BASE=new BlockPos(2136,180,2136);
    private static int index,ticks,stable,oldFov;
    private static CameraType oldCamera;
    private static double oldGamma;
    private static boolean hidden,ready;
    private static CompletableFuture<Integer> setup;
    private static CompletableFuture<Void> saved;

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<25) return false;
        if (oldCamera==null) {
            oldCamera=mc.options.getCameraType();
            oldFov=mc.options.fov().get();
            oldGamma=mc.options.gamma().get();
            hidden=mc.options.hideGui;
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(1d);
            mc.options.fov().set(32);
            NeoForge.EVENT_BUS.addListener(VoidNestCheck::capture);
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            setup=server.submit(()->{
                expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign world");
                server.setDifficulty(Difficulty.NORMAL,true);
                var player=server.getPlayerList().getPlayer(id);
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(server.getLevel(Level.END),BASE.getX()+.5,BASE.getY()+2,BASE.getZ()+12,180,0);
                return -1;
            });
            return false;
        }
        mc.getToasts().clear();
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            ticks=stable=0;
            if (++index==VIEWS.length) {
                mc.options.hideGui=hidden;
                mc.options.setCameraType(oldCamera);
                mc.options.fov().set(oldFov);
                mc.options.gamma().set(oldGamma);
                System.out.println("TAS_VOID_NEST_ART_OK poses=4");
                return true;
            }
        }
        if (!setup.isDone()) return false;
        int actor=setup.join();
        if (mc.level.dimension()!=Level.END) return false;
        var shot=VIEWS[index];
        expect(++ticks<450,"void dragon timed out "+shot.name);
        if (ticks==1) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            setup=server.submit(()->stage(server.getPlayerList().getPlayer(id),actor,shot));
            return false;
        }
        if (!(mc.level.getEntity(actor) instanceof VoidDragon dragon) || dragon.ancient()!=shot.elder
                || (index==3 ? !dragon.breathing() : Math.abs(Mth.wrapDegrees(dragon.yBodyRot-shot.yaw))>4)) {
            stable=0;
            return false;
        }
        if (++stable==(index==3?3:index==0?42:19)) {
            if (index==0 || index==2) MobPixelCheck.verify(mc,actor);
            MobPixelCheck.alternate(mc,dragon);
            System.out.println("TAS_VOID_VIEW "+shot.name+" flying="+dragon.flying()+" breath="+dragon.breathing());
            ready=true;
        }
        return false;
    }

    private static int stage(ServerPlayer player,int actor,Shot shot) {
        var level=player.serverLevel();
        expect(level.dimension()==Level.END,"wrong scene");
        if (actor==-1) {
            for (int x=-12;x<=12;x++) for (int z=-9;z<=17;z++) {
                var pos=BASE.offset(x,-1,z);
                level.setBlock(pos,((x*x+z*z)%25==0 ? Blocks.SEA_LANTERN : Blocks.END_STONE_BRICKS).defaultBlockState(),2);
                if (z==-9 && x%5==0)
                    for(int y=0;y<6;y++) level.setBlock(BASE.offset(x,y,z),Blocks.OBSIDIAN.defaultBlockState(),2);
            }
        }
        VoidDragon dragon=(VoidDragon)level.getEntity(actor);
        if (dragon==null || dragon.ancient()!=shot.elder) {
            if (dragon!=null) dragon.discard();
            dragon=(shot.elder?VoidNests.ANCIENT:VoidNests.DRAGON).get().create(level);
            dragon.getPersistentData().putLong("the_ancient_souls:void_roost",BASE.asLong());
            dragon.setNoAi(true);
            dragon.moveTo(BASE,shot.yaw,0);
            expect(level.addFreshEntity(dragon),"void dragon spawn");
        }
        dragon.setYRot(shot.yaw);
        dragon.setYHeadRot(shot.yaw);
        dragon.setYBodyRot(shot.yaw);
        if (shot==VIEWS[3]) {
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(level,BASE.getX()+.5,BASE.getY(),BASE.getZ()+.5+shot.distance,196,-20);
            dragon.setNoAi(false);
            dragon.setTarget(player);
        } else {
            player.teleportTo(level,BASE.getX()+.5,BASE.getY()+3.15-player.getEyeHeight(),
                    BASE.getZ()+.5+shot.distance,180,6);
        }
        return dragon.getId();
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        ready=false;
        var result=new CompletableFuture<Void>();
        saved=result;
        Screenshot.grab(mc.gameDirectory,VIEWS[index].name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
}
