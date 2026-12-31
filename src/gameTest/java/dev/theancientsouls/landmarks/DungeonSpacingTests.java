package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class DungeonSpacingTests {
    private static final int STEP = GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
    private static final int SIZE = 96;

    private static boolean candidate(WorldgenRandom source, long seed, int cx, int cz, int index, int chance) {
        source.setFeatureSeed(source.setDecorationSeed(seed,cx*16,cz*16),index,STEP);
        return source.nextFloat() < 1f / chance;
    }

    @GameTest(template = "empty", batch = "dungeon_spacing")
    public static void nearbyCandidates(GameTestHelper test) {
        int featureIndex = 0;
        var random = new WorldgenRandom(new XoroshiroRandomSource(42L));
        for (int chance : new int[]{22,13,47}) {
            int before = 0, after = 0;
            for (long seed : new long[]{77113L,-183762L,1L}) {
                // Cover the old cluster's negative x range, the axes and negative z.
                int z0 = seed == 77113L ? 262 : -SIZE/2;
                boolean[][] accepted = new boolean[SIZE][SIZE];
                for (int z=0; z<SIZE; z++) for (int x=0; x<SIZE; x++) {
                    int cx = x - SIZE/2, cz = z + z0;
                    boolean initial = candidate(random, seed, cx, cz, featureIndex, chance);
                    if (initial) before++;
                    accepted[z][x] = DungeonSpacing.allows(seed, cx, cz, featureIndex, chance);
                    if (!accepted[z][x]) continue;
                    after++;
                    test.assertTrue(initial, "spacing created a new rarity candidate");
                    for (int b=Math.max(0,z-2); b<=z; b++)
                        for (int a=Math.max(0,x-2); a<=Math.min(SIZE-1,x+2); a++)
                            if (b!=z || a!=x)
                                test.assertTrue(!accepted[b][a],"two dungeon centers within 2 chunks");
                }
                for (int z=SIZE-1; z>=0; z--) for (int x=SIZE-1; x>=0; x--) {
                    int cx = x - SIZE/2, cz = z + z0;
                    if (!candidate(random, seed, cx, cz, featureIndex, chance)) continue;
                    test.assertTrue(accepted[z][x]==DungeonSpacing.allows(seed,cx,cz,featureIndex,1),
                            "reverse order / prefiltered generation disagrees with survey");
                }
            }
            test.assertTrue(before>0 && after>before/3 && after<before*9/10, "implausible surviving count");
            System.out.printf("TAS_DUNGEON_SPACING chance=1/%d index=%d seeds=3 chunks=%d before=%d after=%d%n",
                    chance, featureIndex, SIZE*SIZE*3, before, after);
            featureIndex+=4;
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "dungeon_spacing")
    public static void reportedCluster(GameTestHelper test) {
        var random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        // Recover the original feature index from the four known 0.5.0 sites, independently
        // of the current flat GameTest generator's biome set and registry ordering.
        int[][] old = {{-312,4963},{-328,4979},{-312,4979},{4184,5379},{3976,-4973}};
        int matches = 0;
        search: for (int index=0; index<4096; index++) {
            for (int[] pos : old) {
                if (!candidate(random,77113L,pos[0] >> 4,pos[1] >> 4,index,22)) continue search;
            }
            matches++;
            int count=0;
            for (int i=0; i<3; i++) {
                if (DungeonSpacing.allows(77113L, old[i][0] >> 4, old[i][1] >> 4,index,22)) count++;
            }
            test.assertTrue(count<=1,"adjacent snow tombs in old region");
            System.out.printf("TAS_DUNGEON_CLUSTER seed=77113 index=%d before=3 after=%d%n",index,count);
        }
        test.assertTrue(matches==1,"could not replay the reference dungeon rolls");
        test.succeed();
    }

    @GameTest(template = "site", batch = "dungeon_spacing")
    public static void foundryLayers(GameTestHelper test) {
        var world = test.getLevel();
        var point = test.absolutePos(new BlockPos(12, 5, 12));
        var center = point.offset(8-(point.getX()&15),0,8-(point.getZ()&15));
        var at = center.offset(2,0,-4);
        world.setBlock(at, Blocks.BARREL.defaultBlockState(),2);
        try {
            test.assertTrue(!Dungeon.hasFoundry(world,center), "ordinary barrel suppressed a foundry");
            world.removeBlock(at,false);
            Landmarks.relic(world,at,world.random,Landmarks.Site.FOUNDRY,false);
            test.assertTrue(Dungeon.hasFoundry(world,center.above(32)), "second cavern in same column");
        } finally {
            world.removeBlock(at,false);
        }
        test.succeed();
    }
}
