package dev.theancientsouls.check;

import dev.theancientsouls.ecology.Thornhorn;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Photograph the wild herd in place, then isolate the same leader for portraits and a real ram. */
final class ThornhornSurvey {
    private static final boolean AUDIT = Boolean.getBoolean("tas.thornhornAudit");
    private static final String KEY = "tas_thornhorn_";
    private static final List<ChunkPos> SEARCH = new ArrayList<>();
    private static final int MAX_NATURAL_CHUNKS = 8;
    private static long arrival = -1;
    private static boolean staging;
    private static final Vec3[] origins = new Vec3[4];
    private static final float[] headings = new float[4];
    private static final int RADIUS = 11;
    private static float initialHealth;
    private static int phase, ticks, cursor, inspected;
    private static boolean configured, natural, pixelChecked;
    private static BlockPos site, fallback, stage;
    private static BlockPos pending;
    private static UUID main, attacker;
    private static int mainId, herdSize;
    private static CompletableFuture<Boolean> job;
    private static CompletableFuture<Void> image;

    private ThornhornSurvey() {}

    static boolean tick(Minecraft mc) {
        if (job != null) {
            if (!job.isDone()) return false;
            if (job.join()) { phase++; ticks = 0; }
            else ticks = 0;
            job = null;
        }
        if (phase == 10) return true;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (phase == 0) {
            if (!configured) {
                configured = true;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui = true;
                mc.options.gamma().set(.9);
                mc.options.fov().set(62);
                mc.getWindow().setWindowed(1440, 810);
                mc.getToasts().clear();
            }
            if (++ticks < 18) return false;
            job = server.submit(() -> find(server.getPlayerList().getPlayer(id)));
        } else if (phase == 1 || phase == 3 || phase == 5 || phase == 8) {
            if (!ready(mc)) return false;
            if (phase == 1 && !pixelChecked) {
                MobPixelCheck.verify(mc, mainId);
                MobPixelCheck.thornhorn(mc, (Thornhorn)mc.level.getEntity(mainId), false);
                pixelChecked = true;
            }
            if (capture(mc, phase == 1 ? "group" : phase == 3 ? "side" : phase == 5 ? "close" : "ram")) {
                phase++;
                ticks = 0;
            }
        } else if (phase == 2) {
            mc.options.fov().set(39);
            job = server.submit(() -> portrait(server.getPlayerList().getPlayer(id), false));
        } else if (phase == 4) {
            mc.options.fov().set(37);
            job = server.submit(() -> portrait(server.getPlayerList().getPlayer(id), true));
        } else if (phase == 6) {
            mc.options.fov().set(42);
            job = server.submit(() -> provoke(server.getPlayerList().getPlayer(id)));
        } else if (phase == 7) {
            expect(++ticks < 140, "real ram did not reach the client");
            var seen = mc.level.getEntity(mainId);
            if (!(seen instanceof Thornhorn goat) || !goat.ramming() || goat.ramProgress(1) <= .5F) return false;
            MobPixelCheck.thornhorn(mc, goat, true);
            job = server.submit(() -> freezeRam(server.getPlayerList().getPlayer(id)));
        } else if (phase == 9) {
            job = server.submit(() -> finish(server.getPlayerList().getPlayer(id)));
        }
        return false;
    }

    private static boolean habitat(Holder<Biome> biome) {
        return biome.is(Biomes.MEADOW) || biome.is(Biomes.WINDSWEPT_HILLS)
            || biome.is(Biomes.WINDSWEPT_GRAVELLY_HILLS) || biome.is(Biomes.WINDSWEPT_FOREST)
            || biome.is(Biomes.SAVANNA) || biome.is(Biomes.SAVANNA_PLATEAU)
            || biome.is(Biomes.WINDSWEPT_SAVANNA) || biome.is(Biomes.WOODED_BADLANDS)
            || biome.is(Biomes.STONY_PEAKS);
    }

    private static void searchOrder(ChunkPos origin) {
        for (int radius = 0; radius <= 128; radius++) {
            for (int offset = -radius; offset <= radius; offset++) {
                SEARCH.add(new ChunkPos(origin.x + offset, origin.z + radius));
                if (radius != 0) SEARCH.add(new ChunkPos(origin.x + offset, origin.z - radius));
                if (Math.abs(offset) < radius) {
                    SEARCH.add(new ChunkPos(origin.x + radius, origin.z + offset));
                    SEARCH.add(new ChunkPos(origin.x - radius, origin.z + offset));
                }
            }
        }
    }

    private static boolean possible(ServerLevel level, ChunkPos chunk) {
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        int x = chunk.getMinBlockX(), z = chunk.getMinBlockZ();
        var sampler = source.randomState().sampler();
        // Apply the same fuzzy biome boundary as WorldGenRegion without loading terrain.
        var biome = level.getBiomeManager().withDifferentSource((qx, qy, qz) ->
            generator.getBiomeSource().getNoiseBiome(qx, qy, qz, sampler))
            .getBiome(chunk.getWorldPosition().atY(level.getMaxBuildHeight() - 1));
        if (!habitat(biome)) return false;
        WeightedRandomList<MobSpawnSettings.SpawnerData> creatures = biome.value().getMobSettings().getMobs(MobCategory.CREATURE);
        var random = new WorldgenRandom(new LegacyRandomSource(0));
        random.setDecorationSeed(level.getSeed(), x, z);
        // First group must be Thornhorn. The rest of vanilla's weighted loop is left to actual world generation.
        if (random.nextFloat() >= biome.value().getMobSettings().getCreatureProbability()
                || creatures.getRandom(random).filter(data -> data.type == Thornhorn.TYPE.get()).isEmpty()) return false;
        int height = generator.getBaseHeight(x + 8, z + 8, Heightmap.Types.WORLD_SURFACE_WG, level, source.randomState());
        return height >= 62 && height <= 178;
    }

    private static boolean clear(ServerLevel level, BlockPos at) {
        return level.hasChunkAt(at) && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)
            && level.getFluidState(at).isEmpty() && level.getFluidState(at.above()).isEmpty()
            && level.getBlockState(at).getCollisionShape(level, at).isEmpty()
            && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
    }

    private static Direction clearRun(ServerLevel level, BlockPos feet) {
        if (!clear(level, feet)) return null;
        for (var direction : Direction.Plane.HORIZONTAL) {
            var side = direction.getClockWise();
            if (!clear(level, feet.relative(side, 2)) || !clear(level, feet.relative(side, -2))) continue;
            boolean open = true;
            for (int distance = 0; distance <= 6; distance++) {
                var step = feet.relative(direction, distance);
                if (!clear(level, step) || !level.noCollision(new AABB(step.getX() - .03, step.getY(), step.getZ() - .03,
                        step.getX() + 1.03, step.getY() + 1.9, step.getZ() + 1.03))) {
                    open = false; break;
                }
            }
            if (open) return direction;
        }
        return null;
    }

    // The natural group picture does not depend on an individual spawning precisely on a runway.
    private static BlockPos nearbyLane(ServerLevel world, BlockPos anchor) {
        for (int radius = 0; radius <= 14; radius++) {
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                var at = anchor.offset(dx, 0, dz);
                if (!world.hasChunkAt(at)) continue;
                int y = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
                if (Math.abs(y - anchor.getY()) <= 5 && clearRun(world, at.atY(y)) != null) return at.atY(y);
            }
        }
        return null;
    }

    private static boolean find(ServerPlayer player) {
        expect(player != null, "observer missing");
        var world = player.serverLevel();
        world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, world.getServer());
        world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
        world.setDayTime(5000);
        world.setWeatherParameters(6000, 0, false, false);
        if (AUDIT) {
            expect(player.getPersistentData().contains(KEY + "site") && player.getPersistentData().contains(KEY + "count"),
                "no prior Thornhorn herd");
            site = BlockPos.of(player.getPersistentData().getLong(KEY + "site"));
            natural = player.getPersistentData().getBoolean(KEY + "natural");
            herdSize = player.getPersistentData().getInt(KEY + "count");
            if (arrival < 0) {
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(world, site.getX() + .5, site.getY() + 4, site.getZ() + .5, 0, 30);
                arrival = world.getGameTime();
                return false;
            }
            expect(world.getGameTime() - arrival < 360, "saved Thornhorn UUIDs failed to load at " + site);
            if (world.getGameTime() - arrival < 25 || !world.hasChunkAt(site)) return false;
            for (int i = 0; i < herdSize; i++) {
                var uuid = player.getPersistentData().getUUID(KEY + "goat" + i);
                if (!(world.getEntity(uuid) instanceof Thornhorn goat) || !goat.isAlive()) return false;
                goat.setNoAi(true);
                if (i == 0) { main = uuid; mainId = goat.getId(); }
            }
        } else {
            if (SEARCH.isEmpty()) searchOrder(player.chunkPosition());
            if (pending != null) {
                long elapsed = world.getGameTime() - arrival;
                if (elapsed < 25) return false;
                var herd = world.getEntitiesOfClass(Thornhorn.class, new AABB(pending).inflate(18, 30, 18), Thornhorn::isAlive);
                if (herd.size() < 2 && elapsed < 65) return false;
                var open = herd.size() < 2 ? nearbyLane(world, pending) : null;
                if (open != null) fallback = open;
                System.out.println("TAS_CHECK_THORNHORN_PROBE " + pending + " waited=" + elapsed
                    + " animals=" + herd.size() + " lane=" + open);
                for (var candidate : herd) {
                    var peers = new ArrayList<Thornhorn>();
                    peers.add(candidate);
                    herd.stream().filter(other -> other != candidate && other.distanceToSqr(candidate) < 9 * 9)
                        .limit(3).forEach(peers::add);
                    if (peers.size() < 2) continue;
                    natural = true;
                    site = candidate.blockPosition();
                    remember(player, peers);
                    for (var goat : peers) goat.setNoAi(true);
                    break;
                }
                pending = null;
            }
            int probes = 0, loaded = 0;
            while (site == null && cursor < SEARCH.size() && probes < 1200 && loaded < 1 && inspected < MAX_NATURAL_CHUNKS) {
                var chunk = SEARCH.get(cursor++);
                probes++;
                if (!possible(world, chunk)) continue;
                world.getChunk(chunk.x, chunk.z);
                inspected++;
                loaded++;
                int x = chunk.getMinBlockX() + 8, z = chunk.getMinBlockZ() + 8;
                int y = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                var potential = new BlockPos(x, y, z);
                pending = potential;
                arrival = world.getGameTime();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(world, x + .5, y + 4, z + .5, 0, 25);
            }
            if (site == null && (pending != null || inspected < MAX_NATURAL_CHUNKS && cursor < SEARCH.size())) {
                if (loaded > 0)
                    System.out.println("TAS_CHECK_THORNHORN_SEARCH generated=" + inspected + " candidates=" + cursor);
                return false;
            }
            if (site == null) {
                if (fallback == null) fallback = nearbyLane(world, player.blockPosition());
                expect(fallback != null, "no open Thornhorn habitat for a staged behavior proof");
                if (!staging) {
                    staging = true;
                    player.setGameMode(GameType.SPECTATOR);
                    player.teleportTo(world, fallback.getX() + .5, fallback.getY() + 4, fallback.getZ() + .5, 0, 30);
                    arrival = world.getGameTime();
                    return false;
                }
                if (world.getGameTime() - arrival < 25) return false;
                var runway = clearRun(world, fallback);
                if (runway == null && world.getGameTime() - arrival < 160) return false;
                expect(runway != null, "staged lane unloaded");
                site = fallback;
                natural = false;
                var herd = new ArrayList<Thornhorn>();
                for (int i = 0; i < 3; i++) {
                    var goat = Thornhorn.TYPE.get().create(world);
                    expect(goat != null, "cannot create staged Thornhorn");
                    var point = i == 0 ? site : site.relative(runway.getClockWise(), i == 1 ? 2 : -2);
                    int y = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, point.getX(), point.getZ());
                    goat.moveTo(point.getX() + .5, y, point.getZ() + .5, 180, 0);
                    goat.setPersistenceRequired();
                    expect(world.addFreshEntity(goat), "staged Thornhorn insertion failed");
                    herd.add(goat);
                }
                remember(player, herd);
                for (var goat : herd) goat.setNoAi(true);
            }
        }
        player.setGameMode(GameType.SPECTATOR);
        initialHealth = leader(world).getHealth();
        for (int i = 0; i < herdSize; i++) {
            var member = world.getEntity(player.getPersistentData().getUUID(KEY + "goat" + i));
            origins[i] = member.position();
            headings[i] = member.getYRot();
        }
        var point = leader(world).position();
        player.teleportTo(world, point.x + 8, point.y + 3, point.z + 10, 141, 12);
        System.out.println("TAS_CHECK_THORNHORN_" + (natural ? "NATURAL" : "STAGED")
            + " seed=" + world.getSeed() + " site=" + site + " herd=" + herdSize + " generated=" + inspected
            + " audit=" + AUDIT);
        return true;
    }

    private static void remember(ServerPlayer player, List<Thornhorn> herd) {
        herdSize = herd.size();
        player.getPersistentData().putLong(KEY + "site", site.asLong());
        player.getPersistentData().putBoolean(KEY + "natural", natural);
        player.getPersistentData().putInt(KEY + "count", herdSize);
        for (int i = 0; i < herdSize; i++) {
            var goat = herd.get(i);
            goat.setPersistenceRequired();
            player.getPersistentData().putUUID(KEY + "goat" + i, goat.getUUID());
            if (i == 0) { main = goat.getUUID(); mainId = goat.getId(); }
        }
    }

    private static Thornhorn leader(ServerLevel world) {
        var entity = world.getEntity(main);
        expect(entity instanceof Thornhorn && entity.isAlive(), "saved herd leader disappeared");
        return (Thornhorn)entity;
    }

    private static Iterable<BlockPos> floor(BlockPos origin) {
        return BlockPos.betweenClosed(origin.offset(-RADIUS, -1, -RADIUS), origin.offset(RADIUS, -1, RADIUS));
    }

    // Use only air above the canopy. Neither the first photo nor the saved landscape contains the set.
    private static void prepareStage(ServerPlayer player) {
        var world = player.serverLevel();
        int top = site.getY();
        for (var pos : floor(site)) {
            expect(world.hasChunkAt(pos), "unloaded Thornhorn portrait area");
            top = Math.max(top, world.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()));
        }
        stage = site.atY(top + 3);
        expect(stage.getY() + 4 < world.getMaxBuildHeight(), "no room above canopy");
        for (var pos : floor(stage)) {
            expect(world.isEmptyBlock(pos), "occupied Thornhorn portrait floor");
            world.setBlock(pos, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        }
        for (int i = 0; i < herdSize; i++) {
            var goat = (Thornhorn)world.getEntity(player.getPersistentData().getUUID(KEY + "goat" + i));
            // Other members stay behind the camera, close enough for the later herd response.
            var at = i == 0 ? stage : stage.offset(6, 0, 2 * i - 4);
            goat.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
            goat.setYHeadRot(0);
            goat.setYBodyRot(0);
            goat.setDeltaMovement(Vec3.ZERO);
        }
        System.out.println("TAS_CHECK_THORNHORN_STAGE grass=" + stage + " source=" + (natural ? "natural" : "staged")
            + " origin=" + site + " leader=" + main);
    }

    private static void frame(ServerPlayer player, Vec3 eye, Vec3 focus) {
        var delta = focus.subtract(eye);
        float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float)Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance()));
        player.teleportTo(player.serverLevel(), eye.x, eye.y - player.getEyeHeight(), eye.z, yaw, pitch);
    }

    private static boolean portrait(ServerPlayer player, boolean close) {
        if (!close) prepareStage(player);
        var point = leader(player.serverLevel()).position();
        if (close) frame(player, point.add(1.85, 1.55, 3.65), point.add(0, .94, .49));
        else frame(player, point.add(3.7, 1.39, 1.35), point.add(0, .91, .38));
        return true;
    }

    private static boolean ready(Minecraft mc) {
        expect(++ticks < 350, "Thornhorn scene failed to load " + phase);
        if (ticks < (phase == 8 ? 25 : 85)) return false;
        var entity = mc.level.getEntity(mainId);
        if (!(entity instanceof Thornhorn goat)) return false;
        if (phase == 1) {
            var herd = mc.level.getEntitiesOfClass(Thornhorn.class, goat.getBoundingBox().inflate(18));
            if (herd.size() < 2) return false;
        }
        if (phase != 1) {
            if (Math.abs(goat.getY() - stage.getY()) > .1
                    || !mc.level.getBlockState(goat.blockPosition().below()).is(Blocks.GRASS_BLOCK)) return false;
            if (phase != 8 && goat.position().distanceToSqr(stage.getBottomCenter()) > .01) return false;
        }
        return phase != 8 || goat.ramming();
    }

    private static boolean capture(Minecraft mc, String view) {
        if (image == null) {
            var saved = new CompletableFuture<Void>();
            image = saved;
            String file = "thornhorn_" + (natural && view.equals("group") ? "natural" : "staged") + "_" + view
                + (AUDIT ? "_audit" : "") + ".png";
            Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), message -> {
                if (message.getContents() instanceof TranslatableContents translatable
                        && translatable.getKey().equals("screenshot.success")) saved.complete(null);
                else saved.completeExceptionally(new IllegalStateException(message.getString()));
            });
            return false;
        }
        if (!image.isDone()) return false;
        image.join();
        image = null;
        return true;
    }

    private static boolean provoke(ServerPlayer player) {
        var world = player.serverLevel();
        var goat = leader(world);
        expect(goat.blockPosition().equals(stage), "leader left the portrait mark");
        for (int i = 0; i < herdSize; i++) {
            var entity = world.getEntity(player.getPersistentData().getUUID(KEY + "goat" + i));
            if (entity instanceof Thornhorn member) member.setNoAi(false);
        }
        var at = stage.south(6);
        var husk = EntityType.HUSK.create(world);
        expect(husk != null, "cannot create living ram target");
        husk.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        husk.setNoAi(true);
        husk.setPersistenceRequired();
        expect(world.addFreshEntity(husk), "ram target insertion failed");
        attacker = husk.getUUID();
        expect(goat.hurt(world.damageSources().mobAttack(husk), 1), "real mob attack did not alert the herd");
        goat.setDeltaMovement(Vec3.ZERO);
        System.out.println("TAS_CHECK_THORNHORN_TRIGGER source=mob target=6 ram_lane=SOUTH");
        return true;
    }

    private static boolean freezeRam(ServerPlayer player) {
        var goat = leader(player.serverLevel());
        expect(goat.ramming(), "ram ended before frame capture");
        goat.setNoAi(true);
        goat.setDeltaMovement(Vec3.ZERO);
        int allies = 0;
        for (int i = 1; i < herdSize; i++) {
            var entity = player.serverLevel().getEntity(player.getPersistentData().getUUID(KEY + "goat" + i));
            if (entity instanceof Thornhorn friend) {
                if (friend.getTarget() != null) allies++;
                friend.setNoAi(true);
                friend.setDeltaMovement(Vec3.ZERO);
            }
        }
        expect(allies > 0, "hurt did not call a nearby herdmate");
        if (player.serverLevel().getEntity(attacker) instanceof Husk husk) husk.discard();
        // Network latency changes how far the leader has travelled by the first synced ram frame.
        var point = goat.position();
        frame(player, point.add(3.18, 1.15, 2.02), point.add(0, .9, .48));
        System.out.println("TAS_CHECK_THORNHORN_RAM allies=" + allies + " progress=" + goat.ramProgress(1));
        return true;
    }

    private static boolean finish(ServerPlayer player) {
        var world = player.serverLevel();
        for (int i = 0; i < herdSize; i++) {
            var entity = world.getEntity(player.getPersistentData().getUUID(KEY + "goat" + i));
            expect(entity instanceof Thornhorn && entity.isAlive(), "herd identity changed before save");
            var goat = (Thornhorn)entity;
            if (i == 0) goat.setHealth(initialHealth);
            goat.moveTo(origins[i].x, origins[i].y, origins[i].z, headings[i], 0);
            goat.setYHeadRot(headings[i]);
            goat.setYBodyRot(headings[i]);
            goat.setDeltaMovement(Vec3.ZERO);
            goat.setNoAi(false);
        }
        for (var pos : floor(stage)) {
            if (world.getBlockState(pos).is(Blocks.GRASS_BLOCK)) world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
        System.out.println("TAS_CHECK_THORNHORN_OK " + (natural ? "natural" : "staged")
            + " audit=" + AUDIT + " herd=" + herdSize);
        return true;
    }
}
