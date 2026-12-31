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
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Disposable scale studies. Adult, young and ordinary iron-clad armor stand share one depth plane. */
final class MythScaleShots {
    private enum Shot {
        // Eye positions relative to the adult's feet. The side view of the serpent
        // is centred between the muzzle and the end of its articulated tail.
        RIDGE("redcrag_drake_scale", 34, 3.5, 4.3, 20, 2.15),
        DRAGON("redcrag_drake_adult", 34, -.6, 3.65, 14, 2.15),
        WINGS("redcrag_drake_adult_flight", 37, 0, 18, 16.5, 9.5),
        DIVE("redcrag_drake_adult_dive", 37, -19, 7.8, 6, 5.3),
        REEF("tidecoil_scale", 41, -1.15, 2.85, 18.5, 1.0),
        SERPENT("tidecoil_adult", 39, -4.35, 2.65, 14.7, 1.0),
        GROVE("mistkirin_scale", 38, 2.2, 2.75, 9.9, 1.9),
        KIRIN("mistkirin_adult", 35, 0, 2.45, 8.45, 2.0);

        final String file;
        final int fov;
        final Vec3 eye;
        final double aim;

        Shot(String file, int fov, double x, double y, double z, double aim) {
            this.file = file;
            this.fov = fov;
            eye = new Vec3(x, y, z);
            this.aim = aim;
        }

        boolean pair() { return this == RIDGE || this == REEF || this == GROVE; }
        boolean wet() { return this == REEF || this == SERPENT; }
        boolean flight() { return this == WINGS || this == DIVE; }
    }

    private record Frame(BlockPos base, int adult, int young, int stand, Vec3 eye) {}
    private static final Shot[] SHOTS = Shot.values();
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;
    private static CameraType camera;
    private static int index, elapsed, stable, oldFov;
    private static boolean ready, hidden;
    private static double gamma;

    static boolean tick(Minecraft mc) {
        if (mc.screen != null || mc.getOverlay() != null) return false;
        if (camera == null) {
            if (++elapsed < 25) return false;
            camera = mc.options.getCameraType();
            oldFov = mc.options.fov().get();
            gamma = mc.options.gamma().get();
            hidden = mc.options.hideGui;
            mc.getWindow().setWindowed(1280, 720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            mc.options.gamma().set(.85);
            NeoForge.EVENT_BUS.addListener(MythScaleShots::afterRender);
        }
        mc.getToasts().clear();
        expect(++elapsed < 500, "scale timeout " + SHOTS[index] + " stable=" + stable);
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            elapsed = stable = 0;
            if (++index == SHOTS.length) {
                mc.options.setCameraType(camera);
                mc.options.fov().set(oldFov);
                mc.options.gamma().set(gamma);
                mc.options.hideGui = hidden;
                System.out.println("TAS_CHECK_SCALE shots=" + index + " pairs=3 reference=minecraft:armor_stand staged=true");
                return true;
            }
        }
        Shot shot = SHOTS[index];
        if (setup == null || elapsed == 0) {
            Frame previous = shot.pair() ? null : setup.join();
            mc.options.fov().set(shot.fov);
            var server = mc.getSingleplayerServer();
            var owner = mc.player.getUUID();
            setup = server.submit(() -> prepare(server.getPlayerList().getPlayer(owner), shot, previous));
            return false;
        }
        if (!setup.isDone()) return false;
        var frame = setup.join();
        ready = false;
        if (mc.player.getEyePosition().distanceToSqr(frame.eye) > .04
                || !(mc.level.getEntity(frame.adult) instanceof Mob adult) || !adult.isAlive() || adult.isBaby()
                || mc.level.isEmptyBlock(frame.base.below()) || !matches(mc, shot, frame, adult)) {
            stable = 0;
            return false;
        }
        int wait = shot.flight() ? 1 : shot.pair() ? 60 : 26;
        if (++stable < wait) return false;
        if (stable == wait) {
            if (shot.pair()) {
                MobPixelCheck.verify(mc, frame.adult);
                MobPixelCheck.verify(mc, frame.young);
            } else MobPixelCheck.alternate(mc, adult);
        }
        ready = true;
        return false;
    }

    private static boolean matches(Minecraft mc, Shot shot, Frame frame, Mob adult) {
        if (shot.flight()) {
            var dragon = (RedcragDrake)adult;
            if (!dragon.airborne() || dragon.onGround()) return false;
            double height = dragon.getY() - frame.base.getY();
            // Hold the same camera over the climbing dragon. The later camera sees
            // the dive across the frame, including the marked prey on the ground.
            if (shot == Shot.DIVE) return dragon.diving() && height <= 5.8 && height >= 2.25;
            if (height < 6.9 || dragon.diving()) return false;
            var aim = dragon.position().add(0, 2, 0).subtract(frame.eye);
            mc.player.setYRot(mc.player.yRotO = (float)Math.toDegrees(Math.atan2(-aim.x, aim.z)));
            mc.player.setXRot(mc.player.xRotO = (float)Math.toDegrees(Math.atan2(-aim.y, aim.horizontalDistance())));
            if (Math.abs(Mth.wrapDegrees(dragon.yBodyRot - mc.player.getYRot() - 180)) > 21) return false;
            return true;
        }
        if (Math.abs(Mth.wrapDegrees(adult.yBodyRot + 90)) > 4) return false;
        if (shot.wet() && (!mc.player.isUnderWater() || !adult.isInWater())) return false;
        if (!shot.pair()) return mc.level.getEntity(frame.young) == null && mc.level.getEntity(frame.stand) == null;
        if (!(mc.level.getEntity(frame.young) instanceof Mob child) || !child.isBaby() || !child.isAlive()
                || child.getType() != adult.getType() || Math.abs(Mth.wrapDegrees(child.yBodyRot + 90)) > 4
                || shot.wet() && !child.isInWater()
                || !(mc.level.getEntity(frame.stand) instanceof ArmorStand stand) || stand.isSmall() || stand.isMarker()
                || stand.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) return false;
        for (var other : new net.minecraft.world.entity.LivingEntity[]{child, stand}) {
            expect(Math.abs(other.getZ() - adult.getZ()) < .05 && Math.abs(other.getY() - adult.getY()) < .05,
                    "unequal depth or baseline in " + shot);
        }
        expect(adult.getBbWidth() > child.getBbWidth() && adult.getBbHeight() > child.getBbHeight(),
                "age dimensions not synchronized in " + shot);
        return true;
    }

    // Capture the completed render, even when several game ticks share a frame.
    private static void afterRender(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.screen != null || mc.getOverlay() != null) return;
        var shot = SHOTS[index];
        var frame = setup.join();
        if (!(mc.level.getEntity(frame.adult) instanceof Mob adult)) return;
        boolean flying = adult instanceof RedcragDrake d && d.airborne();
        boolean diving = adult instanceof RedcragDrake d && d.diving();
        if (shot.flight() != flying || (shot == Shot.DIVE) != diving) return;
        ready = false;
        if (shot.pair()) {
            var child = (Mob)mc.level.getEntity(frame.young);
            var stand = (ArmorStand)mc.level.getEntity(frame.stand);
            System.out.println("TAS_CHECK_SCALE_PAIR " + shot.file + " adult=" + adult.getId() + " size="
                    + adult.getBbWidth() + "x" + adult.getBbHeight() + " young=" + child.getId()
                    + " baby=" + child.isBaby() + " size=" + child.getBbWidth() + "x" + child.getBbHeight()
                    + " reference=minecraft:armor_stand small=" + stand.isSmall() + " height=" + stand.getBbHeight()
                    + " depth=" + adult.getZ() + " baseline=" + adult.getY());
        }
        System.out.println("TAS_CHECK_SCALE_FRAME " + shot.file + " adult=" + adult.getUUID()
                + " baby=" + adult.isBaby() + " airborne=" + flying + " diving=" + diving
                + " pos=" + adult.position() + " height=" + (adult.getY() - frame.base.getY())
                + " wet=" + adult.isInWater() + " underwaterCamera=" + mc.player.isUnderWater()
                + " fov=" + shot.fov + " tick=" + mc.level.getGameTime());
        var result = new CompletableFuture<Void>();
        saved = result;
        Screenshot.grab(mc.gameDirectory, shot.file + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")) {
                System.out.println("TAS_CHECK_SCALE_SAVED " + shot.file + ".png");
                result.complete(null);
            } else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static Frame prepare(ServerPlayer player, Shot shot, Frame previous) {
        var world = player.serverLevel();
        player.setGameMode(GameType.SPECTATOR);
        var chunk = player.chunkPosition();
        var base = previous != null ? previous.base : new BlockPos(chunk.getMinBlockX() + 8,
                shot == Shot.RIDGE ? 184 : shot == Shot.REEF ? 226 : 264, chunk.getMinBlockZ() + 8);
        var stage = new MythScaleShots(world, base);
        var eye = base.getBottomCenter().add(shot.eye);
        float pitch = (float)Math.toDegrees(Math.atan2(shot.eye.y - shot.aim, shot == Shot.DIVE ? 20 : shot.eye.z));
        Frame frame;
        if (shot.pair()) {
            world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
            world.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(0, world.getServer());
            world.setWeatherParameters(6000, 0, false, false);
            world.setDayTime(shot == Shot.RIDGE ? 3900 : shot == Shot.GROVE ? 3100 : 6000);
            world.updateSkyBrightness();
            frame = switch (shot) {
                case RIDGE -> {
                    stage.ridge();
                    yield stage.pair(RedcragDrake.TYPE.get(), 8.75, 13, eye);
                }
                case REEF -> {
                    stage.reef();
                    yield stage.pair(Tidecoil.TYPE.get(), 5.95, 8.65, eye);
                }
                case GROVE -> {
                    stage.grove();
                    yield stage.pair(Mistkirin.TYPE.get(), 4.3, 6.9, eye);
                }
                default -> throw new IllegalStateException("unknown stage " + shot);
            };
        } else {
            if (!shot.flight()) {
                world.getEntity(previous.young).discard();
                world.getEntity(previous.stand).discard();
            }
            if (shot == Shot.WINGS) stage.hunt((RedcragDrake)world.getEntity(previous.adult));
            frame = new Frame(base, previous.adult, previous.young, previous.stand, eye);
        }
        player.teleportTo(world, eye.x, eye.y - player.getEyeHeight(), eye.z, shot == Shot.DIVE ? -90 : 180, pitch);
        return frame;
    }

    private final ServerLevel world;
    private final BlockPos base;

    private MythScaleShots(ServerLevel world, BlockPos base) {
        this.world = world;
        this.base = base;
    }

    private Frame pair(EntityType<? extends Mob> type, double childX, double referenceX, Vec3 eye) {
        Mob adult = place(type, 0, false);
        Mob child = place(type, childX, true);
        var stand = EntityType.ARMOR_STAND.create(world);
        stand.moveTo(base.getX() + .5 + referenceX, base.getY(), base.getZ() + .5, 0, 0);
        stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        stand.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        stand.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
        stand.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        expect(world.addFreshEntity(stand), "cannot stage armor stand");
        return new Frame(base, adult.getId(), child.getId(), stand.getId(), eye);
    }

    private Mob place(EntityType<? extends Mob> type, double x, boolean baby) {
        var mob = type.create(world);
        if (baby) mob.setBaby(true);
        expect(mob.isBaby() == baby, "unexpected age " + type);
        mob.moveTo(base.getX() + .5 + x, base.getY(), base.getZ() + .5, -90, 0);
        mob.setYBodyRot(-90);
        mob.setYHeadRot(-90);
        mob.setNoAi(baby || !(mob instanceof RedcragDrake));
        if (mob instanceof RedcragDrake dragon) dragon.bindNest(mob.blockPosition(), false);
        if (mob instanceof Tidecoil) mob.setNoGravity(true);
        mob.setPersistenceRequired();
        expect(world.addFreshEntity(mob), "cannot stage " + type);
        return mob;
    }

    private void hunt(RedcragDrake dragon) {
        var cow = EntityType.COW.create(world);
        cow.moveTo(base.getX() + .5, base.getY(), base.getZ() + 12.5, 180, 0);
        cow.setNoAi(true);
        expect(world.addFreshEntity(cow), "missing prey");
        expect(!dragon.isBaby() && dragon.onGround() && !dragon.airborne() && dragon.nest().equals(base)
                && world.canSeeSky(base) && world.canSeeSky(cow.blockPosition())
                && dragon.hasLineOfSight(cow) && dragon.canAttack(cow), "invalid surface nest");
        // Face the prey before launch. All subsequent movement and animation come from the server.
        dragon.setYRot(0);
        dragon.setYHeadRot(0);
        dragon.setYBodyRot(0);
        dragon.setTarget(cow);
        System.out.println("TAS_CHECK_SCALE_HUNT adult=" + dragon.getUUID() + " distance=" + dragon.distanceTo(cow));
    }

    private void put(int x, int y, int z, Block block) {
        world.setBlock(base.offset(x, y, z), block.defaultBlockState(), 2);
    }

    private void ridge() {
        // The full circle, the approach to the cow and both camera corridors remain open.
        for (int x = -24; x <= 31; x++) for (int z = -25; z <= 25; z++) {
            int n = Math.floorMod(37*x + 17*z + x*z, 19);
            int rise = Math.max(Math.max(-z - 9, x - 17), z - 18);
            int top = rise <= 0 ? 0 : (int)(rise * (1.06 + .37*Math.sin((x+z)*.47)) + n%3);
            for (int y = -1; y < top; y++) {
                Block block = n < 5 ? Blocks.ANDESITE : n < 9 ? Blocks.TUFF : Blocks.STONE;
                if (y > 0 && n%3 == 0) block = Blocks.SMOOTH_BASALT;
                if (top == 0 && n == 12) block = Blocks.COARSE_DIRT;
                if (y == top-1 && top >= 7 && n%4 != 0) block = Blocks.SNOW_BLOCK;
                put(x, y, z, block);
            }
        }
        for (int x : new int[]{-12, -9, 11, 15}) {
            for (int y = 0; y <= Math.abs(x)%4 + 1; y++) put(x, y, -8, Blocks.BASALT);
            put(x+1, 0, -8, Blocks.BLACKSTONE);
        }
    }

    private void reef() {
        for (int x = -19; x <= 17; x++) for (int z = -12; z <= 21; z++) {
            int n = Math.floorMod(31*x + 17*z + x*z, 23);
            int top = -3;
            if (z < -5 || x < -14 || x > 12) top += Math.max(-z-4, Math.abs(x)-11) + n%3;
            if (x == -19 || x == 17 || z == -12 || z == 21) top = 8;
            for (int y = -4; y <= 8; y++) {
                Block block = y > top ? Blocks.WATER : n < 6 ? Blocks.TUFF : Blocks.DEEPSLATE;
                if (y == top && top < -1) block = n < 6 ? Blocks.GRAVEL : n < 10 ? Blocks.CLAY : Blocks.SAND;
                put(x, y, z, block);
            }
            if (top >= 7) continue;
            if (z < -4 && n < 4) {
                int tip = Math.min(7, top + 3 + Math.abs(x)%4);
                for (int y = top + 1; y < tip; y++) put(x, y, z, Blocks.KELP_PLANT);
                put(x, tip, z, Blocks.KELP);
            } else if (n < 4) put(x, top+1, z, Blocks.SEAGRASS);
            else if (z < -4 && n == 8) put(x, top+1, z, Blocks.SEA_PICKLE);
        }
        // Support the normal stand at the animals' exact Y level. Keep the rest
        // of the floor below them to leave space for the moving tail fins.
        for (int x = 8; x <= 9; x++) for (int y = -2; y <= -1; y++) put(x, y, 0, Blocks.PRISMARINE);
        for (int x : new int[]{-12, -8, -4, 3, 7, 11}) {
            put(x, -2, -4, Blocks.PRISMARINE);
            put(x, -1, -4, Blocks.TUBE_CORAL_BLOCK);
            put(x, 0, -4, Blocks.TUBE_CORAL);
            put(x+1, -2, -4, Blocks.BRAIN_CORAL_BLOCK);
            put(x+1, -1, -4, Blocks.BRAIN_CORAL);
        }
        var light = Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.WATERLOGGED, true);
        for (int x = -10; x <= 10; x += 4) world.setBlock(base.offset(x, 2, 2), light, 2);
    }

    private void grove() {
        for (int x = -14; x <= 18; x++) for (int z = -15; z <= 11; z++) {
            int n = Math.floorMod(23*x + 37*z + x*z, 29);
            int top = z < -7 ? (-z-5)/3 : 0;
            for (int y = -1; y < top; y++) {
                put(x, y, z, y < top-1 ? Blocks.DIRT : n < 5 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK);
            }
            if (x >= -3 && x <= 8 && Math.abs(z) <= 1) continue;
            if (n < 13) world.setBlock(base.offset(x, top, z), Blocks.PINK_PETALS.defaultBlockState()
                    .setValue(PinkPetalsBlock.AMOUNT, 1 + n%4), 2);
            else if (n < 19 && z < 0) put(x, top, z, Blocks.SHORT_GRASS);
            else if (n == 20 && z < 0) put(x, top, z, Blocks.LILY_OF_THE_VALLEY);
        }
        cherry(-5, -5, 6);
        cherry(3, -7, 7);
        cherry(9, -5, 6);
        cherry(-1, -11, 8);
        cherry(-10, -9, 7);
        cherry(14, -9, 7);
    }

    private void cherry(int x, int z, int height) {
        var leaves = Blocks.CHERRY_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int side : new int[]{-1, 1}) {
            for (int u = -2; u <= 2; u++) for (int v = -2; v <= 2; v++) {
                if (Math.abs(u) + Math.abs(v) > 3) continue;
                int rim = Math.max(Math.abs(u), Math.abs(v)) == 2 ? 1 : 0;
                int branch = height + (side > 0 ? 0 : -1);
                for (int y = branch-1-rim; y <= branch+1-rim; y++) {
                    world.setBlock(base.offset(x + 2*side + u, y, z + v), leaves, 2);
                }
            }
            for (int i = 1; i <= 2; i++) put(x + side*i, height-3+i, z, Blocks.CHERRY_LOG);
        }
        for (int y = 0; y < height; y++) put(x, y, z, Blocks.CHERRY_LOG);
    }
}
