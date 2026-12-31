package dev.theancientsouls.souls;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.TheAncientSouls;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SoulDropBenchmarkTests {
    private static final int WARMUPS = 6;
    private static final int SAMPLES = 10;
    private static final int DEPOSITS = 4096;

    @GameTest(template = "empty", batch = "soul_drop_benchmark")
    public static void compareFarmLayouts(GameTestHelper test) {
        var center = test.absolutePos(new BlockPos(2, 1, 2));
        var origin = new Vec3((center.getX() & ~15) + .5, center.getY() + 32.5, (center.getZ() & ~15) + .5);
        measure(test, origin, 1);
        measure(test, origin, 8);
        test.succeed();
    }

    private static void measure(GameTestHelper test, Vec3 origin, int floors) {
        var world = test.getLevel();
        var positions = new Vec3[64 * floors];
        var orbs = new SoulOrb[positions.length];
        var box = new AABB(origin, origin.add(14, 8 * (floors - 1), 14)).inflate(.5);
        var oldTimes = new long[SAMPLES];
        var newTimes = new long[SAMPLES];
        var oldSites = new SoulOrb.DropSites(256);
        var newSites = new SoulOrb.DropSites();
        test.assertTrue(world.getEntitiesOfClass(SoulOrb.class, box).isEmpty(), "farm area already occupied");
        try {
            for (int i = 0; i < positions.length; i++) {
                positions[i] = origin.add(2 * (i % 8), 8 * (i / 64), 2 * (i / 8 % 8));
                orbs[i] = new SoulOrb(Souls.ORB.get(), world);
                orbs[i].setPos(positions[i]);
                test.assertTrue(world.addFreshEntity(orbs[i]), "missing farm orb");
            }
            // Same entity IDs and positions for both capacities. Alternate order to share JIT/GC drift.
            for (int round = -WARMUPS; round < SAMPLES; round++) {
                for (int pass = 0; pass < 2; pass++) {
                    boolean baseline = (round & 1) == pass;
                    long elapsed = sample(test, baseline ? oldSites : newSites, positions, orbs);
                    if (round >= 0) (baseline ? oldTimes : newTimes)[round] = elapsed;
                }
                test.assertTrue(world.getEntitiesOfClass(SoulOrb.class, box).size() == positions.length,
                        "farm fragmented into extra stacks");
            }
            LogUtils.getLogger().info("Soul deposit A/B: floors={} outlets={} drops={} warmups={} old_ns={} new_ns={}",
                    floors, orbs.length, DEPOSITS, WARMUPS, Arrays.toString(oldTimes), Arrays.toString(newTimes));
        } finally {
            for (SoulOrb orb : orbs) if (orb != null) orb.discard();
        }
    }

    private static long sample(GameTestHelper test, SoulOrb.DropSites sites, Vec3[] positions, SoulOrb[] orbs) {
        var world = test.getLevel();
        var tag = new CompoundTag();
        tag.putInt("SoulValue", 1);
        tag.putInt("Age", 5999);
        for (SoulOrb orb : orbs) orb.readAdditionalSaveData(tag);
        int waves = DEPOSITS / positions.length;
        long start = System.nanoTime();
        for (int wave = 0; wave < waves; wave++) {
            for (int i = 0; i < positions.length; i++) {
                SoulOrb.drop(world, positions[i], 1 + i % 7, sites);
            }
        }
        long elapsed = System.nanoTime() - start;
        for (int i = 0; i < orbs.length; i++) {
            orbs[i].addAdditionalSaveData(tag);
            test.assertTrue(orbs[i].isAlive() && tag.getInt("Age") == 0
                    && tag.getInt("SoulValue") == 1 + waves * (1 + i % 7), "outlet balance or lifetime changed");
        }
        return elapsed;
    }

    @GameTest(template = "empty", batch = "soul_drop_benchmark")
    public static void threeAliasedOutlets(GameTestHelper test) {
        var world = test.getLevel();
        var origin = test.absolutePos(new BlockPos(2, 1, 2)).getCenter().add(0, 16, 0);
        // A 64-block rise plus four blocks south advances the hash by exactly 2048.
        for (int wave = 0; wave < 12; wave++) {
            for (int i = 0; i < 3; i++) SoulOrb.drop(world, origin.add(0, 64 * i, 4 * i), i + 1);
        }
        for (int i = 0; i < 3; i++) {
            var found = world.getEntitiesOfClass(SoulOrb.class, AABB.ofSize(origin.add(0, 64 * i, 4 * i), 2, 2, 2));
            test.assertTrue(found.size() == 1 && found.getFirst().saveWithoutId(new CompoundTag())
                    .getInt("SoulValue") == 12 * (i + 1), "aliased sites swallowed a deposit");
            found.getFirst().discard();
        }
        test.succeed();
    }
}
