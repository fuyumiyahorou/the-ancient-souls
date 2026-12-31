package dev.theancientsouls.check;

import dev.theancientsouls.abyss.heroes.ExpeditionHero;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes;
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
final class ExpeditionHeroCheck {
    private record Shot(String suffix,Hero kind,int cast,float yaw) {}
    private static final Shot[] SHOTS=java.util.Arrays.stream(Hero.values()).flatMap(k->java.util.stream.Stream.of(
            new Shot("",k,0,15),new Shot("_turn",k,0,-96),new Shot("_strike",k,k.ordinal()%2+1,-29)))
            .toArray(Shot[]::new);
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
            NeoForge.EVENT_BUS.addListener(ExpeditionHeroCheck::capture);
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
                System.out.println("TAS_HERO_ART_OK poses=24");
                return true;
            }
        }
        expect(++ticks<350,"expedition hero pose timed out "+index);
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
        if (!(mc.level.getEntity(setup.join()) instanceof ExpeditionHero fish)
                || fish.stance()!=shot.cast || fish.hero()!=shot.kind || Math.abs(Mth.wrapDegrees(fish.yBodyRot-shot.yaw))>=4
                || mc.player.getEyeY()<248) {
            stable=0;
            return false;
        }
        int wait=index==0?52:18;
        if (++stable==wait) {
            if (index%3==0) MobPixelCheck.verify(mc,fish.getId());
            else MobPixelCheck.alternate(mc,fish);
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
        String file=SHOTS[index].kind.id+SHOTS[index].suffix+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static int stage(ServerPlayer player,int old,Shot shot) {
        var level=player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign world");
        var center=player.chunkPosition().getBlockAt(8,249,8);
        if (old<0) {
            player.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(4400);
            level.updateSkyBrightness();
            // Dry inspection tank: avoid a biome-coloured overlay on the sampled UVs.
            for (int x=-12;x<=12;x++) for (int z=-8;z<=12;z++) {
                level.setBlock(center.offset(x,-1,z),Blocks.PRISMARINE_BRICKS.defaultBlockState(),2);
                if (z!=-7) continue;
                for (int y=-1;y<10;y++) {
                    var block=Math.abs(x)==5 && y==1?Blocks.SEA_LANTERN:Blocks.DARK_PRISMARINE;
                    level.setBlock(center.offset(x,y,z),block.defaultBlockState(),2);
                }
            }
        } else if (level.getEntity(old) instanceof ExpeditionHero previous) previous.discard();
        var fish=ExpeditionHeroes.create(level,center,shot.kind.ordinal());
        expect(fish!=null,"expedition hero factory");
        fish.setNoAi(true);
        fish.setNoGravity(true);
        fish.setInvulnerable(true);
        fish.moveTo(center.getX()+.5,center.getY(),center.getZ()+.5,shot.yaw,0);
        fish.setYRot(shot.yaw);
        fish.setYBodyRot(shot.yaw);
        fish.setYHeadRot(shot.yaw);
        try {
            var pose=ExpeditionHero.class.getDeclaredMethod("stance",int.class);
            pose.setAccessible(true);
            pose.invoke(fish,shot.cast);
            if (shot.cast>0) fish.setHealth(fish.getMaxHealth()*.4f);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        expect(level.addFreshEntity(fish),"expedition hero placement");
        double distance=6.5;
        double aim=fish.getBbHeight()*.53;
        double elevation=.44;
        player.teleportTo(level,fish.getX(),fish.getY()+aim+elevation-player.getEyeHeight(),fish.getZ()+distance,
                180,(float)Math.toDegrees(Math.atan2(elevation,distance)));
        return fish.getId();
    }
}
