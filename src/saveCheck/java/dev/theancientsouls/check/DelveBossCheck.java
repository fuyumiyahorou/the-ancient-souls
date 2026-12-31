package dev.theancientsouls.check;

import dev.theancientsouls.delve.DelveBoss;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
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

/** Nine staged views. The alternate pose is set on the server, then checked on the rendered client mob. */
public final class DelveBossCheck {
    record Subject(String name, double aim, double distance, double rise, float windupYaw) {}
    private static final Subject[] DELVE = {
            new Subject("stone_gaoler", 1.32, 6.6, .38, -32),
            new Subject("furnace_priest", 1.42, 6.7, .38, -32),
            new Subject("star_weaver", 1.02, 5.6, .95, -32)
    };
    private record Frame(int id, BlockPos center, Vec3 eye, String name, float yaw, boolean windup) {}
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;
    private static CameraType camera;
    private static int index, fov, ticks, stable;
    private static boolean hidden, ready;
    private static double gamma;

    public static boolean tick(Minecraft mc) {
        return tick(mc, DELVE, 1);
    }

    static boolean tick(Minecraft mc, Subject[] subjects, int firstRank) {
        if (mc.screen != null || mc.getOverlay() != null) return false;
        if (camera == null) {
            if (mc.player.tickCount < 25) return false;
            camera = mc.options.getCameraType();
            fov = mc.options.fov().get();
            gamma = mc.options.gamma().get();
            hidden = mc.options.hideGui;
            mc.getWindow().setWindowed(1280, 720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(32);
            NeoForge.EVENT_BUS.addListener(DelveBossCheck::capture);
        }
        mc.getToasts().clear();
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            ticks = stable = 0;
            if (++index == 3 * subjects.length) {
                mc.options.setCameraType(camera);
                mc.options.hideGui = hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println((firstRank == 1 ? "TAS_DELVE_BOSS_OK" : "TAS_REALM_BOSS_OK")
                        + " shots=" + index + " staged=true");
                return true;
            }
        }
        expect(++ticks < 400, "delve frame timeout " + index + " stable=" + stable);
        if (ticks == 1) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            var previous = setup == null ? null : setup.join();
            int shot = index;
            setup = server.submit(() -> prepare(server.getPlayerList().getPlayer(id), shot, previous,
                    subjects[shot / 3], firstRank + shot / 3));
            return false;
        }
        if (!setup.isDone()) return false;
        var frame = setup.join();
        ready = false;
        if (mc.player.getEyePosition().distanceToSqr(frame.eye) > .04 || mc.level.isEmptyBlock(frame.center.below())
                || !(mc.level.getEntity(frame.id) instanceof DelveBoss boss) || !matches(boss, frame)) {
            stable = 0;
            return false;
        }
        int settle = index == 0 ? 52 : 18;
        if (++stable < settle) return false;
        if (stable == settle) {
            if (index % 3 == 0) MobPixelCheck.verify(mc, frame.id);
            if (frame.windup) MobPixelCheck.alternate(mc, boss);
        }
        ready = true;
        return false;
    }

    private static boolean matches(DelveBoss boss, Frame frame) {
        return boss.isAlive() && !boss.isInvisible() && (boss.windup() > 0) == frame.windup
                && (boss.getHealth() < boss.getMaxHealth() * .5f) == frame.windup
                && Math.abs(Mth.wrapDegrees(boss.yBodyRot - frame.yaw)) < 4;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.getOverlay() != null || mc.level == null) return;
        var frame = setup.join();
        if (!(mc.level.getEntity(frame.id) instanceof DelveBoss boss) || !matches(boss, frame)) return;
        ready = false;
        System.out.println("TAS_DELVE_FRAME " + frame.name + " yaw=" + boss.yBodyRot
                + " windup=" + boss.windup() + " health=" + boss.getHealth() + "/" + boss.getMaxHealth());
        var result = new CompletableFuture<Void>();
        saved = result;
        Screenshot.grab(mc.gameDirectory, frame.name + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static Frame prepare(ServerPlayer player, int shot, Frame previous, Subject subject, int rank) {
        var world = player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(world.getServer().getWorldData().getLevelName()), "foreign save");
        var center = previous == null ? player.chunkPosition().getBlockAt(8, 248, 8) : previous.center;
        if (previous == null) {
            player.setGameMode(GameType.SPECTATOR);
            world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
            world.setWeatherParameters(6000, 0, false, false);
            world.setDayTime(4400);
            world.updateSkyBrightness();
            gallery(world, center);
        }
        int pose = shot % 3;
        String file = subject.name + (pose == 0 ? "" : pose == 1 ? "_turn" : "_windup");
        float yaw = pose == 0 ? 25 : pose == 1 ? -88 : subject.windupYaw;
        var boss = previous == null ? null : (DelveBoss) world.getEntity(previous.id);
        if (previous != null) expect(boss != null && boss.isAlive(), "lost boss " + previous.name);
        if (pose == 0) {
            if (boss != null) boss.discard();
            boss = DelveBoss.create(world, rank);
            expect(boss != null && BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType()).getPath().equals(subject.name),
                    "wrong boss " + subject.name);
            boss.setHome(center);
            boss.setPersistenceRequired();
            boss.setNoAi(true);
            if (rank == 6) boss.setNoGravity(true);
            boss.moveTo(center.getX() + .5, center.getY() + (rank == 6 ? .8 : 0), center.getZ() + .5, yaw, 0);
        }
        boss.setYRot(yaw);
        boss.setYBodyRot(yaw);
        boss.setYHeadRot(yaw);
        if (pose == 2) {
            boss.setHealth(boss.getMaxHealth() * .4f);
            boss.setWindup(10);
        }
        if (pose == 0) expect(world.addFreshEntity(boss), "cannot stage " + file);
        double distance = subject.distance + (pose == 0 ? 0 : .4);
        double rise = subject.rise;
        var eye = center.getBottomCenter().add(0, subject.aim + rise, distance);
        player.teleportTo(world, eye.x, eye.y - player.getEyeHeight(), eye.z, 180,
                (float) Math.toDegrees(Math.atan2(rise, distance)));
        return new Frame(boss.getId(), center, eye, file, yaw, pose == 2);
    }

    private static void gallery(ServerLevel world, BlockPos center) {
        for (int x = -8; x < 8; x++) for (int z = -7; z < 8; z++) {
            boolean rim = Math.max(Math.abs(x), Math.abs(z)) == 4;
            var floor = rim ? Blocks.POLISHED_TUFF : Blocks.TUFF_BRICKS;
            world.setBlock(center.offset(x, -1, z), floor.defaultBlockState(), 2);
            if (z != -6 && !(z == -5 && Math.abs(x) == 4)) continue;
            for (int y = 0; y <= 7; y++) {
                var block = z == -6 ? Blocks.POLISHED_DEEPSLATE : y == 2 ? Blocks.OCHRE_FROGLIGHT
                        : y == 1 || y == 3 ? Blocks.CHISELED_TUFF : Blocks.TUFF_BRICKS;
                world.setBlock(center.offset(x, y, z), block.defaultBlockState(), 2);
            }
        }
    }
}
