package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.ecology.RedcragDrake;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class DenDetailsTests {
    private static final Direction[] ROUTES = {Direction.NORTH, Direction.SOUTH, Direction.EAST};

    private static BlockPos site(GameTestHelper test, boolean deep) {
        var level = test.getLevel();
        var center = test.absolutePos(new BlockPos(16, 7, 16));
        var nest = center.offset(8 - (center.getX() & 15), 0, 8 - (center.getZ() & 15));
        for (var pos : BlockPos.betweenClosed(nest.offset(-7, -3, -7), nest.offset(7, deep ? 6 : 12, 7))) {
            var block = deep ? Blocks.DEEPSLATE : pos.getY() < nest.getY() ? Blocks.STONE : Blocks.AIR;
            level.setBlock(pos, block.defaultBlockState(), 2);
        }
        if (deep) for (var dir : ROUTES) for (int d = 6; d <= 7; d++) for (int y = 0; y < 3; y++)
            level.setBlock(nest.relative(dir, d).above(y), Blocks.CAVE_AIR.defaultBlockState(), 2);
        // One step beyond the clipped NW corner, still inside the bounding square.
        int corner = deep ? -5 : -4;
        level.setBlock(nest.offset(corner, 0, corner), Blocks.CHEST.defaultBlockState(), 2);
        return nest;
    }

    private static void build(GameTestHelper test, BlockPos nest, boolean deep, boolean inhabited) {
        var level = test.getLevel();
        test.assertTrue(DrakeDen.build(level, nest, deep, inhabited), "valid den refused");
        int corner = deep ? -5 : -4;
        test.assertTrue(level.getBlockState(nest.offset(corner, 0, corner)).is(Blocks.CHEST), "occupied clipped corner");
        for (var pos : BlockPos.betweenClosed(nest.offset(-2, 0, -2), nest.offset(2, 3, 2)))
            test.assertTrue(level.isEmptyBlock(pos), "blocked resident space at " + pos);
        for (int d = -5; d <= 5; d++) for (int side = -1; side <= 1; side++) for (int y = 0; y < 3; y++) {
            test.assertTrue(level.isEmptyBlock(nest.offset(side, y, d)) && level.isEmptyBlock(nest.offset(d, y, side)),
                "decoration across head or tail at distance " + d);
        }
        for (var dir : ROUTES) for (int d = 1; d <= 7; d++) {
            var step = nest.relative(dir, d);
            test.assertTrue(level.isEmptyBlock(step) && level.isEmptyBlock(step.above()) && level.isEmptyBlock(step.above(2))
                && level.getBlockState(step.below()).isFaceSturdy(level, step.below(), Direction.UP),
                "blocked entrance " + dir + " at " + d);
        }
        var barrel = DrakeDen.supplies(nest);
        test.assertTrue(level.getBlockEntity(barrel) instanceof BarrelBlockEntity cache
            && (deep ? "deep" : "surface").equals(cache.getPersistentData().getString(DrakeDen.MARKER))
            && level.isEmptyBlock(barrel.east()) && level.isEmptyBlock(barrel.east().above()), "missing accessible cache");
        var residents = level.getEntitiesOfClass(RedcragDrake.class, new AABB(nest).inflate(6));
        test.assertTrue(residents.size() == (inhabited ? 1 : 0), "wrong guard count");
        if (inhabited) {
            var guard = residents.getFirst();
            boolean young = DrakeDen.juvenile(level.getSeed(), nest.getX() >> 4, nest.getZ() >> 4, deep);
            test.assertTrue(guard.isBaby() == young && level.noCollision(guard)
                && guard.getBbWidth() == (young ? 2.35F : 3.8F) && guard.getBbHeight() == (young ? 1.95F : 3.55F),
                "wrong resident age, dimensions or clearance");
            guard.discard();
            for (var at : new BlockPos[]{nest.offset(3, 2, 2), nest.offset(2, 2, 3)}) {
                var tip = level.getBlockState(at);
                test.assertTrue(tip.is(Blocks.BONE_BLOCK) && tip.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y,
                    "missing upright cache horn");
            }
        } else {
            var shard = level.getBlockState(nest.offset(3, 1, 3));
            test.assertTrue(level.isEmptyBlock(nest.offset(2, 1, 3)) && level.isEmptyBlock(nest.offset(3, 2, 3))
                && shard.is(Blocks.BONE_BLOCK) && shard.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Z,
                "vacant den lost its broken crest");
        }
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void landingTracks(GameTestHelper test) {
        var nest = site(test, false);
        var level = test.getLevel();
        var vein = nest.offset(0, -1, 4);
        level.setBlock(vein, Blocks.IRON_ORE.defaultBlockState(), 2);
        build(test, nest, false, true);
        test.assertTrue(level.getBlockState(vein).is(Blocks.IRON_ORE)
            && level.getBlockState(nest.offset(0, -1, 5)).is(Blocks.BLACKSTONE)
            && level.getBlockState(nest.offset(1, -1, 4)).is(Blocks.TUFF)
            && level.getBlockState(nest.offset(2, -1, 4)).is(Blocks.BLACKSTONE), "lost vein or landing tracks");
        test.assertTrue(level.getBlockState(nest.offset(-3, 2, -3)).is(Blocks.SMOOTH_BASALT)
            && level.isEmptyBlock(nest.offset(-3, 3, -3)) && level.isEmptyBlock(nest.west(3))
            && level.getBlockState(nest.offset(-3, -2, 0)).is(Blocks.LAVA), "ridge or vent changed height");
        test.assertTrue(level.getBlockState(nest.offset(4,2,-2)).is(Blocks.BONE_BLOCK)
                && level.getBlockState(nest.offset(-2,1,4)).is(Blocks.RED_TERRACOTTA),"lost paired ribs");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void vacantFossilArch(GameTestHelper test) {
        var nest = site(test, true);
        var level = test.getLevel();
        build(test, nest, true, false);
        var rib = level.getBlockState(nest.offset(0, 4, -4));
        test.assertTrue(level.getBlockState(nest.offset(-4,1,3)).is(Blocks.RED_TERRACOTTA),
                "missing south vent");
        test.assertTrue(rib.is(Blocks.BONE_BLOCK) && rib.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.X
            && level.getBlockState(nest.offset(-1, 4, -4)).is(Blocks.BASALT), "missing fossil span");
        for (var seam : new BlockPos[]{nest.offset(-5, 1, -2), nest.offset(-4, 1, -4)})
            test.assertTrue(level.getBlockState(seam).is(Blocks.MAGMA_BLOCK)
                && level.getBlockState(seam.above()).isFaceSturdy(level, seam.above(), Direction.UP), "exposed hot tread");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void adultVaultHeadroom(GameTestHelper test) {
        var nest = site(test, true);
        var level = test.getLevel();
        var ore = Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
        for (var at : new BlockPos[]{nest.offset(1, 3, 1), nest.offset(-1, 3, 4)}) {
            level.setBlock(at, ore, 2);
            test.assertTrue(!DrakeDen.build(level, nest, true, true) && level.getBlockState(at).equals(ore)
                && level.getBlockState(nest).is(Blocks.DEEPSLATE)
                && level.getBlockState(DrakeDen.supplies(nest)).is(Blocks.DEEPSLATE),
                "adult clipped low ore or changed terrain before validation");
            level.setBlock(at, Blocks.DEEPSLATE.defaultBlockState(), 2);
        }
        var cap = nest.offset(0, 4, -4);
        level.setBlock(cap, ore, 2);
        build(test, nest, true, true);
        test.assertTrue(level.getBlockState(cap).equals(ore) && level.isEmptyBlock(cap.below())
            && level.isEmptyBlock(cap.below().west()) && level.isEmptyBlock(cap.below().east()),
            "arch lowered into fourth block of headroom");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "drake_dens")
    public static void brokenArchUnderOre(GameTestHelper test) {
        var nest = site(test, true);
        var level = test.getLevel();
        var vein = nest.offset(0, 3, -4);
        var cap = nest.offset(4, 3, -4);
        level.setBlock(vein, Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState(), 2);
        level.setBlock(cap, Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(), 2);
        build(test, nest, true, true);
        test.assertTrue(level.getBlockState(vein).is(Blocks.DEEPSLATE_DIAMOND_ORE)
            && level.getBlockState(vein.above()).is(Blocks.DEEPSLATE)
            && level.getBlockState(cap).is(Blocks.DEEPSLATE_IRON_ORE)
            && level.getBlockState(cap.below()).is(Blocks.SMOOTH_BASALT)
            && level.isEmptyBlock(vein.west()) && level.isEmptyBlock(vein.east()), "rib or pillar cut through the vein");
        test.succeed();
    }
}
