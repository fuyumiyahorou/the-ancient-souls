package dev.theancientsouls.check;

import dev.theancientsouls.ecology.RimeLurker;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** One isolated subject. Capture the rendered frame after its server pose reaches the client. */
final class LurkerCheck {
    private record View(String file, float yaw, double distance, double height, double aim, boolean strike) {}
    private static final View[] VIEWS = {
        new View("lurker", 30, 3.20, 1.13, .54, false),
        new View("lurker_turn", -90, 3.45, .86, .52, false),
        new View("lurker_strike", 61, 3.48, .79, .48, true)
    };
    private record Frame(BlockPos center, int id, Vec3 eye) {}
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;
    private static int index, ticks, stable, fov;
    private static boolean ready, hidden;
    private static double gamma, standingEye;
    private static CameraType camera;

    static boolean tick(Minecraft mc) {
        if (mc.screen != null || mc.getOverlay() != null) return false;
        if (camera == null) {
            if (mc.player.tickCount < 25) return false;
            camera = mc.options.getCameraType();
            fov = mc.options.fov().get();
            gamma = mc.options.gamma().get();
            hidden = mc.options.hideGui;
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(32);
            NeoForge.EVENT_BUS.addListener(LurkerCheck::afterRender);
        }
        mc.getToasts().clear();
        expect(++ticks < 500, "lurker frame timeout " + VIEWS[index].file + " stable=" + stable);
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            ticks = stable = 0;
            if (++index == VIEWS.length) {
                mc.options.setCameraType(camera);
                mc.options.hideGui = hidden;
                mc.options.fov().set(fov);
                mc.options.gamma().set(gamma);
                System.out.println("TAS_CHECK_LURKER_OK shots=3 synchronized=true staged=true");
                return true;
            }
        }
        var view = VIEWS[index];
        if (setup == null || ticks == 0) {
            var server = mc.getSingleplayerServer();
            var owner = mc.player.getUUID();
            var previous = setup == null ? null : setup.join();
            setup = server.submit(() -> prepare(server.getPlayerList().getPlayer(owner),view,previous));
            return false;
        }
        if (!setup.isDone()) return false;
        var frame = setup.join();
        ready = false;
        if (mc.player.getEyePosition().distanceToSqr(frame.eye) > .04 || mc.level.isEmptyBlock(frame.center.below())
                || !(mc.level.getEntity(frame.id) instanceof RimeLurker mob) || !matches(mob,view)) {
            stable = 0;
            return false;
        }
        int settle = index == 0 ? 56 : 22;
        if (++stable < settle) return false;
        if (stable == settle) {
            if (index == 0) {
                MobPixelCheck.verify(mc,frame.id);
                // The retreat opens the jaw and folds the crest without a slide.
                // Check this additional animation on a detached copy, as in verify().
                var hot = RimeLurker.TYPE.get().create(mc.level);
                var tag = new CompoundTag();
                hot.addAdditionalSaveData(tag);
                tag.putInt("RimeHeat",30);
                hot.readAdditionalSaveData(tag);
                expect(hot.retreating() && !hot.sliding(),"missing retreat pose");
                MobPixelCheck.lurker(mc,hot,"retreat");
            }
            double eye = MobPixelCheck.lurker(mc,mob,view.file);
            if (index == 0) standingEye = eye;
            if (view.strike) expect(standingEye-eye >= 1, "slide did not lower the head");
        }
        ready = true;
        return false;
    }

    private static boolean matches(RimeLurker mob, View view) {
        return mob.isAlive() && !mob.isInvisible() && mob.sliding() == view.strike && mob.fractured() == view.strike
                && Math.abs(Mth.wrapDegrees(mob.yBodyRot-view.yaw)) < 4;
    }

    private static void afterRender(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.getOverlay() != null || mc.level == null) return;
        var view = VIEWS[index];
        if (!(mc.level.getEntity(setup.join().id) instanceof RimeLurker mob) || !matches(mob,view)) return;
        ready = false;
        System.out.println("TAS_CHECK_LURKER_FRAME " + view.file + " yaw=" + mob.yBodyRot
                + " slide=" + mob.sliding() + " fractured=" + mob.fractured() + " tick=" + mc.level.getGameTime());
        var result = new CompletableFuture<Void>();
        saved = result;
        Screenshot.grab(mc.gameDirectory,view.file+".png",mc.getMainRenderTarget(),message -> {
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static Frame prepare(ServerPlayer player, View view, Frame previous) {
        var world = player.serverLevel();
        var center = previous == null ? player.chunkPosition().getBlockAt(8,224,8) : previous.center;
        if (previous == null) {
            player.setGameMode(GameType.SPECTATOR);
            world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,world.getServer());
            world.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(0,world.getServer());
            world.setWeatherParameters(6000,0,false,false);
            world.setDayTime(4200);
            world.updateSkyBrightness();
            ridge(world,center);
        }
        RimeLurker mob = previous == null ? null : (RimeLurker)world.getEntity(previous.id);
        if (previous != null) expect(mob != null && mob.isAlive(),"lost staged lurker");
        if (mob == null) {
            mob = RimeLurker.TYPE.get().create(world);
            mob.setPersistenceRequired();
            mob.setNoAi(true);
            mob.moveTo(center.getX()+.5,center.getY(),center.getZ()+.5,view.yaw,0);
            mob.setYBodyRot(view.yaw);
            mob.setYHeadRot(view.yaw);
            expect(world.addFreshEntity(mob),"could not spawn lurker");
        } else {
            if (view.strike) {
                var tag = new CompoundTag();
                mob.addAdditionalSaveData(tag);
                tag.putInt("RimeSlide",7);
                tag.putInt("RimeFracture",60);
                mob.readAdditionalSaveData(tag);
                expect(mob.sliding() && mob.fractured(),"strike pose not restored");
            }
            mob.setYRot(view.yaw);
            mob.setYBodyRot(view.yaw);
            mob.setYHeadRot(view.yaw);
        }
        var eye = center.getBottomCenter().add(0,view.height,view.distance);
        float pitch = (float)Math.toDegrees(Math.atan2(view.height-view.aim,view.distance));
        player.teleportTo(world,eye.x,eye.y-player.getEyeHeight(),eye.z,180,pitch);
        return new Frame(center,mob.getId(),eye);
    }

    private static void ridge(ServerLevel world, BlockPos center) {
        // Keep a level snow apron around the subject. Dark rock behind the crest
        // makes its outline readable against the ice on either side.
        for (int x=-8;x<=7;x++) for (int z=-8;z<=6;z++) {
            int variation = Math.floorMod(23*x+37*z+x*z,17);
            int height = z < -3 ? (-z-3)*2 + variation%3 : Math.abs(x)>4 ? Math.abs(x)-4 : 0;
            for (int y=-1;y<height;y++) {
                var block = y==height-1 ? Blocks.SNOW_BLOCK
                        : Math.abs(x)>3 && variation<10 ? Blocks.PACKED_ICE
                        : variation<6 ? Blocks.ANDESITE : Blocks.TUFF;
                world.setBlock(center.offset(x,y,z),block.defaultBlockState(),2);
            }
        }
    }
}
