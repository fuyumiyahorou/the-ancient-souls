package dev.theancientsouls.check;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.expedition.ExpeditionOres.Seam;
import dev.theancientsouls.expedition.TrialSpire;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.world.Climate;
import dev.theancientsouls.world.RegionalBiomeSource;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Two launches, one disposable save. Probe noise first, then decorate only via getChunk. */
public final class ExpeditionCheck {
    private static final String KEY = "tas_save_check:expedition_";
    private static final int LIMIT = 6;
    private static final RandomSource sample = RandomSource.create(77113);
    private static CompletableFuture<Boolean> work;
    private static Vec3 home;
    private static int step, attempts, retries;

    public static boolean tick(Minecraft mc, boolean reopen) {
        if (work != null) {
            if (!work.isDone()) return false;
            if (work.join()) return true;
            work = null;
        }
        if (mc.screen != null || mc.player.tickCount < 5) return false;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        work = server.submit(() -> inspect(server.getPlayerList().getPlayer(id), reopen));
        return false;
    }

    private static boolean inspect(ServerPlayer player, boolean reopen) {
        var server = player.serverLevel().getServer();
        var world = server.overworld();
        var nether = server.getLevel(Level.NETHER);
        var end = server.getLevel(Level.END);
        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                && world.getSeed() == Long.getLong("tas.seedNumber", 77113L)
                && world.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource
                && nether != null && end != null, "wrong expedition fixture");
        if (reopen) {
            pressure(world, 3, 5);
            expect(!WorldPressure.record(end, "boss", KEY + 1, 1), "forgot boss identity");
            return verify(player, true);
        }
        switch (step) {
            case 0 -> {
                pressure(world, 0, 0);
                home = player.position();
                player.setInvulnerable(true);
            }
            case 1 -> { if (!ore(player, world, Seam.RIME, true)) return false; }
            case 2, 4 -> {
                player.teleportTo(nether, 8.5, 130, 8.5, 0, 0);
                expect(player.serverLevel() == nether, "Nether visit failed");
                pressure(world, 1, 0);
                try {
                    expect(server.getCommands().getDispatcher().execute("taspressure",
                            player.createCommandSourceStack()) == 1, "player pressure command");
                } catch (CommandSyntaxException e) {
                    throw new IllegalStateException("player pressure command failed", e);
                }
                System.out.println("TAS_EXPEDITION visit=" + step / 2 + " command=ok");
            }
            case 3, 5 -> {
                player.teleportTo(world, home.x, home.y, home.z, 0, 0);
                expect(player.serverLevel() == world, "Nether return failed");
                pressure(world, 1, 0);
            }
            case 6 -> { if (!ore(player, world, Seam.RIME, false)) return false; }
            case 7 -> { if (!tower(player, world, 1)) return false; }
            case 8 -> { if (!ore(player, nether, Seam.PYRE, true)) return false; }
            case 9 -> {
                record(world, 1, 2);
                pressure(world, 2, 2);
            }
            case 10 -> { if (!ore(player, nether, Seam.PYRE, false)) return false; }
            case 11 -> { if (!ore(player, end, Seam.CHIME, true)) return false; }
            case 12 -> {
                record(nether, 3, 5);
                pressure(world, 3, 5);
            }
            case 13 -> { if (!ore(player, end, Seam.CHIME, false)) return false; }
            case 14 -> { if (!tower(player, world, 3)) return false; }
            default -> {
                if (!verify(player, false)) return false;
                player.setInvulnerable(false);
                return true;
            }
        }
        attempts = 0;
        step++;
        return false;
    }

    private static void record(ServerLevel level, int first, int last) {
        for (int i = first; i <= last; i++) {
            expect(WorldPressure.record(level, "boss", KEY + i, 3)
                    && !WorldPressure.record(level, "boss", KEY + i, 1), "boss deduplication " + i);
        }
    }

    private static void pressure(ServerLevel world, int stage, int bosses) {
        double time = world.getGameTime();
        double wanted = (stage == 0 ? 0 : 15) + 50.0 * bosses / (bosses + 2)
                + 10 * time / (time + Climate.DAYS_PER_YEAR * 24000.0);
        for (var level : world.getServer().getAllLevels()) {
            double actual = WorldPressure.points(level);
            // The shared generation snapshot updates at most 20 game ticks behind the clock.
            expect(Math.abs(actual - wanted) <= 200.0 / (Climate.DAYS_PER_YEAR * 24000) && WorldPressure.stage(level) == stage
                    && WorldPressure.generationStage(level) == stage,
                    "pressure " + level.dimension() + " actual=" + actual + " expected=" + wanted);
        }
        System.out.println("TAS_EXPEDITION stage=" + stage + " points=" + WorldPressure.points(world));
    }

    private static boolean ore(ServerPlayer player, ServerLevel level, Seam seam, boolean before) {
        String key = KEY + seam + before;
        expect(++attempts <= LIMIT, "no matching chunk " + key);
        var chunk = candidate(level, seam, before);
        BlockPos at = null;
        for (int i = 0; i < 4; i++) {
            var pos = seam.center(level.getSeed(), chunk.getPos().x, chunk.getPos().z, i);
            if (seam.habitat(chunk.getNoiseBiome(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2))
                    && chunk.getBlockState(pos).is(before ? Ore55Check.dormant(seam) : mineral(seam))) {
                at = pos;
                break;
            }
        }
        if (before) {
            expect(count(chunk, seam) == 0, "early ore " + seam);
        }
        if (at == null) return false;
        mark(player, chunk, at, key);
        return true;
    }

    private static Block host(Seam seam) {
        return switch (seam) {
            case RIME -> Blocks.STONE;
            case PYRE -> Blocks.NETHERRACK;
            case CHIME -> Blocks.END_STONE;
        };
    }

    private static Block mineral(Seam seam) {
        return switch (seam) {
            case RIME -> ExpeditionOres.RIME_ORE.get();
            case PYRE -> ExpeditionOres.PYRE_ORE.get();
            case CHIME -> ExpeditionOres.CHIME_ORE.get();
        };
    }

    private static int count(LevelChunk chunk, Seam seam) {
        var pos = chunk.getPos();
        var block = mineral(seam);
        int total = 0;
        for (var at : BlockPos.betweenClosed(pos.getMinBlockX(), seam.minY(), pos.getMinBlockZ(),
                pos.getMaxBlockX(), seam.maxY(), pos.getMaxBlockZ())) {
            if (chunk.getBlockState(at).is(block)) total++;
        }
        return total;
    }

    private static boolean tower(ServerPlayer player, ServerLevel level, int stage) {
        expect(++attempts <= LIMIT, "no natural tower at " + stage);
        var chunk = candidate(level, null, stage == 1);
        var base = TrialSpire.center(chunk);
        if (base == null) return false;
        locked(chunk, base, stage);
        mark(player, chunk, base, KEY + "tower" + stage);
        return true;
    }

    private static void locked(LevelChunk chunk, BlockPos base, int stage) {
        expect(base.equals(TrialSpire.center(chunk)) && TrialSpire.stage(chunk) == stage, "tower changed " + base);
        int floors = TrialSpire.floors(chunk);
        expect(floors == TrialSpire.FLOORS && !TrialSpire.cleared(chunk, floors - 1), "tower roof changed " + base);
        for (int gate = 0; gate < floors - 1; gate++) {
            var pos = base.offset((gate & 1) == 1 ? 4 : -4, 5 * gate + 1, 4);
            expect(!TrialSpire.cleared(chunk, gate) && chunk.getBlockEntity(pos) instanceof BarrelBlockEntity barrel
                    && barrel.getPersistentData().getLong("the_ancient_souls:spire_cache") == base.asLong()
                    && barrel.getLootTable() == null && barrel.isEmpty(), "tower chest unlocked or missing " + pos);
        }
    }

    private static void mark(ServerPlayer player, LevelChunk chunk, BlockPos at, String key) {
        chunk.setInhabitedTime(62000);
        chunk.setUnsaved(true);
        player.getPersistentData().putLong(key, at.asLong());
        System.out.println("TAS_EXPEDITION " + key + " pos=" + at.toShortString() + " chunks=" + attempts);
    }

    private static BlockPos saved(ServerPlayer player, String key) {
        expect(player.getPersistentData().contains(key), "missing position " + key);
        return BlockPos.of(player.getPersistentData().getLong(key));
    }

    private static boolean verify(ServerPlayer player, boolean reopen) {
        var server = player.serverLevel().getServer();
        for (var seam : Seam.values()) {
            var level = server.getLevel(switch (seam) {
                case RIME -> Level.OVERWORLD;
                case PYRE -> Level.NETHER;
                case CHIME -> Level.END;
            });
            for (boolean before : new boolean[]{true, false}) {
                var at = saved(player, KEY + seam + before);
                var chunk = level.getChunkAt(at);
                if (before && chunk.getBlockState(at).is(Ore55Check.dormant(seam)) && ++retries < 160) return false;
                int blocks = count(chunk, seam);
                expect(chunk.getInhabitedTime() >= 62000 && chunk.getBlockState(at).is(mineral(seam))
                        && blocks >= 1 && blocks <= 4, "changed ore " + seam + " " + at);
                System.out.println("TAS_EXPEDITION reopen=" + reopen + " seam=" + seam + " before=" + before
                        + " blocks=" + blocks + " at=" + at.toShortString());
            }
        }
        for (int stage : new int[]{1, 3}) {
            var base = saved(player, KEY + "tower" + stage);
            var chunk = server.overworld().getChunkAt(base);
            expect(chunk.getInhabitedTime() >= 62000, "tower regenerated " + base);
            locked(chunk, base, stage);
            System.out.println("TAS_EXPEDITION reopen=" + reopen + " tower=" + stage + " locked=" + base.toShortString());
        }
        return true;
    }

    // Separate hemispheres before and after unlock. No candidate is adjacent to spawn or a portal.
    private static LevelChunk candidate(ServerLevel level, Seam seam, boolean before) {
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        long seed = level.getSeed();
        for (int n = 0; n < 24000; n++) {
            int x = (before ? -1 : 1) * (72 + sample.nextInt(480)), z = sample.nextInt(1024) - 512;
            if (seam == null) {
                if (!TrialSpire.candidate(seed, x, z)
                        || !level.getUncachedNoiseBiome(x * 4 + 2, 16, z * 4 + 2).is(Biomes.PLAINS)
                        || !flat(level, x * 16 + 8, z * 16 + 8)) continue;
                return level.getChunk(x, z);
            }
            if (!seam.candidate(seed, x, z)) continue;
            for (int i = 0; i < 4; i++) {
                var at = seam.center(seed, x, z, i);
                if (!seam.habitat(level.getUncachedNoiseBiome(at.getX() >> 2, at.getY() >> 2, at.getZ() >> 2))) continue;
                var column = generator.getBaseColumn(at.getX(), at.getZ(), level, source.randomState());
                if (column.getBlock(at.getY()).is(host(seam)) && column.getBlock(at.getY() + 5).is(host(seam)))
                    return level.getChunk(x, z);
            }
        }
        throw new IllegalStateException("no noise sample at step " + step);
    }

    private static boolean flat(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int dx = -6; dx <= 6; dx += 6) for (int dz = -6; dz <= 6; dz += 6) {
            int y = source.getGenerator().getBaseHeight(x + dx, z + dz, Heightmap.Types.OCEAN_FLOOR_WG,
                    level, source.randomState());
            low = Math.min(low, y);
            high = Math.max(high, y);
            if (low <= level.getSeaLevel() || high - low > 3) return false;
        }
        return true;
    }
}
