package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import com.mojang.blaze3d.platform.NativeImage;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.souls.SoulOrb;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.model.data.ModelData;

/** A vanilla block palette plus two mod subjects. Inspect the framebuffer, not render events. */
final class CullingCheck {
    private static final int FOV = 42;
    private static final BlockPos BOARD = new BlockPos(-184, 198, 264);
    private static final BlockPos NEST = BOARD.above(40);
    private static final BlockPos PERCH = NEST.above(30);
    private enum View {
        FRONT(0, 8), WEST(-8, 8), EAST(8, 8), WALL_OFF(0, 8), WALL(0, 8), RELOAD(0, 8),
        REVEAL(0, 8), DRAKE(0, 14), TURN(10, 10), GUARDIAN(0, 9);

        final int dx, dz;
        final Vec3 eye;
        final float yaw;
        View(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
            this.eye = (dragon() ? NEST.getBottomCenter().add(0, 2, 0)
                    : dz == 9 ? PERCH.getCenter() : BOARD.getCenter()).add(dx, 0, dz);
            this.yaw = (float)Math.toDegrees(Math.atan2(dx, -dz));
        }
        boolean dragon() { return dz >= 10; }
    }

    private static final View[] VIEWS = View.values();
    private static CompletableFuture<Integer> target;
    private static CompletableFuture<Void> reload;
    private static long reloadStart;
    private static int index, stable, elapsed, oldFov;
    private static double oldFovScale;
    private static CameraType oldCamera;
    private static boolean hidden;
    private static String profile;

    static boolean tick(Minecraft mc) {
        if (mc.screen != null || mc.getOverlay() != null || mc.player.tickCount < 25) return false;
        if (oldCamera == null) {
            String mods = System.getProperty("the_ancient_souls.expectedMods", "");
            for (String id : mods.split(",")) if (!id.isBlank()) expect(ModList.get().isLoaded(id), "missing " + id);
            profile = mods.isBlank() ? "tas" : mods.replace(',', '+');
            oldCamera = mc.options.getCameraType();
            oldFov = mc.options.fov().get();
            oldFovScale = mc.options.fovEffectScale().get();
            hidden = mc.options.hideGui;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.fov().set(FOV);
            // Spectator flight otherwise widens the world projection by ten percent.
            mc.options.fovEffectScale().set(0.0);
            mc.options.hideGui = true;
            mc.getWindow().setWindowed(1280, 720);
        }
        mc.getToasts().clear();
        var view = VIEWS[index];
        if (view == View.RELOAD) {
            if (reload == null) {
                reloadStart = System.nanoTime();
                reload = mc.reloadResourcePacks();
                return false;
            }
            if (!reload.isDone()) return false;
            reload.join();
            if (target == null) System.out.println("TAS_CULL_RELOAD profile=" + profile
                    + " loadAndFadeMs=" + (System.nanoTime() - reloadStart) / 1000000);
        }
        mc.options.hideGui = view != View.WALL && view != View.RELOAD;
        expect(++elapsed < 260, "culling setup timed out " + view);
        if (target == null) {
            var server = mc.getSingleplayerServer();
            var owner = mc.player.getUUID();
            target = server.submit(() -> prepare(server.getPlayerList().getPlayer(owner), view));
            return false;
        }
        if (!target.isDone()) return false;
        var subject = mc.level.getEntity(target.join());
        if (mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(view.eye) > .01
                || (view == View.GUARDIAN ? !(subject instanceof Phantom phantom) || phantom.getPhantomSize() != 4
                    || !GuardianIdentity.isGuardian(phantom)
                    : view.dragon() ? !(subject instanceof RedcragDrake dragon) || dragon.isBaby()
                    : !(subject instanceof SoulOrb) || !mc.level.getBlockState(BOARD).is(Blocks.SPRUCE_LEAVES))) {
            stable = 0;
            return false;
        }
        // Allow lighting, chunk meshes, mod visibility caches and flame particles to settle.
        if (++stable < 40 || stable % 5 != 0 || !capture(mc, view)) return false;
        if (view == View.WALL || view == View.RELOAD) relics(mc, view);
        target = null;
        elapsed = stable = 0;
        if (++index < VIEWS.length) return false;
        mc.options.setCameraType(oldCamera);
        mc.options.fov().set(oldFov);
        mc.options.fovEffectScale().set(oldFovScale);
        mc.options.hideGui = hidden;
        System.out.println("TAS_CULL_OK profile=" + profile + " board=3 adult=2 wall=3 reveal=1 guardian=1");
        return true;
    }

    private static void relics(Minecraft mc, View view) {
        for (var item : java.util.List.of(Bosses.FROST, Bosses.EMBER, Bosses.WIND)) {
            var key = BuiltInRegistries.ITEM.getKey(item.get());
            var model = mc.getItemRenderer().getModel(item.toStack(), mc.level, null, 0);
            expect(model != mc.getModelManager().getMissingModel(), "missing relic " + key);
            var faces = model.getQuads(null, null, RandomSource.create(77113), ModelData.EMPTY, null);
            var sprite = key.withPrefix("item/materials/");
            expect(!faces.isEmpty() && faces.stream().allMatch(face -> sprite.equals(face.getSprite().contents().name())),
                    "wrong relic sprite " + sprite);
            System.out.println("TAS_CULL_RELIC view=" + view + " sprite=" + sprite + " faces=" + faces.size());
        }
    }

    private static int prepare(ServerPlayer player, View view) {
        var world = player.serverLevel();
        player.setGameMode(GameType.SPECTATOR);
        if (view == View.FRONT) {
            world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
            world.setWeatherParameters(6000, 0, false, false);
            world.setDayTime(6000);
            world.updateSkyBrightness();
            // The two-tone backdrop must remain visible through the glass, but take on its red tint.
            for (var pos : BlockPos.betweenClosed(BOARD.offset(-12, -4, -3), BOARD.offset(12, 4, -3))) {
                var block = pos.getY() > BOARD.getY() ? Blocks.WHITE_CONCRETE : Blocks.BLACK_CONCRETE;
                world.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            world.setBlock(BOARD.west(2), Blocks.RED_STAINED_GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(BOARD, Blocks.SPRUCE_LEAVES.defaultBlockState()
                    .setValue(LeavesBlock.PERSISTENT, true), Block.UPDATE_CLIENTS);
            world.setBlockAndUpdate(BOARD.east(2), Blocks.ACACIA_FENCE.defaultBlockState());
            world.setBlockAndUpdate(BOARD.east(3), Blocks.ACACIA_FENCE.defaultBlockState());
            SoulOrb.drop(world, BOARD.above(2).getCenter(), 11);
        }
        if (view == View.WALL_OFF || view == View.REVEAL) {
            var material = view == View.WALL_OFF ? Blocks.BLACK_CONCRETE : Blocks.AIR;
            for (var pos : BlockPos.betweenClosed(BOARD.offset(-1, 1, 2), BOARD.offset(1, 3, 2)))
                world.setBlock(pos, material.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        if (view == View.GUARDIAN) {
            // Static rendering fixture with the End guardian's size and synced identity.
            // Only the central pillar occludes its body, leaving both wings exposed.
            for (var pos : BlockPos.betweenClosed(PERCH.offset(-5, -4, -3), PERCH.offset(5, 4, -3)))
                world.setBlock(pos, Blocks.WHITE_CONCRETE.defaultBlockState(), Block.UPDATE_CLIENTS);
            for (int y = -3; y <= 3; y++)
                world.setBlock(PERCH.offset(0, y, 2), Blocks.RED_CONCRETE.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(PERCH.above(6), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            var guardian = EntityType.PHANTOM.create(world);
            guardian.setPhantomSize(4);
            guardian.addTag("the_ancient_souls:boss");
            guardian.setNoAi(true);
            guardian.setNoGravity(true);
            guardian.setPersistenceRequired();
            guardian.moveTo(PERCH.getCenter(), 0, 0);
            guardian.setYBodyRot(0);
            guardian.setYHeadRot(0);
            expect(world.addFreshEntity(guardian), "could not stage winged guardian");
            player.teleportTo(world, view.eye.x, view.eye.y - player.getEyeHeight(), view.eye.z, view.yaw, 0);
            return guardian.getId();
        }
        if (view == View.DRAKE) {
            for (var pos : BlockPos.betweenClosed(NEST.offset(-8, -1, -6), NEST.offset(8, -1, 6)))
                world.setBlock(pos, Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            var dragon = RedcragDrake.TYPE.get().create(world);
            dragon.moveTo(NEST.getX() + .5, NEST.getY(), NEST.getZ() + .5, -90, 0);
            dragon.setYBodyRot(-90);
            dragon.setYHeadRot(-90);
            dragon.bindNest(NEST, false);
            dragon.setNoAi(true);
            dragon.setPersistenceRequired();
            expect(world.addFreshEntity(dragon), "could not stage adult drake");
        }
        player.teleportTo(world, view.eye.x, view.eye.y - player.getEyeHeight(), view.eye.z, view.yaw, 0);
        return view.dragon() ? world.getEntitiesOfClass(RedcragDrake.class, new AABB(NEST).inflate(3)).getFirst().getId()
                : world.getEntitiesOfClass(SoulOrb.class, new AABB(BOARD.above(2))).getFirst().getId();
    }

    @FunctionalInterface
    private interface ColorTest { boolean matches(int red, int green, int blue); }

    // Project a patch in world units using the fixed horizontal first-person camera.
    // The same patches and cutoffs apply to both vanilla rendering and all optional profiles.
    private record Frame(NativeImage image, View view) {
        int percent(double x, double y, double z, double halfWidth, double halfHeight, ColorTest color) {
            double distance = Math.hypot(view.dx, view.dz);
            double depth = distance - (x * view.dx + z * view.dz) / distance;
            double scale = image.getHeight() / (2 * Math.tan(Math.toRadians(FOV / 2.0)) * depth);
            int cx = (int)Math.round(image.getWidth() / 2.0 + (x * view.dz - z * view.dx) / distance * scale);
            int cy = (int)Math.round(image.getHeight() / 2.0 - y * scale);
            int w = (int)(halfWidth * scale), h = (int)(halfHeight * scale);
            expect(w > 0 && h > 0 && cx >= w && cy >= h && cx + w < image.getWidth()
                    && cy + h < image.getHeight(), "culling sample outside frame " + view);
            int hits = 0;
            for (int j = cy - h; j <= cy + h; j++) for (int i = cx - w; i <= cx + w; i++) {
                int pixel = image.getPixelRGBA(i, j);
                if (color.matches(pixel & 255, pixel >> 8 & 255, pixel >> 16 & 255)) hits++;
            }
            return 100 * hits / ((2 * w + 1) * (2 * h + 1));
        }

        int face(int side) {
            double x = side * .5, z = side == 0 ? .5 : 0;
            int top = percent(-2 + x, .37, z, .10, .07, (r,g,b) -> r > g + 14 && r > b + 14 && g > 54);
            int bottom = percent(-2 + x, -.25, z, .10, .10, (r,g,b) -> r > g + 14 && r > b + 14 && g <= 54);
            int leaves = percent(x, 0, z, .14, .36, (r,g,b) -> g > r + 5 && g > b + 2);
            int post = percent(2 + x / 4, 0, z / 4, .04, .34, (r,g,b) -> r > g + 22 && g > b + 8);
            System.out.println("TAS_CULL_FACE profile=" + profile + " view=" + view + " side=" + side
                    + " glassLight=" + top + " glassDark=" + bottom + " leaves=" + leaves + " post=" + post);
            return Math.min(Math.min(top, bottom), Math.min(leaves, post));
        }
    }

    private static boolean capture(Minecraft mc, View view) {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var frame = new Frame(image, view);
            boolean passed;
            if (view == View.GUARDIAN) {
                ColorTest wing = (r,g,b) -> b > r + 8 && b > g && r < 125;
                int left = frame.percent(-1.35, .5, 0, .59, 1.5, wing);
                int right = frame.percent(1.35, .5, 0, .59, 1.5, wing);
                int pillar = frame.percent(0, 0, 2, .25, .6, (r,g,b) -> r > g + 30 && r > b + 20);
                System.out.println("TAS_CULL_GUARDIAN profile=" + profile + " left=" + left
                        + " right=" + right + " pillar=" + pillar);
                passed = left >= 1 && right >= 1 && pillar >= 90;
            } else if (view == View.WALL_OFF || view == View.WALL || view == View.RELOAD) {
                int wall = frame.percent(.4, 1.5, 2, .10, .10, (r,g,b) -> r < 45 && g < 45 && b < 45);
                int glint = frame.percent(0, 2, 0, .095, .095, (r,g,b) -> g > 110 && b > 110 && g > r + 55);
                System.out.println("TAS_CULL_HINT profile=" + profile + " view=" + view
                        + " wall=" + wall + " glint=" + glint);
                passed = wall >= 95 && (view == View.WALL_OFF ? glint == 0 : glint >= 1);
            } else if (view.dragon()) {
                ColorTest scales = (r,g,b) -> r > 35 && r > g + 20 && r > b + 12;
                int chest = frame.percent(0, 0, 0, 1.25, 1.25, scales);
                int neck = frame.percent(2.5, .5, 0, .95, 1.2, scales);
                System.out.println("TAS_CULL_DRAKE profile=" + profile + " view=" + view + " chest=" + chest + " neck=" + neck);
                passed = chest >= 5 && neck >= 2;
            } else {
                int visible = frame.face(0);
                if (view.dx != 0) visible = Math.min(visible, frame.face(Integer.signum(view.dx)));
                int rail = frame.percent(2.5, .34375, 0, .10, .045, (r,g,b) -> r > g + 22 && g > b + 8);
                int flame = frame.percent(0, 2, 0, .14, .14, (r,g,b) -> g > 95 && g > r + 45 && b > r + 45);
                System.out.println("TAS_CULL_BOARD profile=" + profile + " view=" + view + " rail=" + rail + " flame=" + flame);
                passed = visible >= 15 && rail >= 30 && flame >= 1;
            }
            if (!passed && stable < 75) return false;
            var out = Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
            String file = "culling_" + profile + "_" + view + ".png";
            image.writeToFile(out.resolve(file));
            expect(passed, "missing culling pixels in " + file);
            System.out.println("TAS_CULL_VIEW " + file);
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
