package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.WorldPressure;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Paired integrated-server fixture. Fixed encounters exercise tracking, not population frequency. */
public final class EventBench {
    private static final BlockPos SITE = new BlockPos(8, 296, 8);
    private static final int WARM = 80, SAMPLES = 100;
    private static final boolean[] PLAN = {false, true, true, false};
    private static final String PACK = "tas_event_benchmark";
    private static final List<RimeLurker> SUBJECTS = new ArrayList<>();
    private static final List<Trial> RESULTS = new ArrayList<>();
    private static CompletableFuture<Void> pending;
    private static int round, settle;
    private static boolean fixtureSpawn;
    private static Trial trial;
    private static ServerPlayer player;

    private EventBench() {}

    private static final class Trial {
        final int index;
        final boolean enabled;
        final int[] ticks = new int[SAMPLES], tagged = new int[SAMPLES], chunks = new int[SAMPLES];
        final long[] inclusive = new long[SAMPLES], vanilla = new long[SAMPLES];
        final CompletableFuture<Void> done;
        final int[] hits = new int[SAMPLES];
        int age;
        long before, id;

        Trial(int index, CompletableFuture<Void> done) {
            this.index = index;
            enabled = PLAN[index];
            this.done = done;
        }
    }

    static boolean tick(Minecraft mc) {
        if (pending != null && !pending.isDone()) return false;
        if (pending != null) pending.join();
        var server = mc.getSingleplayerServer();
        if (pending == null) {
            var owner = mc.player.getUUID();
            pending = server.submit(() -> prepare(server, owner));
            return false;
        }
        if (++settle < 60) return false;
        if (round < PLAN.length) {
            var sample = new Trial(round++, new CompletableFuture<>());
            pending = server.submit(() -> install(server, sample)).thenCompose(ignored -> sample.done);
            return false;
        }
        if (round == PLAN.length) {
            round++;
            Path output = mc.gameDirectory.toPath().resolve("eventbench-" + System.currentTimeMillis() + ".csv");
            pending = server.submit(() -> report(server, output));
            return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static void prepare(MinecraftServer server, UUID owner) {
        var level = server.overworld();
        var root = server.getWorldPath(LevelResource.DATAPACK_DIR);
        expect(root.toAbsolutePath().normalize().getParent().getFileName().toString().startsWith("tas-eventbench-"),
                "benchmark must use a new dedicated world");
        player = server.getPlayerList().getPlayer(owner);
        expect(player != null && !player.isCreative() && !player.isSpectator(), "missing survival participant");
        var chunk = level.getChunkAt(SITE);
        var section = chunk.getSection(level.getSectionIndex(SITE.getY()));
        var cells = (PalettedContainer<Holder<Biome>>) section.getBiomes();
        var peaks = level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.FROZEN_PEAKS);
        for (int i = 0; i < 64; i++) cells.set(i & 3, (i >> 2) & 3, i >> 4, peaks);
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 7; z++) {
            var feet = SITE.offset(x, 0, z);
            level.setBlock(feet.below(), Blocks.STONE.defaultBlockState(), 2);
            // Glass pens keep the same four live AIs in sight, without contact damage or falls.
            if (Math.max(Math.abs(x), Math.abs(z)) == 6 || Math.max(Math.abs(x), Math.abs(z)) <= 2 && (x != 0 || z != 0)
                    || Math.abs(x) == Math.abs(z) && Math.abs(x) >= 2) {
                for (int h = 0; h < 3; h++) level.setBlock(feet.above(h), Blocks.GLASS.defaultBlockState(), 2);
            }
        }
        // A skylight-transparent 1x2 cell limits both horizontal impulses and vertical jumps.
        // Keep the outer pen wall in place so the mobs have the same navigation space.
        level.setBlock(SITE.above(2), Blocks.GLASS.defaultBlockState(), 2);
        center(level);
        var game = level.getGameRules();
        game.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        game.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        game.getRule(GameRules.RULE_RANDOMTICKING).set(0, server);
        level.setWeatherParameters(24000, 0, false, false);
        level.setDayTime(18000);
        level.updateSkyBrightness();
        WorldPressure.record(level, "boss", "event_benchmark", 3);
        expect(WorldPressure.stage(level) == 1 && WorldEvents.habitat(level, SITE, EventKind.HUNT),
                "benchmark requires a clear, non-village mountain");
        NeoForge.EVENT_BUS.register(EventBench.class);
        game.getRule(GameRules.RULE_DOMOBSPAWNING).set(true, server);
        System.out.printf(Locale.ROOT, "TAS_EVENTBENCH_SETUP seed=%d site=%s difficulty=%s pressure=%.3f " +
                "view=%d simulation=%d order=OFF_ON_ON_OFF warm=%d samples=%d fixed_ai=4 natural_additions=blocked%n",
                level.getSeed(), SITE.toShortString(), level.getDifficulty(), WorldPressure.points(level),
                server.getPlayerList().getViewDistance(), server.getPlayerList().getSimulationDistance(), WARM, SAMPLES);
    }

    private static void center(ServerLevel level) {
        player.teleportTo(level, SITE.getX() + .5, SITE.getY(), SITE.getZ() + .5, 180, 0);
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.hurtMarked = true;
        player.fallDistance = 0;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void limit(FinalizeSpawnEvent event) {
        if (!fixtureSpawn && event.getSpawnType() == MobSpawnType.NATURAL) event.setSpawnCancelled(true);
    }

    private static void install(MinecraftServer server, Trial sample) {
        var level = server.overworld();
        WorldEvents.stop(level);
        SUBJECTS.forEach(RimeLurker::discard);
        SUBJECTS.clear();
        var dir = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        try {
            var file = dir.resolve("data/the_ancient_souls/events/defaults.json");
            Files.createDirectories(file.getParent());
            Files.writeString(dir.resolve("pack.mcmeta"), """
                    {"pack":{"pack_format":48,"description":"Fixed encounter benchmark"}}
                    """);
            Files.writeString(file, "{\"enabled\":" + sample.enabled + ",\"warning\":20,\"duration\":6000}");
        } catch (IOException e) { throw new UncheckedIOException(e); }
        var repo = server.getPackRepository();
        var ids = new ArrayList<>(repo.getSelectedIds());
        repo.reload();
        String id = "file/" + PACK;
        expect(repo.getAvailableIds().contains(id), "missing event benchmark pack");
        ids.remove(id);
        ids.add(id);
        server.reloadResources(ids).join();
        expect(WorldEvents.rules().enabled() == sample.enabled && WorldEvents.rules().warning() == 20,
                "event benchmark pack not applied");
        center(level); // Only reset between trials, before the full warm-up and AI population.
        expect(WorldEvents.start(level, SITE, EventKind.HUNT) == sample.enabled, "event toggle ineffective");
        var window = WorldEvents.current(level);
        if (sample.enabled) sample.id = window.id();
        level.getRandom().setSeed(77113);
        trial = sample;
    }

    private static void populate(ServerLevel level, Trial sample) {
        var sites = List.of(SITE.north(4), SITE.south(4), SITE.east(4), SITE.west(4));
        for (int i = 0; i < sites.size(); i++) {
            var pos = sites.get(i);
            var mob = RimeLurker.TYPE.get().create(level);
            mob.setPos(pos.getBottomCenter());
            mob.getRandom().setSeed(77113L + i);
            // The species and count are controlled. The actual NeoForge finalization, attribution,
            // pressure scaling, attack and damage listeners remain enabled on both paths.
            fixtureSpawn = true;
            try {
                EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);
            } finally { fixtureSpawn = false; }
            expect(level.addFreshEntity(mob) && EventEncounters.id(mob) == sample.id, "wrong event assignment");
            mob.setTarget(player);
            SUBJECTS.add(mob);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(ServerTickEvent.Pre e) {
        var sample = trial;
        if (sample == null) return;
        sample.before = System.nanoTime();
        try {
            var server = e.getServer();
            if (sample.age == 0 && server.getTickCount() % 20 != 0) return;
            sample.age++;
            if (sample.age == 30) populate(server.overworld(), sample);
            int index = sample.age - WARM - 1;
            if (index >= 0 && index % 20 == 0) {
                for (var mob : SUBJECTS) {
                    expect(mob.hurt(player.damageSources().playerAttack(player), 1), "benchmark strike rejected");
                    sample.hits[index]++;
                }
            }
        } catch (RuntimeException failure) { fail(sample, failure); }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void after(ServerTickEvent.Post e) {
        long end = System.nanoTime();
        var sample = trial;
        if (sample == null || sample.age <= WARM) return;
        try {
            var server = e.getServer();
            int i = sample.age - WARM - 1;
            sample.ticks[i] = server.getTickCount();
            sample.inclusive[i] = end - sample.before;
            // Minecraft stores its own duration immediately before firing ServerTickEvent.Post.
            long[] ring = server.getTickTimesNanos();
            sample.vanilla[i] = ring[server.getTickCount() % ring.length];
            sample.chunks[i] = server.overworld().getChunkSource().getLoadedChunksCount();
            expect(player.isAlive() && player.blockPosition().equals(SITE) && SUBJECTS.size() == 4,
                    "lost fixed encounter setup");
            for (var mob : SUBJECTS) {
                expect(mob.isAlive() && mob.isAddedToLevel() && !mob.isNoAi(), "lost benchmark mob");
                if (EventEncounters.id(mob) != 0) sample.tagged[i]++;
            }
            expect(sample.tagged[i] == (sample.enabled ? 4 : 0) && sample.vanilla[i] > 0 && sample.inclusive[i] > 0,
                    "invalid assignment or tick counter");
            if (i + 1 == SAMPLES) {
                expect(Arrays.stream(sample.hits).sum() == 20, "incomplete attacks");
                for (var mob : SUBJECTS) {
                    float total = mob.getPersistentData().getCompound("the_ancient_souls:world_event")
                            .getCompound("Damage").getFloat(player.getStringUUID());
                    expect(sample.enabled == (total > 0), "damage attribution mismatch");
                }
                RESULTS.add(sample);
                trial = null;
                sample.done.complete(null);
            }
        } catch (RuntimeException failure) { fail(sample, failure); }
    }

    private static void fail(Trial sample, RuntimeException failure) {
        trial = null;
        System.err.printf(Locale.ROOT, "TAS_EVENTBENCH_FAIL round=%d enabled=%s age=%d event=%d site=%s " +
                        "pos=%s motion=%s hp=%.2f alive=%s removed=%s on_ground=%s dimension=%s subjects=%d hits=%d%n",
                sample.index + 1, sample.enabled, sample.age, sample.id, SITE, player.position(),
                player.getDeltaMovement(), player.getHealth(), player.isAlive(), player.isRemoved(), player.onGround(),
                player.level().dimension().location(), SUBJECTS.size(), Arrays.stream(sample.hits).sum());
        for (var mob : SUBJECTS)
            System.err.printf(Locale.ROOT, "TAS_EVENTBENCH_MOB id=%d event=%d pos=%s hp=%.2f alive=%s added=%s ai=%s%n",
                    mob.getId(), EventEncounters.id(mob), mob.position(), mob.getHealth(), mob.isAlive(),
                    mob.isAddedToLevel(), !mob.isNoAi());
        sample.done.completeExceptionally(failure);
    }

    private static void summary(String group, List<Trial> samples) {
        long[] costs = samples.stream().flatMapToLong(w -> Arrays.stream(w.inclusive)).sorted().toArray();
        long[] vanilla = samples.stream().flatMapToLong(w -> Arrays.stream(w.vanilla)).sorted().toArray();
        var counts = samples.stream().flatMapToInt(w -> Arrays.stream(w.chunks)).summaryStatistics();
        int peak = samples.stream().flatMapToInt(w -> Arrays.stream(w.tagged)).max().orElseThrow();
        int n = costs.length;
        System.out.printf(Locale.ROOT, "TAS_EVENTBENCH %s samples=%d event_peak=%d chunks=%d..%d " +
                "inclusive_ms_median_p95_peak=%.6f,%.6f,%.6f vanilla_ms_median_p95_peak=%.6f,%.6f,%.6f%n",
                group, n, peak, counts.getMin(), counts.getMax(),
                (costs[n / 2 - 1] + costs[n / 2]) / 2e6, costs[n * 95 / 100 - 1] / 1e6, costs[n - 1] / 1e6,
                (vanilla[n / 2 - 1] + vanilla[n / 2]) / 2e6, vanilla[n * 95 / 100 - 1] / 1e6, vanilla[n - 1] / 1e6);
    }

    private static void report(MinecraftServer server, Path output) {
        WorldEvents.stop(server.overworld());
        SUBJECTS.forEach(RimeLurker::discard);
        NeoForge.EVENT_BUS.unregister(EventBench.class);
        var csv = new StringBuilder("round,enabled,server_tick,pre_to_post_ns,minecraft_ns,loaded_chunks,event_entities,real_hits\n");
        for (var sample : RESULTS) {
            summary("round=" + (sample.index + 1) + " enabled=" + sample.enabled, List.of(sample));
            for (int i = 0; i < SAMPLES; i++)
                csv.append(sample.index + 1).append(',').append(sample.enabled).append(',').append(sample.ticks[i])
                        .append(',').append(sample.inclusive[i]).append(',').append(sample.vanilla[i]).append(',')
                        .append(sample.chunks[i]).append(',').append(sample.tagged[i]).append(',')
                        .append(sample.hits[i]).append('\n');
        }
        for (boolean enabled : new boolean[]{false,true})
            summary("pooled enabled=" + enabled, RESULTS.stream().filter(t -> t.enabled == enabled).toList());
        try {
            Files.writeString(output, csv, java.nio.file.StandardOpenOption.CREATE_NEW);
        } catch (IOException e) { throw new UncheckedIOException(e); }
        System.out.println("TAS_EVENTBENCH_CSV " + output);
    }
}
