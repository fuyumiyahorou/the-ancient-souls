package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Small sets above the spawn chunk of the disposable ecology world. No input simulation. */
final class EcologyShots {
    private record Shot(String file, int fov, long time, double x, double eye, double distance, float pitch) {}
    private static final List<Shot> SHOTS = List.of(
        new Shot("ecology_forest", 48, 2500, 0, 1.42, 4.0, 3),
        new Shot("ecology_field", 32, 11200, 0, .87, 1.68, 22),
        new Shot("ecology_cave", 41, 18000, .12, 1.32, 3.20, 13),
        new Shot("ecology_tomb", 47, 18000, 0, 1.24, 3.55, 4),
        new Shot("ecology_river", 34, 2900, 0, 1.26, 3.6, 16),
        new Shot("ecology_marsh", 36, 11000, 0, 2.15, 2.30, 18),
        new Shot("ecology_ridge", 37, 2000, 0, 1.73, 3.8, 9),
        new Shot("ecology_basalt", 38, 17000, 0, 2.28, 2.50, 37),
        new Shot("ecology_island", 36, 18000, 0, 2.54, 3.05, 22),
        new Shot("ecology_drake", 39, 2800, -.25, 2.2, 5.95, 10),
        new Shot("ecology_basalt_cold", 38, 3000, 0, 2.28, 2.50, 37)
    );
    record Frame(BlockPos center, List<Integer> subjects) {}
    private static final boolean UNDER = Boolean.getBoolean("tas.undersideShots");
    private static final List<Shot> DETAILS = List.of(
        new Shot("ecology_ridge_under", 37, 2700, 0, .55, 1.05, -64),
        new Shot("ecology_island_under", 35, 3100, 0, .55, .92, -66),
        new Shot("ecology_drake_under", 39, 3200, .45, .55, 2.20, -66),
        new Shot("ecology_horn_under", 43, 3000, 0, .55, .79, -74),
        new Shot("ecology_jaw_bite", 38, 3000, 0, 2.99, 2.74, 12),
        new Shot("ecology_drake_chin", 33, 3000, -.15, .55, 3.10, -66)
    );
    private static final int FIRST = UNDER ? 0 : Boolean.getBoolean("tas.drakeOnly") ? 9 : 0;
    private static final int LIMIT = UNDER ? DETAILS.size() : System.getProperty("tas.legacyRelease") != null ? 9
            : FIRST == 9 || !Boolean.getBoolean("tas.materialShots") ? 10 : SHOTS.size();
    private static int scene = FIRST, ticks, stableTicks, originalFov;
    private static boolean alternate, flame;
    private static double originalGamma;
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;
    private final ServerLevel world;
    private final BlockPos center;
    private final List<Integer> subjects = new ArrayList<>();

    static boolean tick(Minecraft mc) {
        if (Boolean.getBoolean("tas.faunaBench")) return FaunaBench.tick(mc);
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            if (!UNDER && !flame && !alternate && scene != 3 && scene != 10 && Boolean.getBoolean("tas.materialShots")) {
                alternate = true;
                stableTicks = ticks = 0;
                mc.options.fov().set(SHOTS.get(scene).fov + 12);
                return false;
            }
            if (scene==9 && alternate && FIRST==9) {
                flame=true;
                alternate=false;
                stableTicks=ticks=0;
                var old=setup.join();
                var server=mc.getSingleplayerServer();
                setup=server.submit(()-> {
                    var world=server.overworld();
                    var dragon=(dev.theancientsouls.ecology.RedcragDrake)world.getEntity(old.subjects.getFirst());
                    var bait=net.minecraft.world.entity.EntityType.COW.create(world);
                    bait.moveTo(dragon.getX()-3.2,dragon.getY(),dragon.getZ()+4.6,180,0);
                    bait.setNoAi(true);
                    bait.setInvisible(true);
                    bait.setSilent(true);
                    SaveCheck.expect(world.addFreshEntity(bait),"no target");
                    dragon.bindNest(old.center,true);
                    dragon.setNoAi(false);
                    SaveCheck.expect(dragon.hasLineOfSight(bait) && dragon.canAttack(bait),"barrage obstructed");
                    dragon.setTarget(bait);
                    return old;
                });
                return false;
            }
            alternate = false;
            setup = null;
            ticks = 0;
            if (++scene == LIMIT) {
                mc.options.fov().set(originalFov);
                mc.options.gamma().set(originalGamma);
                mc.options.hideGui = false;
                return true;
            }
        }
        if (scene == FIRST && setup == null && ++ticks < 25) return false;
        var shot = (UNDER ? DETAILS : SHOTS).get(scene);
        if (setup == null) {
            if (scene == FIRST) {
                if (!"zh_cn".equals(mc.getLanguageManager().getSelected())) throw new IllegalStateException("Expected zh_cn");
                originalFov = mc.options.fov().get();
                originalGamma = mc.options.gamma().get();
                mc.getWindow().setWindowed(1280, 720);
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = true;
                mc.options.gamma().set(.85);
                mc.getToasts().clear();
            }
            mc.options.fov().set(shot.fov);
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            int index = scene;
            setup = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                return new EcologyShots(player, index).prepare(player, index, shot);
            });
            ticks = stableTicks = 0;
            return false;
        }
        if (!setup.isDone()) return false;
        var frame = setup.join();
        if (Math.abs(mc.player.getEyeY() - frame.center.getY() - shot.eye) > .3
                || mc.level.isEmptyBlock(frame.center.below())
                || frame.subjects.stream().anyMatch(id -> mc.level.getEntity(id) == null)) {
            stableTicks = 0;
            if (++ticks > 160) throw new IllegalStateException("Missing scenery or subject in " + shot.file);
            return false;
        }
        // Allow the light engine, section renderer and client-side body rotation to settle.
        if (UNDER && (scene == 4 || scene == 5)) {
            // Hold the actual bite keyframe for the lower-jaw texture inspection.
            var jaw = (Mob)mc.level.getEntity(frame.subjects.getFirst());
            jaw.attackAnim = jaw.oAttackAnim = .5F;
        }
        if (alternate) {
            for (int id : frame.subjects) turn((Mob)mc.level.getEntity(id));
        }
        if (flame) {
            var dragon=(dev.theancientsouls.ecology.RedcragDrake)mc.level.getEntity(frame.subjects.getFirst());
            if (!dragon.breathing()) {
                stableTicks=0;
                SaveCheck.expect(++ticks<120,"no visible drake breath");
                return false;
            }
            if (++stableTicks<7) return false;
        } else if (++stableTicks < (alternate ? 16 : 48)) return false;
        for (var id : frame.subjects) {
            if (alternate || flame) MobPixelCheck.alternate(mc, (Mob)mc.level.getEntity(id));
            else MobPixelCheck.verify(mc, id);
        }
        String output = shot.file + (flame ? "_breath" : alternate ? "_turn" : "");
        saved = new CompletableFuture<>();
        var result = saved;
        Screenshot.grab(mc.gameDirectory, output + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")) {
                System.out.println("TAS_CHECK_ECOLOGY " + output + " subjects=" + frame.subjects.size());
                result.complete(null);
            } else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
        return false;
    }

    // Temporary poses on the client side of this disposable test world only.
    private static void turn(Mob mob) {
        var name = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        if (stableTicks == 0 && (scene == 2 || scene == 7 || scene == 9)) {
            var tag = mob.saveWithoutId(new net.minecraft.nbt.CompoundTag());
            switch (name) {
                case "rock_beast" -> tag.putBoolean("ShellCracked", true);
                case "veinborer" -> tag.putInt("BraceCycle", 2000);
                case "cinderback" -> tag.putBoolean("HeatShell", false);
                case "redcrag_drake" -> tag.putBoolean("DeepDen", true);
            }
            mob.load(tag);
        }
        float yaw = switch (name) {
            case "veinborer" -> -63;
            case "rock_beast" -> 64;
            case "siltjaw", "cinderback" -> 106;
            case "mosslight" -> 141;
            case "redcrag_drake" -> 125;
            case "cragplume", "chimeskate" -> -151;
            default -> 128;
        };
        mob.tickCount = switch (name) {
            case "mosslight" -> 6;
            case "cragplume" -> 3;
            case "chimeskate" -> 19;
            default -> 21;
        };
        mob.yBodyRotO = mob.yBodyRot = yaw;
        mob.yHeadRotO = mob.yHeadRot = yaw - 13;
        mob.oAttackAnim = mob.attackAnim = .5F;
    }

    private EcologyShots(ServerPlayer player, int index) {
        world = player.serverLevel();
        var chunk = player.chunkPosition();
        // Start each new stack two chunks away to stay below the build limit.
        center = new BlockPos(chunk.getMinBlockX() + (index > 0 && index % 5 == 0 ? 40 : 8),
                184 + (index % 5) * 20, chunk.getMinBlockZ() + 8);
    }

    private Frame prepare(ServerPlayer player, int index, Shot shot) {
        player.setGameMode(GameType.SPECTATOR);
        var rules = world.getGameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
        rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, world.getServer());
        world.setWeatherParameters(6000, 0, false, false);
        world.setDayTime(shot.time);
        world.updateSkyBrightness();
        if (UNDER) {
            // Suspend these subjects above a lit inspection area in the temporary world.
            for(int x=-2;x<=2;x++) for(int z=-2;z<=2;z++) put(x,-1,z,Blocks.SEA_LANTERN);
            switch(index) {
                case 0 -> pose("cragplume", 0, 2.35, 0, 16, 10);
                case 1 -> pose("chimeskate", 0, 2.42, 0, -17, -17);
                case 2 -> pose("redcrag_drake", 0, 4.24, 0, 92, 85);
                case 3 -> pose("thornhorn", 0, 2.36, 0, 18, 14);
                case 4 -> pose("siltjaw", 0, 2.30, 0, -13, -13);
                case 5 -> pose("redcrag_drake", 0, 3.30, 0, 13, 13);
            }
        } else switch (index) {
            case 0 -> forest();
            case 1 -> field();
            case 2 -> cave();
            case 3 -> tomb();
            case 4 -> river();
            case 5 -> marsh();
            case 6 -> ridge();
            case 7, 10 -> basalt(index == 7);
            case 8 -> island();
            case 9 -> drake();
            default -> throw new IllegalArgumentException("Unknown shot " + index);
        }
        player.teleportTo(world, center.getX() + .5 + shot.x, center.getY() + shot.eye - player.getEyeHeight(),
                center.getZ() + .5 + shot.distance, 180, shot.pitch);
        return new Frame(center, List.copyOf(subjects));
    }

    private void put(int x, int y, int z, Block block) { put(x, y, z, block.defaultBlockState()); }

    private void put(int x, int y, int z, BlockState state) {
        world.setBlock(center.offset(x, y, z), state, 2);
    }

    private void pose(String id, double x, double y, double z, float yaw, float head) {
        var key = ResourceLocation.fromNamespaceAndPath("the_ancient_souls", id);
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElseThrow();
        if (!(type.create(world, null, center, MobSpawnType.TRIGGERED, false, false) instanceof Mob mob))
            throw new IllegalStateException("Expected mob " + key);
        mob.moveTo(center.getX() + .5 + x, center.getY() + y, center.getZ() + .5 + z, yaw, 0);
        mob.setYBodyRot(yaw);
        mob.setYHeadRot(head);
        mob.setNoAi(true);
        if (UNDER || id.equals("mosslight") || id.equals("cragplume") || id.equals("chimeskate")) mob.setNoGravity(true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        if (!world.addFreshEntity(mob)) throw new IllegalStateException("Cannot place " + key);
        if (id.equals("cairnguard")) {
            mob.setLeftHanded(false);
            mob.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
        }
        subjects.add(mob.getId());
    }

    private void tree(int x, int z, int height, Block trunk, Block crown) {
        var leaves = crown.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int y = height - 2; y <= height + 1; y++) {
            int radius = y < height ? 2 : 1;
            for (int u = -radius; u <= radius; u++) for (int v = -radius; v <= radius; v++) {
                if (Math.abs(u) + Math.abs(v) < radius * 2) put(x + u, y, z + v, leaves);
            }
        }
        for (int y = 0; y < height; y++) put(x, y, z, trunk);
    }

    static Frame lineup(ServerPlayer player) {
        var set = new EcologyShots(player, 0);
        var level = set.world;
        player.setGameMode(GameType.SPECTATOR);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setWeatherParameters(6000, 0, false, false);
        level.setDayTime(3400);
        var ids = List.of("gnarled_treant", "grainweaver", "rock_beast", "veinborer", "siltjaw",
                "mosslight", "cragplume", "cinderback", "chimeskate");
        for (int row = 0; row < 3; row++) {
            int y = row * 3, z = -4 * row;
            for (int x = -14; x <= 14; x++) for (int dz = -2; dz <= 1; dz++)
                set.put(x, y - 1, z + dz, Blocks.SMOOTH_STONE);
            for (int i = 0; i < ids.size(); i++) {
                var name = ids.get(i);
                double lift = i == 5 || i == 6 || i == 8 ? .65 : 0;
                set.pose(name, (i - 4) * 2.65, y + lift, z, 0, 0);
            }
        }
        var origin = set.center;
        player.teleportTo(level, origin.getX() + .5, origin.getY() + 4 - player.getEyeHeight(),
                origin.getZ() + 13.5, 180, 0);
        return new Frame(origin, List.copyOf(set.subjects));
    }

    private void forest() {
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 5; z++) {
            int height = Math.max(0, -z - 4 + (x > 1 ? 1 : 0));
            for (int y = -1; y < height - 1; y++) put(x, y, z, Blocks.DIRT);
            put(x, height - 1, z, Math.floorMod(x + z * 3, 7) == 1 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK);
            if (Math.abs(x) > 1 || z < -1) {
                int mix = Math.floorMod(7 * x + 11 * z, 13);
                if (mix < 6) put(x, height, z, mix < 2 ? Blocks.FERN : Blocks.SHORT_GRASS);
                if (mix == 8) put(x, height, z, Blocks.POPPY);
            }
        }
        tree(-3, 1, 6, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(3, 0, 5, Blocks.BIRCH_LOG, Blocks.BIRCH_LEAVES);
        tree(-2, -3, 5, Blocks.BIRCH_LOG, Blocks.BIRCH_LEAVES);
        tree(2, -4, 6, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(-5, -4, 6, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(5, -4, 5, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_LEAVES);
        tree(0, -6, 7, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        put(-2, 0, 0, Blocks.OAK_LOG);
        put(-1, 0, 0, Blocks.FERN);
        put(1, 0, -1, Blocks.AZURE_BLUET);
        pose("gnarled_treant", 0, 0, 0, -24, -10);
    }

    private void field() {
        var wheat = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7);
        var soil = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 4; z++) {
            put(x, -1, z, soil);
            if (z < 0 || Math.abs(x) > (z == 0 ? 0 : 1)) put(x, 0, z, wheat);
        }
        for (int x = -5; x <= 5; x++) put(x, 0, -5, Blocks.OAK_FENCE);
        for (int x : new int[]{-2, 2}) {
            put(x, 0, -3, Blocks.OAK_FENCE);
            put(x, 1, -3, Blocks.LANTERN);
        }
        pose("grainweaver", 0, -1.0 / 16, 0, 27, 12);
    }

    private void cave() {
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 5; z++) {
            int mix = Math.floorMod(x * 5 + z * 3, 7);
            put(x, -1, z, mix < 2 ? Blocks.TUFF : Blocks.STONE);
            put(x, 4, z, Blocks.DEEPSLATE);
            if (Math.abs(x) + (mix & 1) >= 6 || z <= -5 + mix % 3) {
                for (int y = 0; y <= 3; y++) {
                    int band = Math.floorMod(x * 3 + z * 4 + y * 5, 13);
                    put(x, y, z, band < 3 ? Blocks.DEEPSLATE_COPPER_ORE : band < 7 ? Blocks.TUFF : Blocks.DEEPSLATE);
                }
            }
        }
        for (int x : new int[]{-3, 3}) {
            for (int y = 0; y <= 3; y++) put(x, y, -2, Blocks.SPRUCE_LOG);
            put(x, 0, -1, Blocks.COBBLED_DEEPSLATE);
            put(x, 1, -1, Blocks.LANTERN);
        }
        for (int x = -3; x <= 3; x++) put(x, 3, -2, Blocks.SPRUCE_PLANKS);
        put(-2, 0, -2, Blocks.COPPER_ORE);
        put(1, 0, 1, Blocks.STONE_SLAB);
        put(-1, 2, 3, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        put(-1, 3, 3, Blocks.CHAIN);
        pose("rock_beast", -.57, 0, -.22, -32, -15);
        pose("veinborer", .80, .5, .88, 32, 21);
    }

    private void river() {
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 6; z++) {
            int mix = Math.floorMod(3 * x + 7 * z, 13);
            int edge = x < -2 ? 1 : x < 1 ? -1 : -2;
            put(x, -2, z, mix < 4 ? Blocks.CLAY : Blocks.SANDSTONE);
            if (z >= edge && z < 5 && Math.abs(x) < 6) {
                put(x, -1, z, Blocks.WATER);
                if (Math.abs(x) > 1 && mix == 5) put(x, 0, z, Blocks.LILY_PAD);
            } else {
                int height = Math.max(0, edge - z - 2);
                for (int h = -1; h < height - 1; h++) put(x, h, z, Blocks.DIRT);
                put(x, height - 1, z, z == edge - 1 ? Blocks.SAND : mix < 4 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK);
                if (height > 0 && mix < 9) put(x, height, z, mix < 5 ? Blocks.FERN : Blocks.SHORT_GRASS);
            }
        }
        tree(-4, -1, 5, Blocks.MANGROVE_LOG, Blocks.MANGROVE_LEAVES);
        tree(0, -4, 4, Blocks.MANGROVE_LOG, Blocks.MANGROVE_LEAVES);
        tree(4, -4, 5, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        put(-3, 0, 0, Blocks.MANGROVE_ROOTS);
        put(-2, 0, -2, Blocks.SUGAR_CANE);
        put(-2, 1, -2, Blocks.SUGAR_CANE);
        put(2, 0, -3, Blocks.SUGAR_CANE);
        put(3, 0, -3, Blocks.SUGAR_CANE);
        put(3, 1, -3, Blocks.SUGAR_CANE);
        put(2, 0, 0, Blocks.LILY_PAD);
        put(-2, 0, 1, Blocks.LILY_PAD);
        pose("siltjaw", 0, -.54, 0, -56, -56);
    }

    private void marsh() {
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 5; z++) {
            int mix = Math.floorMod(11 * x - z * 5, 19);
            put(x, -2, z, Blocks.MUD);
            boolean pool = z >= -1 && Math.abs(x) < 3 && z < 4;
            put(x, -1, z, pool ? Blocks.WATER : mix < 6 ? Blocks.MUD : Blocks.MOSS_BLOCK);
            if (!pool && mix < 12) put(x, 0, z, mix == 0 ? Blocks.BLUE_ORCHID : Blocks.FERN);
            if (pool && mix < 5) put(x, 0, z, Blocks.LILY_PAD);
        }
        for (int x : new int[]{-4, -2, 2, 4}) tree(x, -3, 5, Blocks.MANGROVE_LOG, Blocks.MANGROVE_LEAVES);
        tree(-1, -6, 5, Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        tree(1, -6, 6, Blocks.MANGROVE_LOG, Blocks.MANGROVE_LEAVES);
        put(-1, 0, -2, Blocks.MANGROVE_ROOTS);
        put(1, 0, -2, Blocks.BLUE_ORCHID);
        put(0, 0, 0, Blocks.LILY_PAD);
        put(-2, -1, 0, Blocks.VERDANT_FROGLIGHT);
        pose("mosslight", -.06, .85, .15, -29, -29);
    }

    private void ridge() {
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 6; z++) {
            int edge = z + Math.floorMod(x * 2, 3);
            int top = edge < 0 ? -Math.min(7, 1 - edge) : 0;
            if (z < -4 || Math.abs(x) > 4) top = Math.abs(x) - 3 + Math.floorMod(x - z, 4);
            for (int y = -8; y < top; y++) put(x, y, z, y == top - 1 ? Blocks.SNOW_BLOCK :
                    Math.floorMod(x + z + y, 4) == 0 ? Blocks.ANDESITE : Blocks.STONE);
            if (top == 0 && z > 1 && Math.abs(x) > 1) put(x, 0, z, Blocks.SNOW);
        }
        tree(-4, -1, 5, Blocks.SPRUCE_LOG, Blocks.SPRUCE_LEAVES);
        put(2, 0, 1, Blocks.STONE);
        put(2, 1, 1, Blocks.SNOW);
        pose("cragplume", 0, .58, 0, 27, 18);
    }

    private void basalt(boolean hot) {
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 5; z++) {
            int mix = Math.floorMod(x * 7 + z * 11, 13);
            int top = Math.max(0, Math.max(Math.abs(x) - 3, -z - 2));
            if (top > 0) top += mix % 4;
            put(x, -2, z, Blocks.BLACKSTONE);
            for (int y = -1; y < top; y++) put(x, y, z, y < 0 ? (mix < 4 ? Blocks.BASALT : Blocks.BLACKSTONE)
                    : mix < 5 ? Blocks.POLISHED_BASALT : Blocks.BASALT);
            if (hot && top == 0 && (z == -2 || Math.abs(x) == 3)) put(x, -1, z, Blocks.LAVA);
            if (hot && top == 0 && (z == -1 || Math.abs(x) == 2) && mix < 6) put(x, -1, z, Blocks.MAGMA_BLOCK);
        }
        put(-1, -1, 2, Blocks.SHROOMLIGHT);
        put(-1, 0, 2, Blocks.BLACKSTONE_SLAB);
        pose("cinderback", 0, 0, 0, -55, -48);
    }

    private void island() {
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 5; z++) {
            boolean wall = z == -7 || Math.abs(x) == 7;
            put(x, -1, z, z < -4 ? Blocks.OBSIDIAN : Blocks.END_STONE);
            if (wall) for (int y = 0; y <= 7; y++) put(x, y, z, Blocks.BLACK_CONCRETE);
            if (Math.abs(x) >= 3 && z <= -1) {
                int h = Math.floorMod(x * 3 + z, 4) + 1;
                for (int y = 0; y < h; y++) put(x, y, z, y == h - 1 ? Blocks.AMETHYST_BLOCK : Blocks.OBSIDIAN);
                put(x, h, z, Blocks.AMETHYST_CLUSTER);
            }
        }
        for (int x : new int[]{-2, 2}) {
            put(x, 0, -1, Blocks.AMETHYST_BLOCK);
            put(x, 1, -1, Blocks.AMETHYST_CLUSTER);
            put(x, 0, -2, Blocks.END_ROD);
        }
        put(0, -1, 2, Blocks.PEARLESCENT_FROGLIGHT);
        pose("chimeskate", 0, .84, 0, -24, -24);
    }

    private void drake() {
        for (int x=-9; x<=9; x++) for (int z=-9; z<=7; z++) {
            int n = Math.floorMod(31*x+13*z+x*z, 17);
            Block rock = n<3 ? Blocks.TUFF : n<6 ? Blocks.ANDESITE : n==8 ? Blocks.GRAVEL : Blocks.STONE;
            if (z < -4 || Math.abs(x)>5) {
                int h = 1 + n%3 + Math.max(0,-z-6);
                if (Math.abs(x+2)<3 && z<-4) h = h/3;
                for (int y=-1;y<h;y++) put(x,y,z,y==h-1 && n%3==1 ? Blocks.COARSE_DIRT : rock);
                if (Math.abs(x)>4 && n==4) put(x,h,z,Blocks.DEAD_BUSH);
            } else {
                if (n==1 && Math.abs(x)>2) rock=Blocks.MAGMA_BLOCK;
                if (n==7) rock=Blocks.BLACKSTONE;
                put(x,-1,z,rock);
            }
        }
        for (int i=0; i<4; i++) {
            put(-4,i,-3,Blocks.BASALT);
            if (i<2) put(4,i,-4,Blocks.SMOOTH_BASALT);
        }
        put(4,0,-2,Blocks.BONE_BLOCK);
        put(-4,0,-2,Blocks.BASALT);
        pose("redcrag_drake",0,0,0,53,36);
    }

    private void tomb() {
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            put(x, -1, z, Math.floorMod(x - 2 * z, 5) == 0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS);
            put(x, 5, z, Blocks.DEEPSLATE_BRICKS);
            if (z == -5 || Math.abs(x) == 5) {
                for (int y = 0; y < 5; y++) put(x, y, z, y == 0 ? Blocks.DEEPSLATE_BRICKS : Blocks.PACKED_ICE);
            }
        }
        for (int x : new int[]{-2, 2}) {
            for (int y = 0; y < 4; y++) put(x, y, -3, y == 1 ? Blocks.CHISELED_STONE_BRICKS : Blocks.DEEPSLATE_BRICKS);
            put(x, 0, -1, Blocks.CHISELED_STONE_BRICKS);
            put(x, 1, -1, Blocks.SOUL_LANTERN);
            put(x, 0, 0, Blocks.SNOW);
            put(x, 0, 3, Blocks.SEA_LANTERN);
            put(x, 1, 3, Blocks.SNOW);
        }
        for (int x = -2; x <= 2; x++) put(x, 3, -3, Blocks.DEEPSLATE_BRICKS);
        for (int x = -1; x <= 1; x++) {
            put(x, 0, -3, Blocks.BLUE_ICE);
            put(x, 1, -3, Blocks.SNOW);
        }
        put(0, 3, -3, Blocks.CHISELED_STONE_BRICKS);
        put(0, 2, -4, Blocks.SEA_LANTERN);
        put(-1, 0, -1, Blocks.SNOW);
        put(1, 0, -2, Blocks.SNOW);
        pose("cairnguard", 0, 0, 0, -32, -28);
    }
}
