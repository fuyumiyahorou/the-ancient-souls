package dev.theancientsouls.adventure.frontier;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.adventure.frontier.FrontierSite.*;
import static dev.theancientsouls.adventure.frontier.FrontierStructure.ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierStructureTests {
    private static final String BATCH = "frontier_structure";

    @GameTest(template = "empty", batch = BATCH)
    public static void frontierPlacement(GameTestHelper t) {
        var level = t.getLevel();
        var registries = level.registryAccess();
        var structure = registries.registryOrThrow(Registries.STRUCTURE).get(ID);
        var sets = registries.registryOrThrow(Registries.STRUCTURE_SET);
        var set = sets.get(ID);
        t.assertTrue(structure instanceof FrontierStructure && set != null && set.structures().size() == 1
                && set.structures().getFirst().structure().value() == structure
                && structure.step() == GenerationStep.Decoration.TOP_LAYER_MODIFICATION, "frontier registration");
        var spread = (RandomSpreadStructurePlacement)set.placement();
        var villages = sets.getHolderOrThrow(BuiltinStructureSets.VILLAGES);
        var state = level.getChunkSource().getGeneratorState();
        int clear = 0, excluded = 0;
        t.assertTrue(spread.spacing() >= 8 && spread.spacing() <= 10 && spread.separation() >= 3, "site spacing");
        for (int x = -6; x < 6; x++) for (int z = -6; z < 6; z++) {
            var pos = spread.getPotentialStructureChunk(state.getLevelSeed(), x * spread.spacing(), z * spread.spacing());
            t.assertTrue(spread.getLocatePos(pos).equals(pos.getMiddleBlockPosition(0)), "wrong locate centre");
            boolean nearby = state.hasStructureChunkInRange(villages, pos.x, pos.z, 6);
            t.assertTrue(spread.isStructureChunk(state, pos.x, pos.z) != nearby, "village exclusion");
            if (nearby) excluded++; else clear++;
        }
        t.assertTrue(clear > 72 && excluded > 0, "no usable spread or no village exclusions");
        var biomes = registries.registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.PLAINS, Biomes.SNOWY_PLAINS, Biomes.FOREST, Biomes.WINDSWEPT_HILLS,
                Biomes.MEADOW, Biomes.SWAMP, Biomes.TAIGA, Biomes.DESERT)) {
            var biome = biomes.getHolderOrThrow(key);
            t.assertTrue(structure.biomes().contains(biome), "missing frontier habitat " + key);
            for (int i = 0; i < 6; i++) t.assertTrue(FrontierStructure.choose(biome, i, 8) == i, "missing variant " + i);
        }
        t.assertTrue(!structure.biomes().contains(biomes.getHolderOrThrow(Biomes.OCEAN))
                && FrontierStructure.survey(level.getServer().getLevel(Level.NETHER), new ChunkPos(0, 0), 0) == null
                && FrontierStructure.fresh(ChunkStatus.EMPTY, false) && !FrontierStructure.fresh(ChunkStatus.EMPTY, true)
                && !FrontierStructure.fresh(ChunkStatus.STRUCTURE_STARTS, false)
                && !FrontierStructure.fresh(ChunkStatus.FULL, false), "ocean, dimension or old-chunk guard");
        t.succeed();
    }

    private static final class Grid implements FrontierLayout.Sink {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final Map<Integer, BlockPos> guards = new HashMap<>(), caches = new HashMap<>();
        final BlockPos center;
        BoundingBox clip;
        Grid(FrontierSite site) {
            center = site.center();
            clip = site.bounds();
        }
        BlockPos at(int x, int y, int z) {
            var pos = center.offset(x, y, z);
            if (!clip.isInside(pos)) throw new AssertionError("write outside slice " + pos);
            return pos;
        }
        @Override public void block(int x, int y, int z, BlockState state) {
            if (blocks.put(at(x,y,z), state) != null) throw new AssertionError("overlapping block");
        }
        @Override public void guard(int x, int y, int z, int index) {
            if (guards.put(index, at(x,y,z)) != null) throw new AssertionError("duplicate guard");
        }
        @Override public void loot(int x, int y, int z, int index) {
            if (caches.put(index, at(x,y,z)) != null) throw new AssertionError("duplicate cache");
        }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 160)
    public static void frontierStartsAndSlices(GameTestHelper t) {
        var level = t.getLevel();
        var structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
        var context = StructurePieceSerializationContext.fromLevel(level);
        for (int kind = 0; kind < 6; kind++) {
            var origin = new ChunkPos(kind - 4, 2 - kind);
            var site = new FrontierSite(origin.getMiddleBlockPosition(91), kind, kind, -177L + kind);
            var start = new StructureStart(structure, origin, 0, new PiecesContainer(List.of(new FrontierPiece(site))));
            var loaded = StructureStart.loadStaticStart(context, start.createTag(context, origin), level.getSeed());
            t.assertTrue(loaded != null && loaded.isValid() && loaded.getPieces().size() == 1, "lost start");
            var piece = (FrontierPiece)loaded.getPieces().getFirst();
            t.assertTrue(site.equals(piece.site) && site.equals(FrontierSite.read(site.write(new CompoundTag())))
                    && site.bounds().equals(piece.getBoundingBox()), "site drift " + kind);
            var original = new Grid(site);
            FrontierLayout.build(site, original);
            var slices = new Grid(site);
            int touched = 0;
            for (int x = 2; x >= -2; x--) for (int z = 2; z >= -2; z--) {
                var owner = new ChunkPos(origin.x + x, origin.z + z);
                var box = piece.slice(site.bounds(), owner);
                if (box == null) continue;
                touched++;
                slices.clip = box;
                piece.draw(box, slices);
            }
            t.assertTrue(touched == 9 && slices.guards.size() == 6 && slices.caches.size() == 3
                    && original.blocks.equals(slices.blocks) && original.guards.equals(slices.guards)
                    && original.caches.equals(slices.caches), "sliced layout differs " + kind);
        }
        t.succeed();
    }

    private static final class Slope implements BlockGetter {
        final Map<BlockPos, BlockState> changes = new HashMap<>();
        final BlockPos center;
        BoundingBox clip;
        Slope(FrontierSite site) { center = site.center(); }
        @Override public int getMinBuildHeight() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockState getBlockState(BlockPos pos) {
            if (!clip.isInside(pos)) throw new AssertionError("neighbour read " + pos);
            var changed = changes.get(pos);
            if (changed != null) return changed;
            int x = pos.getX() - center.getX(), y = pos.getY() - center.getY(), z = pos.getZ() - center.getZ();
            if (y <= (z > RADIUS ? 5 : x < 0 ? -4 : 3)) return Blocks.STONE.defaultBlockState();
            if (x == 0 && z == 0 && y <= 12) return Blocks.OAK_LOG.defaultBlockState();
            return Blocks.AIR.defaultBlockState();
        }
        void put(BlockPos p, BlockState state) {
            if (!clip.isInside(p)) throw new AssertionError("neighbour write " + p);
            changes.put(p.immutable(), state);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void frontierProtectedContainers(GameTestHelper t) {
        var owner = new ChunkPos(-7, -7);
        var c = owner.getMiddleBlockPosition(73);
        var site = new FrontierSite(c, 1, 0, 904);
        var piece = new FrontierPiece(site);
        var terrain = new Slope(site);
        var grid = new Grid(site);
        grid.clip = terrain.clip = piece.slice(site.bounds(), owner);
        var buried = c.offset(-2, -3, 0);
        var chest = c.offset(0, 1, -7);
        var support = c.offset(0, 0, -7);
        terrain.put(buried, Blocks.CHEST.defaultBlockState());
        terrain.put(chest, Blocks.CHEST.defaultBlockState());
        terrain.put(support, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        terrain.put(c.above(10), Blocks.BEE_NEST.defaultBlockState());
        var reserved = piece.prepare(terrain.clip, terrain, terrain::put);
        piece.draw(grid.clip, grid, reserved);
        t.assertTrue(terrain.getBlockState(chest).is(Blocks.CHEST)
                && terrain.getBlockState(support).is(Blocks.CHISELED_STONE_BRICKS)
                && terrain.getBlockState(chest.above()).isAir()
                && !grid.blocks.containsKey(chest) && !grid.blocks.containsKey(support)
                && !grid.blocks.containsKey(chest.above()), "overwrote surface chest, lid or support");
        t.assertTrue(terrain.getBlockState(buried).is(Blocks.CHEST)
                && terrain.getBlockState(buried.above()).isAir()
                && terrain.getBlockState(buried.above(3)).blocksMotion()
                && terrain.getBlockState(c.above(10)).isAir(), "buried chest or canopy clearance");
        t.assertTrue(grid.guards.containsKey(1) && grid.guards.containsKey(5)
                && c.offset(0, 11, -7).equals(grid.caches.get(2))
                && grid.blocks.containsKey(c.offset(0, 10, -7)), "lost belfry garrison or upper cache");
        terrain.put(grid.caches.get(2), Blocks.BARREL.defaultBlockState());
        terrain.put(grid.guards.get(5), Blocks.SPAWNER.defaultBlockState());
        var blocked = new Grid(site);
        blocked.clip = grid.clip;
        piece.draw(blocked.clip, blocked, piece.prepare(terrain.clip, terrain, terrain::put));
        t.assertTrue(!blocked.caches.containsKey(2) && !blocked.guards.containsKey(5)
                && blocked.guards.containsKey(1) && terrain.getBlockState(grid.caches.get(2)).is(Blocks.BARREL)
                && terrain.getBlockState(grid.guards.get(5)).is(Blocks.SPAWNER), "direct container collision");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void frontierFootings(GameTestHelper t) {
        t.assertTrue(FrontierStructure.floor(new int[]{80,76,85,81,80,80,81,78,79}, 63) == 80
                && FrontierStructure.floor(new int[]{80,63,87,81,80,80,81,78,79}, 63) == Integer.MIN_VALUE
                && FrontierStructure.floor(new int[]{55,55,55,55,55,55,55,55,55}, 63) == Integer.MIN_VALUE,
                "grade, cliffs or ocean");
        var origin = new ChunkPos(-2, -1);
        var site = new FrontierSite(origin.getMiddleBlockPosition(80), 0, 0, 904);
        var piece = new FrontierPiece(site);
        var terrain = new Slope(site);
        terrain.clip = site.bounds();
        terrain.put(site.center().offset(1, 7, RADIUS + 1), Blocks.GRAVEL.defaultBlockState());
        terrain.put(site.center().offset(0, 8, EDGE), Blocks.OAK_LOG.defaultBlockState());
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            terrain.clip = piece.slice(site.bounds(), new ChunkPos(origin.x+x, origin.z+z));
            piece.prepare(terrain.clip, terrain, terrain::put);
        }
        terrain.clip = site.bounds();
        t.assertTrue(terrain.getBlockState(site.center().offset(1, 7, RADIUS + 1)).isAir()
                && terrain.getBlockState(site.center().offset(0, 8, EDGE)).isAir(), "entrance cover");
        for (int x = -RADIUS; x <= RADIUS; x++) for (int z = -RADIUS; z <= RADIUS; z++) {
            var p = site.center().offset(x, 0, z);
            t.assertTrue(terrain.getBlockState(p).blocksMotion() && terrain.getBlockState(p.below()).blocksMotion()
                    && terrain.getBlockState(p.above()).isAir() && terrain.getBlockState(p.above(12)).isAir(),
                    "unsupported or obstructed pad");
        }
        for (int step = 1; step <= RAMP; step++) {
            for (int lane = -2; lane <= 2; lane++) {
                var south = site.center().offset(lane, step, RADIUS + step);
                t.assertTrue(terrain.getBlockState(south).is(Blocks.COBBLESTONE)
                        && terrain.getBlockState(south.above(2)).isAir(), "south entrance");
                if (Math.abs(lane) > 1) continue;
                var west = site.center().offset(-RADIUS - step, -Math.min(step, 4), lane);
                t.assertTrue(terrain.getBlockState(west).is(Blocks.COBBLESTONE)
                        && terrain.getBlockState(west.above(2)).isAir(), "west entrance");
            }
        }
        t.succeed();
    }
}
