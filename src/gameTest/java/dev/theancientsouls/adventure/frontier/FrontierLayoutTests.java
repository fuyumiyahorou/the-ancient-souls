package dev.theancientsouls.adventure.frontier;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.adventure.frontier.FrontierSite.*;
import static java.lang.Math.abs;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierLayoutTests {
    private static final String BATCH = "frontier_layout";

    @GameTest(template = "empty", batch = BATCH)
    public static void frontierPaths(GameTestHelper t) {
        for (int kind = 0; kind < 6; kind++) {
            Set<BitSet> shapes = new HashSet<>();
            for (long seed : new long[]{0, 1, 42, 85, 170, -1}) {
                var plan = new Grid();
                FrontierLayout.build(new FrontierSite(BlockPos.ZERO, kind, 5, seed), plan);
                shapes.add(plan.shape);
                String where = " in kind " + kind + ", seed " + seed;
                var visited = plan.walk();
                for (int x = -2; x <= 2; x++)
                    t.assertTrue(visited.contains(new BlockPos(x, 1, RADIUS)), "south entrance" + where);
                for (int z = -1; z <= 1; z++)
                    t.assertTrue(visited.contains(new BlockPos(-RADIUS, 1, z)), "west entrance" + where);
                for (var p : plan.guards) {
                    t.assertTrue(visited.contains(p), "guard out of reach " + p + where);
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                        var q = p.offset(dx, 0, dz);
                        t.assertTrue(plan.full(q.below()) && plan.clear(q) && plan.at(q.above(2)).isAir(),
                                "blocked guard pad " + q + where);
                    }
                }
                t.assertTrue(plan.guards[5].getY() > plan.guards[0].getY(), "no elevated stronghold" + where);
                for (var p : plan.caches)
                    t.assertTrue(visited.contains(p.south()), "cache out of reach " + p + where);
                if (kind == 5) {
                    // The same open tile exists in every chamber regardless of passages and chest positions.
                    for (int x = -10; x <= 10; x += 5) for (int z = -10; z <= 10; z += 5) {
                        if (abs(x) + abs(z) == 20 || x == 0 && z == 0) continue;
                        t.assertTrue(visited.contains(new BlockPos(x + 2, 1, z + 1)),
                                "sealed chamber " + x + "," + z + where);
                    }
                }
            }
            t.assertTrue(shapes.size() > 1, "no variation in silhouette for kind " + kind);
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void frontierPools(GameTestHelper t) {
        var plan = new Grid();
        FrontierLayout.build(new FrontierSite(BlockPos.ZERO, 3, 0, 42), plan);
        int water = 0;
        for (var p : plan.blocks.keySet()) if (plan.at(p).is(Blocks.WATER)) {
            water++;
            t.assertTrue(plan.full(p.below()), "missing pool bed " + p);
            for (var dir : Direction.Plane.HORIZONTAL) {
                var rim = p.relative(dir);
                t.assertTrue(plan.full(rim) || plan.at(rim).is(Blocks.WATER), "leaking pool " + rim);
            }
        }
        t.assertTrue(water > 0, "dry court");
        t.succeed();
    }

    private static final class Grid implements FrontierLayout.Sink {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final BlockPos[] guards = new BlockPos[6], caches = new BlockPos[3];
        final BitSet shape = new BitSet();
        boolean marked;

        @Override public void block(int x, int y, int z, BlockState state) {
            if (marked || abs(x) > RADIUS || abs(z) > RADIUS || y < 0 || y > HEIGHT)
                throw new AssertionError("late or out of bounds placement");
            var p = new BlockPos(x, y, z);
            blocks.put(p, state);
            int w = 2 * RADIUS + 1;
            if (y > 0 && !state.isAir()) shape.set((y * w + z + RADIUS) * w + x + RADIUS);
        }

        @Override public void guard(int x, int y, int z, int index) {
            marked = true;
            guards[index] = new BlockPos(x, y, z);
        }

        @Override public void loot(int x, int y, int z, int index) {
            marked = true;
            var p = new BlockPos(x, y, z);
            if (!clear(p) || !full(p.below())) throw new AssertionError("unsafe cache " + p);
            caches[index] = p;
            blocks.put(p, Blocks.CHEST.defaultBlockState());
        }

        BlockState at(BlockPos p) {
            return blocks.getOrDefault(p, (p.getY() == 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState());
        }

        boolean full(BlockPos p) {
            return at(p).isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, p);
        }

        boolean clear(BlockPos p) {
            return at(p).isAir() && at(p.above()).isAir();
        }

        // Dry two-block routes, no mining, swimming, parkour across gaps or web traversal.
        Set<BlockPos> walk() {
            var queue = new ArrayDeque<BlockPos>();
            var visited = new HashSet<BlockPos>();
            var start = new BlockPos(0, 1, RADIUS);
            if (!clear(start) || !full(start.below())) throw new AssertionError("blocked south entrance");
            queue.add(start);
            visited.add(start);
            while (!queue.isEmpty()) {
                var p = queue.remove();
                for (var dir : Direction.Plane.HORIZONTAL) {
                    var next = p.relative(dir);
                    if (abs(next.getX()) > RADIUS || abs(next.getZ()) > RADIUS) continue;
                    for (int dy = -1; dy <= 1; dy++) {
                        var q = next.above(dy);
                        if (q.getY() < 1 || visited.contains(q) || !clear(q)) continue;
                        if (dy == 1 && !at(p.above(2)).isAir() || dy == -1 && !at(q.above(2)).isAir()) continue;
                        var floor = q.below();
                        if (at(floor).is(Blocks.CHEST)
                                || !(at(floor).getBlock() instanceof StairBlock || full(floor))) continue;
                        visited.add(q);
                        queue.add(q);
                    }
                }
            }
            return visited;
        }
    }
}
