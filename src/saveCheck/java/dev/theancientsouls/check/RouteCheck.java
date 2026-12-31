package dev.theancientsouls.check;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.theancientsouls.check.SaveCheck.expect;

/** The measurement mod must also run with the gameplay JAR absent. */
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
final class RouteCheck {
    private static final int STAGE_TICKS = 50;
    private static final String[] NAMES = {"camp","new","fight","return"};
    private static final List<Mob> actors = new ArrayList<>();
    private static final long[] frames = new long[8192];
    private static final BlockPos CAMP = new BlockPos(-192,196,256);
    // Fixed natural snow tomb cache coordinates for seed 77113, selected by ExploreCheck's placement survey.
    private static final List<BlockPos> CACHES = List.of(new BlockPos(4184,61,5379),
            new BlockPos(-328,65,4979), new BlockPos(3976,62,-4973));
    private static int count, step = -1;
    private static long previous, readyMs, queued, arrived;
    private static String profile;
    private static CompletableFuture<Phase> task;
    private static Phase sampling; // Only the integrated server accesses this reference.
    private static Phase current;  // Only the client accesses this reference.
    private static List<GarbageCollectorMXBean> collectors;
    private static long gcBefore, gcMsBefore;
    private static int soakSeconds, soakSamples;
    private static long soakStart, lastSample;

    private record Phase(int start, double chunkMs, boolean cold, ChunkPos target,
                         long[] ticks, long[] heap, CompletableFuture<Integer> loadedChunks) {}

    static int timeoutTicks() {
        if (profile == null) return 1800;
        return 1800 + (soakSeconds == 0 ? 0 : (15 + soakSeconds) * 30);
    }

    // NeoForge publishes Post after this tick's timing ring entry has been written.
    // Copy it immediately so even a stalled renderer cannot skip ticks or read overwritten values.
    @SubscribeEvent
    public static void sample(ServerTickEvent.Post event) {
        if (sampling == null) return;
        var server = event.getServer();
        int tick = server.getTickCount();
        int index = tick - sampling.start() - 1;
        if (index < 0) return;
        long[] ring = server.getTickTimesNanos();
        sampling.ticks()[index] = ring[tick % ring.length];
        sampling.heap()[index] = usedHeap();
        if (index == STAGE_TICKS - 1) {
            sampling.loadedChunks().complete(server.overworld().getChunkSource().getLoadedChunksCount());
            sampling = null;
        }
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        if (profile == null || step == 12) return;
        long now = System.nanoTime();
        if (previous != 0) {
            expect(count < frames.length, "frame sample overflow");
            frames[count++] = now - previous;
        }
        previous = now;
    }

    static boolean tick(Minecraft mc) {
        if (profile == null) {
            var mods = System.getProperty("the_ancient_souls.expectedMods", "");
            for (String id : mods.split(",")) if (!id.isEmpty()) expect(ModList.get().isLoaded(id),"absent " + id);
            profile = !ModList.get().isLoaded("the_ancient_souls") ? "baseline"
                    : mods.isBlank() ? "tas" : mods.replace(',', '+');
            readyMs = ManagementFactory.getRuntimeMXBean().getUptime();
            collectors = ManagementFactory.getGarbageCollectorMXBeans();
            String seconds = System.getenv("TAS_BENCH_SOAK_SECONDS");
            soakSeconds = seconds == null ? 0 : Integer.parseInt(seconds);
            expect(soakSeconds >= 0 && soakSeconds <= 3600, "invalid soak duration");
            mc.options.framerateLimit().set(120);
            mc.options.enableVsync().set(false);
        }
        if (step == 12) return soak();
        if (task != null) {
            if (!task.isDone()) return false;
            current = task.join();
            task = null;
        }
        if (current != null) {
            var target = current.target();
            // ClientLevel.hasChunk is unconditional in 1.21.1. Consult the actual client cache.
            if (arrived == 0 && target.equals(mc.player.chunkPosition())
                    && mc.level.getChunkSource().hasChunk(target.x, target.z)) arrived = System.nanoTime();
            if (!current.loadedChunks().isDone() || arrived == 0) return false;
            report();
            current = null;
        }
        if (++step == 12) return soak();
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        int next = step;
        count = 0;
        arrived = 0;
        gcBefore = gc(false);
        gcMsBefore = gc(true);
        queued = System.nanoTime();
        task = server.submit(() -> {
            var p = server.getPlayerList().getPlayer(id);
            var world = p.serverLevel();
            double chunk = 0;
            boolean cold = false;
            if (next == 0) {
                p.setGameMode(GameType.CREATIVE);
                world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                world.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
                world.setDayTime(14_000);
                platform(world, CAMP);
                move(p, CAMP);
            } else {
                var cache=CACHES.get(next/4);
                var area=cache.south(5);
                switch (next % 4) {
                    case 1 -> {
                        expect(!world.hasChunkAt(area), "route was preloaded");
                        cold = true;
                        var then = System.nanoTime();
                        world.getChunkAt(area);
                        chunk = (System.nanoTime() - then) * 1e-6;
                        if (profile.equals("baseline")) {
                            // Unmodified NeoForge never places this dungeon. Reserve a matching room
                            // for collision-free mob AI after the timed vanilla chunk request.
                            for (var pos:BlockPos.betweenClosed(area.offset(-7,-1,-7),area.offset(7,4,7))) {
                                boolean wall=Math.max(Math.abs(pos.getX()-area.getX()),Math.abs(pos.getZ()-area.getZ()))==7;
                                var block=(wall || pos.getY()<area.getY() || pos.getY()==area.getY()+4) ? Blocks.STONE_BRICKS : Blocks.AIR;
                                world.setBlock(pos,block.defaultBlockState(),2);
                            }
                        } else {
                            var be=world.getBlockEntity(cache);
                            expect(be instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity
                                    && "snow_tomb".equals(be.getPersistentData().getString("the_ancient_souls:shrine")),
                                    "missing natural tomb "+cache);
                        }
                        p.teleportTo(world,area.getX()+7.5,area.getY()+12,area.getZ()+14.5,153,22);
                        System.out.println("TAS_BENCH_SITE "+profile+" "+cache+" natural="+!profile.equals("baseline"));
                    }
                    case 2 -> {
                        p.setGameMode(GameType.SPECTATOR);
                        p.teleportTo(world,area.getX()+.5,area.getY()+1,area.getZ()+.8,180,24);
                        for (int i=0; i<3; i++) {
                            Mob golem = EntityType.IRON_GOLEM.create(world);
                            // Keep the full 1.4-wide hitbox clear of the packed ice beside the cache.
                            place(golem, world, area.offset(i==2 ? 0 : -2, 0, i==2 ? -3 : 2*i - 4));
                            for (int j=0; j<6; j++) {
                                Mob zombie = EntityType.ZOMBIE.create(world);
                                place(zombie, world, area.offset(1 + j%3,0,2*i + j/3 - 5));
                                zombie.setTarget(golem);
                            }
                        }
                    }
                    case 3 -> {
                        long damaged=actors.stream().filter(m->!m.isAlive() || m.getHealth()<m.getMaxHealth()).count();
                        expect(damaged>0, "combat never started");
                        System.out.println("TAS_BENCH_FIGHT "+profile+" round="+(next/4+1)+" damaged="+damaged);
                        actors.forEach(Entity::discard);
                        actors.clear();
                        p.setGameMode(GameType.CREATIVE);
                        var landing = CAMP.west(7);
                        cold = !world.hasChunkAt(landing);
                        long then = System.nanoTime();
                        var home = world.getChunkAt(landing);
                        chunk = (System.nanoTime() - then) * 1e-6;
                        expect(home.getBlockState(landing.below()).is(Blocks.STONE_BRICKS), "lost camp");
                        move(p,CAMP);
                    }
                }
            }
            sampling = new Phase(server.getTickCount(), chunk, cold, p.chunkPosition(),
                    new long[STAGE_TICKS], new long[STAGE_TICKS], new CompletableFuture<>());
            return sampling;
        });
        return false;
    }

    private static void place(Mob mob, ServerLevel level, BlockPos pos) {
        mob.setPos(pos.getBottomCenter());
        expect(level.noCollision(mob),"obstructed spawn "+pos);
        expect(level.addFreshEntity(mob), "spawn failed");
        actors.add(mob);
    }

    private static void platform(ServerLevel level, BlockPos center) {
        for (var pos : BlockPos.betweenClosed(center.offset(-9,-1,-9),center.offset(9,-1,9)))
            level.setBlock(pos,Blocks.STONE_BRICKS.defaultBlockState(),2);
    }

    private static void move(ServerPlayer p, BlockPos center) {
        p.teleportTo(p.serverLevel(),center.getX()-6.5,center.getY(),center.getZ()+.5,-90,4);
    }

    private static double median(long[] sorted) {
        return sorted[(sorted.length-1)/2] * .5 + sorted[sorted.length/2] * .5;
    }

    private static double ms(long[] sorted,int percentile) {
        if (percentile == 50) return median(sorted) / 1e6;
        return sorted[(sorted.length * percentile + 99)/100 - 1] / 1e6;
    }

    private static long usedHeap() {
        Runtime jvm=Runtime.getRuntime();
        return (jvm.totalMemory()-jvm.freeMemory()) >> 20;
    }

    private static long gc(boolean elapsed) {
        long total = 0;
        for (var collector : collectors) {
            long value = elapsed ? collector.getCollectionTime() : collector.getCollectionCount();
            if (value < 0) return -1;
            total += value;
        }
        return total;
    }

    private static long gcDelta(boolean elapsed) {
        long before = elapsed ? gcMsBefore : gcBefore;
        return before < 0 ? -1 : gc(elapsed) - before;
    }

    // Optional wall-clock residency observation, separate from the four short route stages.
    // Leave 15 seconds for pending chunk and render work, never force GC.
    private static boolean soak() {
        if (soakSeconds == 0) return true;
        long now = System.nanoTime();
        if (soakStart == 0) soakStart = now + 15_000_000_000L;
        if (now < soakStart) return false;
        if (lastSample == 0) {
            gcBefore = gc(false);
            gcMsBefore = gc(true);
            soakStart = lastSample = now;
        }
        if (now - lastSample < 1_000_000_000L) return false;
        lastSample = now;
        System.out.printf(Locale.ROOT,"TAS_SOAK %s,%d,%d,%d,%d,%d,%d%n",
                profile,++soakSamples,(now - soakStart)/1_000_000,usedHeap(),
                Runtime.getRuntime().totalMemory() >> 20,gcDelta(false),gcDelta(true));
        return soakSamples == soakSeconds;
    }

    private static void report() {
        int loaded = current.loadedChunks().join();
        var times = Arrays.copyOf(frames, count);
        var ticks = current.ticks();
        var heap = current.heap();
        long lastHeap = heap[heap.length - 1];
        Arrays.sort(times);
        Arrays.sort(ticks);
        Arrays.sort(heap);
        expect(times.length >= 2 && times[0] > 0 && ticks[0] > 0 && heap[0] > 0,"insufficient route data");
        System.out.printf(Locale.ROOT,"TAS_ROUTE %s,%d,%s,%d,%.3f,%.3f,%.3f,%.3f,%d,%.6f,%.1f,%d,%d,%d,"
                        + "%d,%.3f,%.3f,%.3f,%.3f,%.3f,%b,%d,%d,%d%n",
                profile,step/4 + 1,NAMES[step%4],times.length,ms(times,50),ms(times,95),ms(ticks,50),ms(ticks,95),
                lastHeap,current.chunkMs(),median(heap),readyMs,
                Arrays.stream(times).filter(ns->ns>50_000_000).count(),Arrays.stream(ticks).filter(ns->ns>50_000_000).count(),
                ticks.length,ms(times,99),ms(times,100),ms(ticks,99),ms(ticks,100),
                (arrived-queued)/1e6,current.cold(),loaded,gcDelta(false),gcDelta(true));
    }
}
