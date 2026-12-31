package dev.theancientsouls.materials;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Finite, seed-driven patches. Never backfill inhabited chunks or scan for nearby players. */
final class SurfaceForage extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);

    static void register(IEventBus bus) {
        FEATURES.register("surface_forage", SurfaceForage::new);
        FEATURES.register(bus);
    }

    private SurfaceForage() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        if (level.getLevel().dimension() != Level.OVERWORLD || !clear(level, origin)) return false;
        RandomSource random = context.random();
        BlockState ground = level.getBlockState(origin.below());
        boolean cold = ground.is(Blocks.SNOW_BLOCK) || ground.is(BlockTags.ICE)
                || level.getBiome(origin).value().coldEnoughToSnow(origin);
        boolean dry = ground.is(BlockTags.SAND) || ground.is(BlockTags.TERRACOTTA)
                || ground.is(Blocks.SANDSTONE) || ground.is(Blocks.RED_SANDSTONE);
        boolean stone = random.nextBoolean();
        if (!level.setBlock(origin, pile(stone), 2)) return false;
        BlockPos second = nearby(level, origin, random);
        if (second != null) level.setBlock(second, pile(!stone), 2);

        // Fallen timber is normal horizontal log stock. It obeys the same axe and wear rules as a tree.
        if ((cold || dry) && random.nextInt(4) == 0) {
            BlockPos start = nearby(level, origin, random);
            if (start != null) {
                Direction direction = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                BlockPos end = start.relative(direction);
                if (sameChunk(origin, end) && clear(level, end)) {
                    BlockState log = (cold ? Blocks.SPRUCE_LOG : Blocks.ACACIA_LOG).defaultBlockState()
                            .setValue(RotatedPillarBlock.AXIS, direction.getAxis());
                    level.setBlock(start, log, 2);
                    level.setBlock(end, log, 2);
                }
            }
        }
        return true;
    }

    private static BlockState pile(boolean stone) {
        return (stone ? Materials.LOOSE_STONES : Materials.DRY_BRANCHES).get().defaultBlockState();
    }

    private static BlockPos nearby(WorldGenLevel level, BlockPos origin, RandomSource random) {
        for (int attempt = 0; attempt < 3; attempt++) {
            BlockPos pos = origin.offset(random.nextInt(7) - 3, 0, random.nextInt(7) - 3);
            if (!sameChunk(origin, pos) || pos.distManhattan(origin) < 2) continue;
            if (clear(level, pos)) return pos;
            BlockPos slope = level.getBlockState(pos).isAir() ? pos.below() : pos.above();
            if (clear(level, slope)) return slope;
        }
        return null;
    }

    private static boolean sameChunk(BlockPos a, BlockPos b) {
        return a.getX() >> 4 == b.getX() >> 4 && a.getZ() >> 4 == b.getZ() >> 4;
    }

    private static boolean clear(WorldGenLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.getBlockState(pos).isAir()) return false;
        BlockPos base = pos.below();
        BlockState ground = level.getBlockState(base);
        return (ground.is(BlockTags.DIRT) || ground.is(BlockTags.SAND) || ground.is(BlockTags.BASE_STONE_OVERWORLD)
                || ground.is(BlockTags.TERRACOTTA) || ground.is(BlockTags.ICE) || ground.is(Blocks.SNOW_BLOCK)
                || ground.is(Blocks.GRAVEL) || ground.is(Blocks.SANDSTONE) || ground.is(Blocks.RED_SANDSTONE))
                && ground.isFaceSturdy(level, base, Direction.UP);
    }
}
