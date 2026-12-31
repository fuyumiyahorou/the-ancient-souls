package dev.theancientsouls.performance;

import dev.theancientsouls.TheAncientSouls;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ChunkUnloadTests {
    // Outside the world border. Never request a chunk or ticket for this coordinate.
    private static final ChunkPos PROBE = new ChunkPos(2_000_000, -2_000_000);
    private static final long KEY = PROBE.toLong();

    // Run the actual vanilla completion, but keep its queue local to this synchronous
    // test. Even an unfixed server can execute one callback and report a failed test.
    private static final class Barrier extends CompletableFuture<Void> {
        private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        private CompletableFuture<Void> scheduled;

        @Override public CompletableFuture<Void> thenRunAsync(Runnable task, Executor ignored) {
            return scheduled = super.thenRunAsync(task, queue::add);
        }

        void runOnce(GameTestHelper test) {
            test.assertTrue(queue.size() == 1, "Expected one queued unload");
            var callback = scheduled;
            queue.remove().run();
            test.assertTrue(callback.isDone(), "Unload callback did not complete");
            callback.join();
            test.assertTrue(queue.isEmpty(), "A stale callback immediately requeued itself");
        }
    }

    // Only the isolated holder's save dependencies are changed. Its latest chunk is
    // always null, so a successful unload removes the pending key without any I/O.
    private static ChunkHolder holder(ServerLevel level) {
        return new ChunkHolder(PROBE, ChunkLevel.MAX_LEVEL + 1, level, level.getChunkSource().getLightEngine(),
                (pos, current, next, set) -> {}, (pos, boundary) -> List.of());
    }

    @SuppressWarnings("unchecked")
    private static Long2ObjectLinkedOpenHashMap<ChunkHolder> pending(ChunkMap map) throws ReflectiveOperationException {
        var field = ChunkMap.class.getDeclaredField("pendingUnloads");
        field.setAccessible(true);
        return (Long2ObjectLinkedOpenHashMap<ChunkHolder>)field.get(map);
    }

    private static Barrier depend(ChunkHolder holder) throws ReflectiveOperationException {
        var method = ChunkHolder.class.getDeclaredMethod("addSaveDependency", CompletableFuture.class);
        method.setAccessible(true);
        var barrier = new Barrier();
        method.invoke(holder, barrier);
        if (holder.getSaveSyncFuture() != barrier) throw new IllegalStateException("Unexpected dependency chain");
        return barrier;
    }

    private static void schedule(ChunkMap map, ChunkHolder holder) throws ReflectiveOperationException {
        var method = ChunkMap.class.getDeclaredMethod("scheduleUnload", long.class, ChunkHolder.class);
        method.setAccessible(true);
        method.invoke(map, KEY, holder);
    }

    @GameTest(template = "empty", batch = "chunk_unload")
    public static void reclaimedHolderDoesNotSpin(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var map = level.getChunkSource().chunkMap;
        var pending = pending(map);
        var original = holder(level);
        var replacement = holder(level);
        test.assertTrue(!pending.containsKey(KEY), "Probe key already in use");
        try {
            for (boolean replace : new boolean[]{false, true}) {
                pending.put(KEY, original);
                var barrier = depend(original);
                schedule(map, original);
                barrier.complete(null);
                pending.remove(KEY);
                if (replace) pending.put(KEY, replacement);
                original.increaseGenerationRefCount();
                try {
                    test.assertTrue(!original.isReadyForSaving() && original.getSaveSyncFuture().isDone(),
                            "Expected a live generation reference after save sync");
                    barrier.runOnce(test);
                    test.assertTrue(original.getGenerationRefCount() == 1, "Generation reference lost");
                    test.assertTrue(pending.get(KEY) == (replace ? replacement : null), "Changed a new owner's entry");
                } finally {
                    original.decreaseGenerationRefCount();
                }
            }
            // Reclaiming a holder does not prevent its own subsequent unload.
            pending.put(KEY, original);
            var finalSave = depend(original);
            schedule(map, original);
            finalSave.complete(null);
            finalSave.runOnce(test);
            test.assertTrue(!pending.containsKey(KEY), "Subsequent owned unload was dropped");
        } finally {
            pending.remove(KEY, original);
            pending.remove(KEY, replacement);
        }
        System.out.println("TAS_UNLOAD reclaimed=skipped replacement=kept requeues=0 next_unload=ok");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "chunk_unload")
    public static void ownedUnloadAwaitsLatestDependency(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var map = level.getChunkSource().chunkMap;
        var pending = pending(map);
        var original = holder(level);
        test.assertTrue(!pending.containsKey(KEY), "Probe key already in use");
        pending.put(KEY, original);
        try {
            var first = depend(original);
            schedule(map, original);
            test.assertTrue(first.queue.isEmpty() && !original.isReadyForSaving(), "Ignored initial save dependency");
            first.complete(null);
            var second = depend(original);
            first.runOnce(test);
            test.assertTrue(pending.get(KEY) == original && second.scheduled != null && second.queue.isEmpty(),
                    "Pending unload did not wait for the new save dependency");
            second.complete(null);
            second.runOnce(test);
            test.assertTrue(!pending.containsKey(KEY) && original.isReadyForSaving(), "Latest save never completed");
        } finally {
            pending.remove(KEY, original);
        }
        System.out.println("TAS_UNLOAD save_barriers=2 owned_retry=ok pending=cleared");
        test.succeed();
    }
}
