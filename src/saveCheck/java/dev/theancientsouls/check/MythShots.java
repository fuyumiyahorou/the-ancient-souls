package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.ecology.Mistkirin;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.ecology.Tidecoil;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Staged portraits in the disposable myths world. Flight comes from the live server AI. */
final class MythShots {
    private enum View {
        NEST("redcrag_drake", 38, 6.6, 2.12, 1.08, 47),
        FLIGHT("redcrag_drake_flight", 32, 8.1, 12.2, 1.32, 0),
        ORBIT("redcrag_drake_orbit", 32, 9.2, 5.2, 1.24, 0),
        CIRCLE("redcrag_drake_circle", 55, 9.2, 5.2, 1.16, 0),
        DIVE("redcrag_drake_dive", 37, 9.2, 5.2, 1.12, 0),
        REEF("tidecoil", 34, 3.75, 1.06, .48, 21),
        REEF_SIDE("tidecoil_turn", 42, 4.35, 1.06, .48, 85),
        GROVE("mistkirin", 35, 4.65, 1.47, 1.08, -16),
        GROVE_SIDE("mistkirin_turn", 38, 4.65, 1.47, 1.08, -83);

        final String file;
        final int fov;
        final double distance, eye, aim;
        final float yaw;

        View(String file, int fov, double distance, double eye, double aim, float yaw) {
            this.file = file;
            this.fov = fov;
            this.distance = distance;
            this.eye = eye;
            this.aim = aim;
            this.yaw = yaw;
        }

        boolean underwater() { return this == REEF || this == REEF_SIDE; }
        boolean flying() { return this == FLIGHT || this == ORBIT || this == CIRCLE || this == DIVE; }
        boolean second() { return flying() || this == REEF_SIDE || this == GROVE_SIDE; }
    }

    private record Frame(BlockPos center, int subject, Vec3 eye) {}
    private static final View[] VIEWS = View.values();
    private static int index, elapsed, stable, fov;
    private static boolean ready, hidden;
    private static double gamma;
    private static CameraType camera;
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;

    static boolean tick(Minecraft mc) {
        if (mc.screen != null || mc.getOverlay() != null) return false;
        if (camera == null) {
            if (++elapsed < 25) return false;
            camera = mc.options.getCameraType();
            gamma = mc.options.gamma().get();
            fov = mc.options.fov().get();
            hidden = mc.options.hideGui;
            mc.getWindow().setWindowed(1280, 720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            mc.options.gamma().set(.85);
            NeoForge.EVENT_BUS.addListener(MythShots::afterRender);
        }
        mc.getToasts().clear();
        expect(++elapsed < 550, "myth shot timeout " + VIEWS[index] + " stable=" + stable);
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            elapsed = stable = 0;
            if (++index == VIEWS.length) {
                mc.options.setCameraType(camera);
                mc.options.hideGui = hidden;
                mc.options.fov().set(fov);
                mc.options.gamma().set(gamma);
                System.out.println("TAS_CHECK_MYTHS staged=true shots=" + index + " flight=server_ai");
                return true;
            }
            if (!VIEWS[index].second()) setup = null;
        }
        View view = VIEWS[index];
        if (setup == null || elapsed == 0 && (!view.flying() || view == View.FLIGHT)) {
            var server = mc.getSingleplayerServer();
            var owner = mc.player.getUUID();
            var previous = setup == null ? null : setup.join();
            mc.options.fov().set(view.fov);
            setup = server.submit(() -> prepare(server.getPlayerList().getPlayer(owner), view, previous));
            return false;
        }
        if (!setup.isDone()) return false;
        var frame = setup.join();
        ready = false;
        if (mc.player.getEyePosition().distanceToSqr(frame.eye) > .04
                || !(mc.level.getEntity(frame.subject) instanceof Mob subject) || !subject.isAlive()
                || mc.level.isEmptyBlock(frame.center.below())) {
            stable = 0;
            return false;
        }
        if (view.underwater() && (!mc.player.isUnderWater() || !subject.isInWater())) {
            stable = 0;
            return false;
        }
        if (view.flying()) {
            // Follow the flight with the spectator's view only, never move or pose the dragon.
            var dragon = (RedcragDrake)subject;
            var delta = dragon.position().add(0, view.aim, 0).subtract(mc.player.getEyePosition());
            mc.player.setYRot(mc.player.yRotO = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z)));
            mc.player.setXRot(mc.player.xRotO = (float)Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance())));
            int angle = (int)Math.round(Math.toDegrees(2 * Math.atan(2.45 / delta.length())));
            if (view == View.CIRCLE || view == View.DIVE) {
                var impact = frame.center.getBottomCenter().add(-10, .6, 7);
                var fromEye = dragon.position().add(0, 1, 0).lerp(impact, .32).subtract(mc.player.getEyePosition());
                mc.player.setYRot(mc.player.yRotO = (float)Math.toDegrees(Math.atan2(-fromEye.x, fromEye.z)));
                mc.player.setXRot(mc.player.xRotO = (float)Math.toDegrees(Math.atan2(-fromEye.y, fromEye.horizontalDistance())));
                angle = view == View.CIRCLE ? 77 : 65;
            }
            if (view == View.ORBIT && (dragon.getY() < frame.center.getY()+5 ||
                    Math.abs(Mth.wrapDegrees(dragon.yBodyRot)) > 30)) return false;
            if (view == View.CIRCLE && !dragon.circling()) return false;
            if (view == View.DIVE && !dragon.diving()) return false;
            mc.options.fov().set(Mth.clamp(angle, 30, 55));
            if (!dragon.airborne() || dragon.onGround() || dragon.getY() < frame.center.getY() + 2) {
                stable = 0;
                return false;
            }
        } else if (Math.abs(Mth.wrapDegrees(subject.yBodyRot - view.yaw)) > 4) {
            stable = 0;
            return false;
        }
        int settle = view == View.ORBIT ? 3 : view == View.CIRCLE ? 8 : view == View.DIVE ? 9 : view == View.FLIGHT ? 6 : view.second() ? 18 : 56;
        if (++stable < settle) return false;
        if (view == View.NEST) expect(!((RedcragDrake)subject).airborne()
                && Math.abs(subject.getY() - frame.center.getY()) < .05, "drake left the nest");
        if (stable == settle) {
            if (view.second()) MobPixelCheck.alternate(mc, subject);
            else MobPixelCheck.verify(mc, frame.subject);
        }
        ready = true;
        return false;
    }

    // The client can process several ticks before rendering a single frame.
    // Capture only the render target produced after the synchronized pose reached the client.
    private static void afterRender(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.getOverlay() != null || mc.level == null) return;
        var view = VIEWS[index];
        var frame = setup.join();
        if (!(mc.level.getEntity(frame.subject) instanceof Mob subject)) return;
        boolean flying = subject instanceof RedcragDrake dragon && dragon.airborne();
        if (flying != view.flying()) return;
        if (view == View.CIRCLE && !((RedcragDrake)subject).circling()) return;
        if (view == View.DIVE && !((RedcragDrake)subject).diving()) return;
        ready = false;
        System.out.println("TAS_CHECK_MYTH_FRAME " + view.file + " id=" + subject.getId()
                + " uuid=" + subject.getUUID() + " pos=" + subject.position() + " yaw=" + subject.yBodyRot
                + " airborne=" + flying + " aboveFloor=" + (subject.getY() - frame.center.getY())
                + " wet=" + subject.isInWater() + " underwaterCamera=" + mc.player.isUnderWater()
                + " fov=" + mc.options.fov().get() + " tick=" + mc.level.getGameTime());
        var result = new CompletableFuture<Void>();
        saved = result;
        Screenshot.grab(mc.gameDirectory, view.file + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")) {
                System.out.println("TAS_CHECK_MYTH_SAVED " + view.file + ".png");
                result.complete(null);
            } else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static Frame prepare(ServerPlayer player, View view, Frame previous) {
        var world = player.serverLevel();
        player.setGameMode(GameType.SPECTATOR);
        var chunk = player.chunkPosition();
        var center = previous == null ? new BlockPos(chunk.getMinBlockX() + 8, view == View.NEST ? 188 : view == View.REEF ? 224 : 260,
                chunk.getMinBlockZ() + 8) : previous.center;
        var scene = new MythShots(world, center);
        Mob subject;
        if (previous == null) {
            var rules = world.getGameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
            rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, world.getServer());
            world.setWeatherParameters(6000, 0, false, false);
            world.setDayTime(view == View.NEST ? 3800 : view == View.GROVE ? 2700 : 6000);
            world.updateSkyBrightness();
            subject = switch (view) {
                case NEST -> {
                    scene.ridge();
                    var dragon = RedcragDrake.TYPE.get().create(world);
                    dragon.bindNest(center, false);
                    yield dragon;
                }
                case REEF -> {
                    scene.reef();
                    yield Tidecoil.TYPE.get().create(world);
                }
                case GROVE -> {
                    scene.grove();
                    yield Mistkirin.TYPE.get().create(world);
                }
                default -> throw new IllegalStateException("missing first view " + view);
            };
            // Reproduce the original 0.28.0 portraits using the juvenile rig.
            subject.setBaby(true);
            subject.setNoAi(view != View.NEST);
            subject.setPersistenceRequired();
            if (view.underwater()) subject.setNoGravity(true);
            subject.moveTo(center.getX() + .5, center.getY(), center.getZ() + .5, view.yaw, 0);
            subject.setYBodyRot(view.yaw);
            subject.setYHeadRot(view.yaw);
            expect(world.addFreshEntity(subject), "cannot stage " + view);
            System.out.println("TAS_CHECK_MYTH_SITE " + view + " center=" + center + " subject=" + subject.getId());
        } else {
            subject = (Mob)world.getEntity(previous.subject);
            expect(subject != null && subject.isAlive(), "lost subject " + view);
            if (view == View.FLIGHT) scene.hunt((RedcragDrake)subject);
            else {
                subject.setYRot(view.yaw);
                subject.setYBodyRot(view.yaw);
                subject.setYHeadRot(view.yaw);
            }
        }
        // The seven articulated sections extend well behind the serpent's head.
        double offset = view == View.REEF_SIDE ? .94 : view == View.REEF ? .18 : 0;
        var eye = center.getBottomCenter().add(offset, view.eye, view.distance);
        float pitch = (float)Math.toDegrees(Math.atan2(view.eye - view.aim, view.distance));
        player.teleportTo(world, eye.x, eye.y - player.getEyeHeight(), eye.z, 180, pitch);
        return new Frame(center, subject.getId(), eye);
    }

    private final ServerLevel world;
    private final BlockPos center;

    private MythShots(ServerLevel world, BlockPos center) {
        this.world = world;
        this.center = center;
    }

    private void hunt(RedcragDrake dragon) {
        var prey = EntityType.COW.create(world);
        prey.moveTo(center.getX() - 9.5, center.getY(), center.getZ() + 7.5, -125, 0);
        prey.setNoAi(true);
        expect(world.addFreshEntity(prey), "cannot stage wild cow");
        expect(world.canSeeSky(center) && world.canSeeSky(prey.blockPosition()) && !dragon.denWatcher()
                && dragon.nest().equals(center) && dragon.onGround() && !dragon.airborne()
                && dragon.hasLineOfSight(prey) && dragon.canAttack(prey), "no clear open-air hunt");
        dragon.setTarget(prey);
        System.out.println("TAS_CHECK_MYTH_HUNT nest=" + center + " target=" + prey.getUUID()
                + " distance=" + dragon.distanceTo(prey) + " grounded=true openSky=true");
    }

    private void put(int x, int y, int z, Block block) {
        world.setBlock(center.offset(x, y, z), block.defaultBlockState(), 2);
    }

    private void ridge() {
        // Keep a bare apron in front of the nest for the cow and a clear flight corridor.
        for (int x = -32; x <= 22; x++) for (int z = -22; z <= 26; z++) {
            int n = Math.floorMod(37*x + 23*z + x*z, 19);
            int h = z < -5 ? (int)((-z - 5) * (.92 + .34*Math.sin(x*.65)) + n%3) : 0;
            if (Math.abs(x) > 5 && z < -1) h += Math.min(5, Math.abs(x) - 4);
            if (x < -13 || z > 11) h += Math.min(8, Math.max(-13-x, z-11)) + n%3;
            for (int y = -1; y < h; y++) {
                Block rock = n < 4 ? Blocks.TUFF : n < 8 ? Blocks.ANDESITE : Blocks.STONE;
                if (y > 0 && (x + z) % 3 == 0) rock = Blocks.BASALT;
                if (y == h-1 && y > 5 && n%3 != 0) rock = Blocks.SNOW_BLOCK;
                if (h == 0 && n == 13) rock = Blocks.COARSE_DIRT;
                put(x, y, z, rock);
            }
        }
        for (int i = 0; i < 5; i++) {
            put(-5, i, -4, Blocks.SMOOTH_BASALT);
            if (i < 3) put(-4, i, -4, Blocks.BASALT);
            if (i < 4) put(5, i, -3, Blocks.BASALT);
        }
        put(4, 0, -3, Blocks.BONE_BLOCK);
        put(-3, 0, -3, Blocks.BONE_BLOCK);
        put(-3, 0, -4, Blocks.BONE_BLOCK);
    }

    private void reef() {
        // Fill a sealed basin with actual source water. Kelp and lanterns sit behind
        // the animal, leaving a clear lane from the submerged camera to the tail.
        for (int x = -11; x <= 11; x++) for (int z = -11; z <= 8; z++) {
            int n = Math.floorMod(21*x + 11*z + x*z, 17);
            int h = -3;
            if (z <= -5 || Math.abs(x) >= 6) h += (Math.max(-z, Math.abs(x)) - 4) * (2 + n%2) / 2;
            if (Math.abs(x) == 11 || z == -11 || z == 8) h = 7;
            // The sand and gravel need solid support after the first scheduled tick.
            for (int y = -4; y <= 7; y++) {
                Block block = y > h ? Blocks.WATER : n < 6 ? Blocks.TUFF : Blocks.DEEPSLATE;
                if (y == h && h < -1) block = n < 6 ? Blocks.GRAVEL : n < 9 ? Blocks.CLAY : Blocks.SAND;
                put(x, y, z, block);
            }
            if (h == 7) continue;
            if (z < -3 && n == 5) {
                int top = Math.min(6, h + 3 + Math.abs(x)%4);
                for (int y = h + 1; y < top; y++) put(x, y, z, Blocks.KELP_PLANT);
                put(x, top, z, Blocks.KELP);
            } else if (n < 4) put(x, h+1, z, Blocks.SEAGRASS);
            else if (z <= -4 && n == 7) put(x, h+1, z, Blocks.SEA_PICKLE);
        }
        for (int side : new int[]{-1, 1}) {
            put(3*side, -2, -4, Blocks.PRISMARINE);
            put(3*side, -1, -4, Blocks.TUBE_CORAL_BLOCK);
            put(3*side, 0, -4, Blocks.TUBE_CORAL);
            put(4*side, -2, -4, Blocks.PRISMARINE);
            put(4*side, -1, -4, Blocks.BRAIN_CORAL);
            put(2*side, -3, 2, Blocks.SEA_LANTERN);
        }
        put(0, 4, 1, Blocks.SEA_LANTERN);
    }

    private void grove() {
        for (int x = -12; x <= 12; x++) for (int z = -13; z <= 7; z++) {
            int n = Math.floorMod(29*x + 37*z + x*z, 23);
            int h = z < -6 ? (-z - 5)/3 : 0;
            for (int y = -1; y < h; y++) {
                put(x, y, z, y < h-1 ? Blocks.DIRT : n < 4 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK);
            }
            if (Math.abs(x) <= 1 && Math.abs(z) <= 2) continue;
            if (n < 10) world.setBlock(center.offset(x, h, z),
                    Blocks.PINK_PETALS.defaultBlockState().setValue(PinkPetalsBlock.AMOUNT, 1 + n%4), 2);
            else if (n < 15 && (z < 0 || Math.abs(x) >= 3)) put(x, h, z, Blocks.SHORT_GRASS);
            else if (n == 16 && z < 0) put(x, h, z, Blocks.LILY_OF_THE_VALLEY);
        }
        cherry(-4, -3, 5);
        cherry(3, -4, 6);
        cherry(-1, -8, 7);
        cherry(7, -7, 6);
        cherry(-8, -6, 6);
        for (int side : new int[]{-1, 1}) {
            put(side*3, 0, -2, Blocks.MOSSY_COBBLESTONE);
            put(side*4, 0, -2, Blocks.MOSS_BLOCK);
            put(side*4, 1, -2, Blocks.FERN);
        }
    }

    private void cherry(int x, int z, int height) {
        var leaves = Blocks.CHERRY_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int side : new int[]{-1, 1}) {
            for (int u = -2; u <= 2; u++) for (int v = -2; v <= 2; v++) {
                if (Math.abs(u) + Math.abs(v) > 3) continue;
                int rim = Math.max(Math.abs(u), Math.abs(v)) == 2 ? 1 : 0;
                int branch = height + (side > 0 ? 0 : -1);
                for (int y = branch - 1 - rim; y <= branch + 1 - rim; y++) {
                    world.setBlock(center.offset(x + side*2 + u, y, z + v), leaves, 2);
                }
            }
            for (int i = 1; i <= 2; i++) put(x + side*i, height - 3 + i, z, Blocks.CHERRY_LOG);
        }
        for (int y = 0; y < height; y++) put(x, y, z, Blocks.CHERRY_LOG);
    }
}
