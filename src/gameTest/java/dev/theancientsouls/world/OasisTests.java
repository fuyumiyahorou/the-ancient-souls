package dev.theancientsouls.world;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OasisTests {
    private static final String BATCH = "dryland_oases";
    private static final int WRITE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record Shelf(ServerLevel level, LevelChunk chunk, BlockPos ground, BlockState[] previous) {}

    private static int index(int x, int z, int dy) {
        return ((x * 16 + z) * 14) + dy + 5;
    }

    // All writes are confined to the template's center chunk and restored after each test.
    private static Shelf shelf(GameTestHelper test) {
        var level = test.getLevel();
        var sample = test.absolutePos(new BlockPos(16, 8, 16));
        var chunk = level.getChunkAt(sample);
        var ground = chunk.getPos().getBlockAt(8, sample.getY(), 8);
        var previous = new BlockState[16 * 16 * 14];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
            for (int dy = -5; dy <= 8; dy++) {
                var pos = chunk.getPos().getBlockAt(x, ground.getY() + dy, z);
                previous[index(x, z, dy)] = level.getBlockState(pos);
                Block block = dy < 0 ? Blocks.SANDSTONE : dy == 0 ? Blocks.SAND : Blocks.AIR;
                if (!previous[index(x, z, dy)].is(block))
                    level.setBlock(pos, block.defaultBlockState(), WRITE);
            }
        return new Shelf(level, chunk, ground, previous);
    }

    private static void restore(Shelf shelf) {
        var chunk = shelf.chunk();
        var level = shelf.level();
        int y = shelf.ground().getY();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
            for (int dy = 8; dy >= -5; dy--) {
                var pos = chunk.getPos().getBlockAt(x, y + dy, z);
                var old = shelf.previous()[index(x, z, dy)];
                if (level.getBlockState(pos) != old) level.setBlock(pos, old, WRITE);
            }
    }

    private static void inspectBank(GameTestHelper test, LevelChunk chunk, BlockPos spring) {
        int reeds = 0, surface = 0, logs = 0, leaves = 0, grass = 0, branches = 0;
        boolean exit = false, shade = false;
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            var column = spring.offset(x, 0, z);
            boolean canopy = false;
            for (int y = -1; y <= 8; y++) {
                var at = column.above(y);
                var state = chunk.getBlockState(at);
                if (state.is(Blocks.ACACIA_LOG)) logs++;
                if (state.is(Blocks.ACACIA_LEAVES)) {
                    leaves++;
                    canopy = true;
                    test.assertTrue(state.getValue(LeavesBlock.DISTANCE) < 7, "orphaned acacia leaves");
                }
                if (state.is(Blocks.SHORT_GRASS)) grass++;
                if (state.is(Blocks.SUGAR_CANE)) {
                    test.assertTrue(state.canSurvive(test.getLevel(),at), "unsupported cane");
                    reeds++;
                }
                if (state.is(Materials.DRY_BRANCHES.get())) branches++;
                if (!state.is(Blocks.WATER)) continue;
                test.assertTrue(y <= 0 && Math.abs(x) <= 3 && Math.abs(z) <= 3 && state.getFluidState().isSource(),
                        "water outside basin or flowing at " + at);
                if (y == 0) surface++;
                var bottom = chunk.getBlockState(at.below());
                boolean shallow = y == 0 && !bottom.is(Blocks.WATER);
                test.assertTrue(bottom.is(Blocks.WATER) || bottom.isFaceSturdy(chunk, at.below(), Direction.UP),
                        "unsupported source at " + at);
                for (var direction : Direction.Plane.HORIZONTAL) {
                    var bank = at.relative(direction);
                    var next = chunk.getBlockState(bank);
                    if (next.is(Blocks.WATER)) continue;
                    test.assertTrue(next.isFaceSturdy(chunk, bank, direction.getOpposite()),
                            "leaking bank at " + bank);
                    if (shallow && chunk.getBlockState(bank.above()).isAir()
                            && chunk.getBlockState(bank.above(2)).isAir()
                            && chunk.getBlockState(bank.relative(direction).above()).isAir()) exit = true;
                }
            }
            if (canopy && chunk.getBlockState(column.above()).isFaceSturdy(chunk, column.above(), Direction.UP)
                    && chunk.getBlockState(column.above(2)).isAir()
                    && chunk.getBlockState(column.above(3)).isAir()) shade = true;
        }
        test.assertTrue(surface >= 12 && surface < 45 && exit, "no irregular shallow walk-out bank");
        test.assertTrue(logs >= 4 && leaves >= 10 && shade, "missing tree or two-block resting space");
        test.assertTrue(reeds>=2,"missing cane");
        System.out.println("TAS_OASIS_BANK sources="+surface+" shade="+shade+" walkout="+exit+" reeds="+reeds);
        test.assertTrue(grass > 0 && branches > 0, "no early forage on the dry bank");
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void oneDeterministicSitePerRegion(GameTestHelper test) {
        int changed = 0;
        var bearings = new java.util.HashSet<BlockPos>();
        for (int rx = -8; rx <= 8; rx++) for (int rz = -8; rz <= 8; rz++) {
            int prior = -1;
            for (long seed : new long[]{77113L, -9137L, 1L}) {
                int count = 0, selected = -1;
                for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) {
                    int cx = rx * 4 + dx, cz = rz * 4 + dz;
                    boolean accepted = Oasis.candidate(seed, cx, cz);
                    test.assertTrue(accepted == Oasis.candidate(seed, cx, cz),
                            "oasis candidate changed for the same seed and chunk");
                    if (!accepted) continue;
                    test.assertTrue((dx == 1 || dx == 2) && (dz == 1 || dz == 2),
                            "oasis candidate touched a region boundary");
                    count++;
                    selected = dx * 4 + dz;
                    var spring = new BlockPos(cx * 16 + 7, 67, cz * 16 + 8);
                    var vent = OasisBank.vent(spring);
                    test.assertTrue(vent.distManhattan(spring) == 1 && vent.getY() == spring.getY(), "bad vent offset");
                    bearings.add(vent.subtract(spring));
                }
                test.assertTrue(count == 1, "oasis region had " + count + " candidates");
                if (prior >= 0 && selected != prior) changed++;
                prior = selected;
            }
        }
        test.assertTrue(bearings.size()==4, "missing spring rotations");
        System.out.println("TAS_OASIS_REGIONS checked=867 rotations="+bearings.size());
        test.assertTrue(changed > 30, "oasis placement did not vary with seed");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void refusesUnsafeTerrainWithoutPartialWork(GameTestHelper test) {
        var shelf = shelf(test);
        try {
            var level = shelf.level();
            var chunk = shelf.chunk();
            var middle = shelf.ground();
            test.assertTrue(OasisPlot.find(chunk) != null && Oasis.locate(chunk) == null,
                    "natural dry shelf had no candidate or an old oasis marker");
            for (var blocked : new BlockPos[]{middle, middle.above(), middle.below(2)}) {
                var old = level.getBlockState(blocked);
                level.setBlock(blocked, Blocks.CHEST.defaultBlockState(), WRITE);
                test.assertTrue(!Oasis.build(level, chunk)
                        && level.getBlockState(blocked).is(Blocks.CHEST)
                        && Oasis.locate(chunk) == null,
                        "oasis replaced a protected block or made a partial pool at " + blocked);
                level.setBlock(blocked, old, WRITE);
            }
            level.setBlock(middle, Blocks.WATER.defaultBlockState(), WRITE);
            test.assertTrue(!Oasis.build(level, chunk) && level.getBlockState(middle).is(Blocks.WATER)
                    && Oasis.locate(chunk) == null, "oasis filled an existing water site");
            level.setBlock(middle, Blocks.SAND.defaultBlockState(), WRITE);
            level.setBlock(middle, Blocks.FARMLAND.defaultBlockState(), WRITE);
            test.assertTrue(!Oasis.build(level, chunk) && level.getBlockState(middle).is(Blocks.FARMLAND)
                    && Oasis.locate(chunk) == null, "oasis replaced a farm");
            level.setBlock(middle, Blocks.SAND.defaultBlockState(), WRITE);
            level.setBlock(middle.below(2), Blocks.AIR.defaultBlockState(), WRITE);
            test.assertTrue(!Oasis.build(level, chunk) && level.getBlockState(middle.below(2)).isAir()
                    && Oasis.locate(chunk) == null, "oasis sealed an old hollow under the basin");
            level.setBlock(middle.below(2), Blocks.SANDSTONE.defaultBlockState(), WRITE);
            test.assertTrue(OasisPlot.find(chunk) != null, "protected-block refusal damaged the dry shelf");
        } finally {
            restore(shelf);
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void steppedBadlandsStaySealed(GameTestHelper test) {
        var shelf = shelf(test);
        try {
            var level = shelf.level();
            var chunk = shelf.chunk();
            int y = shelf.ground().getY();
            for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
                var surface = chunk.getPos().getBlockAt(x, y, z);
                level.setBlock(surface.below(), Blocks.TERRACOTTA.defaultBlockState(), WRITE);
                level.setBlock(surface, (x < 6 ? Blocks.AIR : Blocks.RED_SAND).defaultBlockState(), WRITE);
                if (x >= 11) level.setBlock(surface.above(), Blocks.RED_SAND.defaultBlockState(), WRITE);
            }
            var site = OasisPlot.find(chunk);
            test.assertTrue(site != null && Oasis.build(level, chunk)
                    && site.spring().equals(Oasis.locate(chunk)), "stepped red bank lost its spring");
            inspectBank(test, chunk, site.spring());
        } finally {
            restore(shelf);
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void excavatesShallowSourceAndPreservesNeighbor(GameTestHelper test) {
        var shelf = shelf(test);
        try {
            var level = shelf.level();
            var chunk = shelf.chunk();
            var site = OasisPlot.find(chunk);
            test.assertTrue(site != null, "flat sand shelf had no oasis site");
            var spring = site.spring();
            test.assertTrue((spring.getX() & 15) >= 6 && (spring.getX() & 15) <= 9
                    && (spring.getZ() & 15) >= 6 && (spring.getZ() & 15) <= 9
                    && spring.getY() == shelf.ground().getY() - 1,
                    "oasis spring escaped its safe center footprint or changed height");
            var neighbor = level.getChunkSource().getChunkNow(chunk.getPos().x + 1, chunk.getPos().z);
            var boundary = chunk.getPos().getBlockAt(15, shelf.ground().getY(), 8);
            var oldBoundary = level.getBlockState(boundary);
            test.assertTrue(Oasis.build(level, chunk), "natural dry shelf refused an oasis");
            inspectBank(test, chunk, spring);
            test.assertTrue(spring.equals(Oasis.locate(chunk))
                    && level.getFluidState(spring).isSource()
                    && level.getFluidState(spring.below()).isSource()
                    && level.getBlockState(spring.below(2)).is(Blocks.CLAY)
                    && level.getFluidState(OasisBank.vent(spring)).isSource()
                    && level.getFluidState(OasisBank.vent(spring).below()).isSource()
                    && level.getBlockState(OasisBank.vent(spring).below(2)).is(Blocks.CALCITE),
                    "oasis spring was not a two-deep source with clay and adjacent calcite");
            test.assertTrue(level.getBlockState(boundary) == oldBoundary
                    && level.getChunkSource().getChunkNow(chunk.getPos().x + 1, chunk.getPos().z) == neighbor,
                    "oasis wrote outside its footprint or loaded the adjacent chunk");
            test.assertTrue(!Oasis.build(level, chunk) && spring.equals(Oasis.locate(chunk)),
                    "old oasis was rebuilt or its marked spring was lost");
            level.setBlock(OasisBank.vent(spring).below(2), Blocks.SANDSTONE.defaultBlockState(), WRITE);
            test.assertTrue(Oasis.locate(chunk) == null, "ordinary water was reported as a spring");
        } finally {
            restore(shelf);
        }
        test.succeed();
    }
}
