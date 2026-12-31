package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.landmarks.DrakeDen.SurfaceReason;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class DrakeDenTests {
    @GameTest(template = "empty", batch = "drake_dens")
    public static void guardianAgeRoll(GameTestHelper test) {
        test.assertTrue(DrakeDen.occupied(24, 1, 7, false) && !DrakeDen.juvenile(24, 1, 7, false)
            && DrakeDen.occupied(24, 28, -3, true) && !DrakeDen.juvenile(24, 28, -3, true)
            && DrakeDen.candidate(24, -10, 21, true) && !DrakeDen.occupied(24, -10, 21, true),
            "seed 24 lost the adult shelf, guarded vault or empty vault");
        int guarded = 0, young = 0;
        for (long seed : new long[]{24, 55, 77113, -78121}) {
            for (int cx = -96; cx < 96; cx++) for (int cz = -96; cz < 96; cz++) {
                test.assertTrue(!DrakeDen.juvenile(seed, cx, cz, true), "juvenile underground");
                boolean hasGuard = DrakeDen.occupied(seed, cx, cz, false);
                if (hasGuard) guarded++;
                if (DrakeDen.juvenile(seed, cx, cz, false)) {
                    test.assertTrue(hasGuard, "age roll created an extra guard");
                    young++;
                }
            }
        }
        test.assertTrue(guarded == 2839 && young == 717, "changed seed rolls " + young + "/" + guarded);
        test.succeed();
    }

    @GameTest(template = "empty", batch = "drake_dens")
    public static void candidateGrid(GameTestHelper test) {
        test.assertTrue(DrakeDen.occupied(77113, 49, 152, false), "historical mountain site left the candidate grid");
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        var biome = test.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
        for (boolean deep : new boolean[]{false, true}) {
            var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, deep ? "drake_deep" : "drake_surface");
            test.assertTrue(registry.containsKey(id), "missing placed feature " + id);
            var step = deep ? GenerationStep.Decoration.UNDERGROUND_DECORATION : GenerationStep.Decoration.TOP_LAYER_MODIFICATION;
            test.assertTrue(biome.getGenerationSettings().features().get(step.ordinal()).stream()
                .anyMatch(holder -> holder.value() == registry.get(id)), "wrong decoration phase for " + id);
            int occupied = 0;
            for (int rx = -8; rx < 8; rx++) for (int rz = -8; rz < 8; rz++) {
                int sites = 0;
                for (int x = 0; x < 6; x++) for (int z = 0; z < 6; z++) {
                    int cx = rx * 6 + x, cz = rz * 6 + z;
                    if (!DrakeDen.candidate(77113, cx, cz, deep)) continue;
                    test.assertTrue(x >= 1 && x <= 4 && z >= 1 && z <= 4, "unguarded region edge");
                    sites++;
                    if (DrakeDen.occupied(77113, cx, cz, deep)) occupied++;
                }
                test.assertTrue(sites == 1, "expected one candidate per region");
            }
            test.assertTrue(occupied > 140 && occupied < 215, "unbalanced empty-den count " + occupied);
        }
        test.succeed();
    }

    // The GameTest server is flat. Exercise the real fit, excavation, loot and entity paths
    // against terrain built in this isolated batch, without bypassing the natural feature gate.
    private static BlockPos fixture(GameTestHelper test, boolean deep) {
        // Chunk alignment shifts the centre by -7..8. The 32-wide template keeps the
        // entire 15x15 fixture clear of GameTest's surrounding barrier, even on the last column.
        var center = test.absolutePos(new BlockPos(16, 7, 16));
        var nest = center.offset(8 - (center.getX() & 15), 0, 8 - (center.getZ() & 15));
        var level = test.getLevel();
        for (var pos : BlockPos.betweenClosed(nest.offset(-7, -3, -7), nest.offset(7, deep ? 6 : 12, 7))) {
            var block = deep ? Blocks.DEEPSLATE : pos.getY() < nest.getY() ? Blocks.STONE : Blocks.AIR;
            level.setBlock(pos, block.defaultBlockState(), 2);
        }
        return nest;
    }

    private static void checkCache(GameTestHelper test, BlockPos nest, boolean deep) {
        var level = test.getLevel();
        var at = DrakeDen.supplies(nest);
        var barrel = (BarrelBlockEntity)level.getBlockEntity(at);
        test.assertTrue(barrel != null && (deep ? "deep" : "surface").equals(barrel.getPersistentData().getString(DrakeDen.MARKER))
            && barrel.getItem(5).is(Items.RAW_COPPER) && barrel.getItem(12).is(Items.BONE), "missing marked supplies");
        if (deep) test.assertTrue(barrel.getItem(16).is(Items.RAW_IRON) && Equipment.isGuard(barrel.getItem(20)),
            "missing deep supplies");
        for (int slot = 0; slot < barrel.getContainerSize(); slot++) {
            var stack = barrel.getItem(slot);
            test.assertTrue(stack.isEmpty() || !Equipment.isEquipment(stack) && !GearPolicy.disabled(stack), "finished weapon in cache");
        }
        test.assertTrue(level.isEmptyBlock(at.east()) && level.isEmptyBlock(at.east().above())
            && level.getBlockState(at.west().above()).is(Blocks.BASALT), "missing covered side route");
        var lava = nest.offset(-3, -2, 0);
        test.assertTrue(level.getBlockState(lava).is(Blocks.LAVA) && level.getBlockState(lava.below()).is(Blocks.BLACKSTONE)
            && level.isEmptyBlock(lava.above()) && level.getBlockState(lava.east()).isFaceSturdy(level, lava.east(), Direction.WEST),
            "uncontained fissure");
        test.assertTrue(level.getBlockState(nest.offset(2, 1, -3)).is(Blocks.BONE_BLOCK), "missing ribs");
    }

    private static void rejected(GameTestHelper test, BlockPos nest, SurfaceReason reason, BlockPos at) {
        var level = test.getLevel();
        var original = level.getBlockState(at);
        var layout = new DenLayout(level, nest, false);
        var actual = layout.validate();
        test.assertTrue(actual == reason && at.equals(layout.obstacle()),
            "expected " + reason + " at " + at + ", got " + actual + " at " + layout.obstacle());
        test.assertTrue(!DrakeDen.build(level, nest, false, false) && level.getBlockState(at).equals(original)
            && level.getBlockState(nest.below()).is(Blocks.STONE) && level.isEmptyBlock(DrakeDen.supplies(nest)),
            "surface check disagreed with placement or changed terrain at " + at);
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void surfaceTerrainReport(GameTestHelper test) {
        var level = test.getLevel();
        var nest = fixture(test, false);
        // Two layers down to a sturdy bank and two up on the opposite side are both legal.
        var bank = nest.west(5);
        var ridge = nest.east(5);
        level.setBlock(bank.below(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(bank.below(2), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(ridge, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(ridge.above(), Blocks.STONE.defaultBlockState(), 2);
        var layout = new DenLayout(level, nest, false);
        test.assertTrue(layout.validate() == SurfaceReason.FITS && layout.obstacle() == null
            && level.isEmptyBlock(bank.below()) && level.getBlockState(ridge.above()).is(Blocks.STONE),
            "legal grade rejected or changed by probe");
        level.setBlock(bank.below(3), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(ridge.above(2), Blocks.STONE.defaultBlockState(), 2);
        // With both failures present the earlier column must win, just as in generation.
        rejected(test, nest, SurfaceReason.NO_SUPPORT, bank.below(3));
        level.setBlock(bank.below(3), Blocks.STONE.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.SLOPE, ridge.above(2));
        level.setBlock(ridge.above(2), Blocks.AIR.defaultBlockState(), 2);
        var at = nest.east();
        level.setBlock(at, Blocks.WATER.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.FLUID, at);
        level.setBlock(at, Blocks.IRON_ORE.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.ORE, at);
        level.setBlock(at, Blocks.STONE_BRICKS.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.NON_TERRAIN, at);
        level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(at.below(), Blocks.IRON_ORE.defaultBlockState(), 2);
        test.assertTrue(DrakeDen.build(level, nest, false, false)
            && level.getBlockState(at.below()).is(Blocks.IRON_ORE) && level.getBlockState(bank.below(2)).is(Blocks.TUFF)
            && level.isEmptyBlock(ridge.above()), "valid slope did not preserve vein, fill bank and clear ridge");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void surfaceForageOverlap(GameTestHelper test) {
        var level = test.getLevel();
        var features = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        var forage = features.get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "surface_forage"));
        var plains = level.registryAccess().registryOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
        test.assertTrue(plains.getGenerationSettings().features().get(GenerationStep.Decoration.VEGETAL_DECORATION.ordinal())
            .stream().anyMatch(holder -> holder.value() == forage), "forage no longer precedes the surface den");
        var nest = fixture(test, false);
        var stones = Materials.LOOSE_STONES.get().defaultBlockState();
        var branches = Materials.DRY_BRANCHES.get().defaultBlockState();
        var vent = nest.west(3);
        var edge = nest.offset(5, 0, 2);
        var outside = edge.east();
        var corner = edge.south(); // Inside the bounding square, outside the clipped shelf.
        level.setBlock(nest, stones, 2);
        level.setBlock(vent, branches, 2);
        level.setBlock(edge, stones, 2);
        level.setBlock(outside, branches, 2);
        level.setBlock(corner, stones, 2);
        test.assertTrue(DenLayout.cover(stones) && DenLayout.cover(branches)
            && new DenLayout(level, nest, true).validate() == SurfaceReason.NON_TERRAIN,
            "surface pile exception missing or extended underground");
        var log = nest.west(6);
        level.setBlock(log, Blocks.SPRUCE_LOG.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.FIRE_RISK, log);
        test.assertTrue(level.getBlockState(nest).equals(stones) && level.getBlockState(vent).equals(branches),
            "rejected shelf cleared forage");
        level.setBlock(log, Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(DrakeDen.build(level, nest, false, false) && level.isEmptyBlock(nest)
            && level.isEmptyBlock(vent) && level.isEmptyBlock(edge), "piles blocked or survived the shelf");
        test.assertTrue(level.getBlockState(outside).equals(branches) && level.getBlockState(corner).equals(stones),
            "shelf erased neighboring forage");
        checkCache(test, nest, false);
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void emptyRockShelf(GameTestHelper test) {
        var level = test.getLevel();
        var nest = fixture(test, false);
        var edge = nest.offset(5, 0, 1);
        level.setBlock(edge, Blocks.CHEST.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.BLOCK_ENTITY, edge);
        test.assertTrue(!DrakeDen.build(level, nest, false, true) && level.getBlockState(edge).is(Blocks.CHEST)
            && level.getBlockState(nest.below()).is(Blocks.STONE), "partial writes before validating a building");
        level.setBlock(edge, Blocks.AIR.defaultBlockState(), 2);
        var trunk = nest.west(6);
        level.setBlock(trunk, Blocks.OAK_LOG.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.FIRE_RISK, trunk);
        level.setBlock(trunk, Blocks.AIR.defaultBlockState(), 2);
        var canopy = nest.offset(-3, 5, 0);
        level.setBlock(canopy, Blocks.OAK_LEAVES.defaultBlockState(), 2);
        rejected(test, nest, SurfaceReason.OVERHEAD, canopy);
        level.setBlock(canopy, Blocks.AIR.defaultBlockState(), 2);
        var overhang = nest.offset(4, 12, 0);
        level.setBlock(overhang, Blocks.OAK_LEAVES.defaultBlockState(), 2);
        test.assertTrue(!DrakeDen.build(level, nest, false, false) && level.getBlockState(overhang).is(Blocks.OAK_LEAVES),
            "den ignored the top of its clearance envelope");
        level.setBlock(overhang, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(nest.below(3), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(!DrakeDen.build(level, nest, false, false), "floating shelf allowed");
        level.setBlock(nest.below(3), Blocks.STONE.defaultBlockState(), 2);
        test.assertTrue(!DrakeDen.build(level, nest.east(2), false, false)
                && !DrakeDen.build(level, nest.west(3), false, false), "den crossed local search limits");
        test.assertTrue(DrakeDen.build(level, nest, false, false), "clear shelf refused");
        checkCache(test, nest, false);
        test.assertTrue(level.getBlockState(nest.offset(6, -1, 0)).is(Blocks.STONE)
            && level.getEntitiesOfClass(RedcragDrake.class, new AABB(nest).inflate(6)).isEmpty(),
            "empty den enlarged or populated");
        test.assertTrue(!DrakeDen.build(level, nest, false, true), "empty site reoccupied");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void connectedVault(GameTestHelper test) {
        var level = test.getLevel();
        var nest = fixture(test, true);
        test.assertTrue(!DrakeDen.build(level, nest, true, true), "sealed cave qualified");
        for (var pos : BlockPos.betweenClosed(nest.offset(-1, 0, 6), nest.offset(1, 2, 7)))
            level.setBlock(pos, Blocks.CAVE_AIR.defaultBlockState(), 2);
        test.assertTrue(DrakeDen.mouth(level, nest) == Direction.SOUTH, "natural opening missed");
        var ore = nest.east();
        level.setBlock(ore, Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState(), 2);
        test.assertTrue(!DrakeDen.build(level, nest, true, true)
            && level.getBlockState(ore).is(Blocks.DEEPSLATE_DIAMOND_ORE), "chamber destroyed ore");
        level.setBlock(ore, Blocks.DEEPSLATE.defaultBlockState(), 2);
        level.setBlock(ore.above(4), Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState(), 2);
        test.assertTrue(DrakeDen.build(level, nest, true, true), "connected chamber refused");
        checkCache(test, nest, true);
        for (int i = 0; i <= 7; i++) {
            var step = nest.south(i);
            test.assertTrue(level.isEmptyBlock(step) && level.isEmptyBlock(step.above())
                && level.getBlockState(step.below()).isFaceSturdy(level, step.below(), Direction.UP), "blocked cave exit");
        }
        test.assertTrue(level.isEmptyBlock(nest.above(5)) && level.isEmptyBlock(nest.east(6))
            && level.getBlockState(ore.above(4)).is(Blocks.DEEPSLATE_DIAMOND_ORE)
            && level.getBlockState(nest.east(7)).is(Blocks.DEEPSLATE), "wrong vault size or lost ore");
        var area = new AABB(nest).inflate(6);
        var drakes = level.getEntitiesOfClass(RedcragDrake.class, area);
        test.assertTrue(drakes.size() == 1, "expected one drake");
        var drake = drakes.getFirst();
        test.assertTrue(drake.nest().equals(nest) && drake.denWatcher() && drake.isPersistenceRequired()
            && level.noCollision(drake), "guardian not bound or trapped");
        drake.discard();
        test.assertTrue(!DrakeDen.build(level, nest, true, true)
            && level.getEntitiesOfClass(RedcragDrake.class, area).isEmpty(), "den refilled on revisit");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_surface_offset", skyAccess = true)
    public static void adjacentShelfKeepsOreAndFireBreak(GameTestHelper test) {
        var world = test.getLevel();
        var base = fixture(test,false).atY(220);
        try {
            for (var cell: BlockPos.betweenClosed(base.offset(-7,-3,-7),base.offset(7,-1,7)))
                world.setBlock(cell,Blocks.STONE.defaultBlockState(),2);
            var ore = base.south(5);
            world.setBlock(ore,Blocks.EMERALD_ORE.defaultBlockState(),2);
            var probe = DrakeDen.shelf(world,base.getX(),base.getZ());
            test.assertTrue(probe.reason()==SurfaceReason.FITS && probe.feet().equals(base.north()),
                    "did not prefer nearest safe site "+probe);
            world.setBlock(base.west(3),Blocks.OAK_LOG.defaultBlockState(),2);
            test.assertTrue(DrakeDen.shelf(world,base.getX(),base.getZ()).reason()!=SurfaceReason.FITS,
                    "moved vent onto combustible terrain");
            world.setBlock(base.west(3),Blocks.AIR.defaultBlockState(),2);
            test.assertTrue(DrakeDen.build(world,probe.feet(),false,false)
                    && world.getBlockState(ore).is(Blocks.EMERALD_ORE)
                    && world.getBlockState(probe.feet().offset(-4,3,-2)).is(Blocks.RED_SANDSTONE),
                    "lost vein or red crown");
            checkCache(test,probe.feet(),false);
        } finally {
            for (var cell: BlockPos.betweenClosed(base.offset(-7,-3,-7),base.offset(7,3,7)))
                world.setBlock(cell,Blocks.AIR.defaultBlockState(),2);
        }
        test.succeed();
    }
}
