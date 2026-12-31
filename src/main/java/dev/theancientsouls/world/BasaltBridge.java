package dev.theancientsouls.world;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** A short basalt rib spanning a lava channel, entirely within one newly decorated chunk. */
public final class BasaltBridge extends Feature<NoneFeatureConfiguration> {
    private static final TagKey<Biome> CRAGS = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(dev.theancientsouls.TheAncientSouls.MOD_ID, "basalt_crags"));
    private static final Predicate<BlockState> LAVA = state -> state.is(Blocks.LAVA) && state.getFluidState().isSource();
    private static final int MIN_SPAN = 3, MAX_SPAN = 8;

    public BasaltBridge() { super(NoneFeatureConfiguration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region) || region.getLevel().dimension() != Level.NETHER)
            return false;
        var pos = region.getCenter();
        if (pos.x != context.origin().getX() >> 4 || pos.z != context.origin().getZ() >> 4) return false;
        var chunk = region.getChunk(pos.x, pos.z);
        return !chunk.isUpgrading() && chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                && build(region, chunk);
    }

    static boolean build(WorldGenLevel world, ChunkAccess chunk) {
        if (chunk.hasAnyStructureReferences() || !chunk.getBlockEntitiesPos().isEmpty()
                || chunk.getAllStarts().values().stream().anyMatch(start -> start.isValid())) return false;
        var pos = chunk.getPos();
        var cursor = new BlockPos.MutableBlockPos();
        // Skip sections without lava. Only the first exposed source beside a bank can start a crossing.
        for (int i = chunk.getSections().length - 1; i >= 0; i--) {
            var section = chunk.getSection(i);
            if (section.hasOnlyAir() || !section.maybeHas(LAVA)) continue;
            int base = chunk.getSectionYFromSectionIndex(i) * 16;
            for (int y = 15; y >= 0; y--) {
                if (base + y < chunk.getMinBuildHeight() + 1 || base + y + 6 >= chunk.getMaxBuildHeight()) continue;
                for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
                    if (!LAVA.test(section.getBlockState(x,y,z))) continue;
                    cursor.set(pos.getMinBlockX() + x, base + y + 1, pos.getMinBlockZ() + z);
                    if (!air(chunk, cursor)) continue;
                    cursor.move(Direction.DOWN);
                    if (span(world, chunk, cursor, Direction.EAST, x)
                            || span(world, chunk, cursor, Direction.SOUTH, z)) return true;
                }
            }
        }
        return false;
    }

    private static boolean air(ChunkAccess chunk, BlockPos pos) {
        var state = chunk.getBlockState(pos);
        return state.is(Blocks.AIR) || state.is(Blocks.CAVE_AIR);
    }

    private static boolean rock(ChunkAccess chunk, BlockPos pos) {
        var state = chunk.getBlockState(pos);
        return state.is(Blocks.BASALT) || state.is(Blocks.BLACKSTONE) || state.is(Blocks.NETHERRACK);
    }

    private static boolean delta(ChunkAccess chunk, BlockPos at) {
        return chunk.getNoiseBiome(QuartPos.fromBlock(at.getX()), QuartPos.fromBlock(at.getY()),
                QuartPos.fromBlock(at.getZ())).is(CRAGS);
    }

    // Require two consecutive columns at both ends, grounded below the lava and within
    // one step of the deck. The inner column may receive a single basalt cap.
    private static boolean bank(ChunkAccess chunk, BlockPos at, int rise) {
        if (!delta(chunk, at.above(rise))) return false;
        for (int dy = -1; dy < rise; dy++) if (!rock(chunk, at.above(dy))) return false;
        if (!rock(chunk, at.above(rise)) && !air(chunk, at.above(rise))) return false;
        for (int dy = rise + 1; dy <= rise + 3; dy++) if (!air(chunk, at.above(dy))) return false;
        return true;
    }

    private static boolean channel(ChunkAccess chunk, BlockPos at, int rise) {
        if (!LAVA.test(chunk.getBlockState(at)) || !delta(chunk, at.above(rise))) return false;
        for (int dy = 1; dy <= rise + 3; dy++) if (!air(chunk, at.above(dy))) return false;
        return true;
    }

    private static boolean span(WorldGenLevel world, ChunkAccess chunk, BlockPos first, Direction along, int local) {
        // Leave two bank columns beyond each end and one lateral column on either side.
        if (local < 2 || local + MIN_SPAN > 14 || !rock(chunk, first.relative(along,-1))) return false;
        int length = 1;
        while (length <= MAX_SPAN && local + length <= 14
                && LAVA.test(chunk.getBlockState(first.relative(along,length)))) length++;
        if (length < MIN_SPAN || length > MAX_SPAN || local + length > 14) return false;
        var side = along.getClockWise();
        var low = first.relative(along,-2).relative(side,-1).below();
        var high = first.relative(along,length + 1).relative(side);
        if (!world.getWorldBorder().isWithinBounds(low) || !world.getWorldBorder().isWithinBounds(high)
                || !world.ensureCanWrite(low) || !world.ensureCanWrite(high.above(6))) return false;

        for (int rise = 1; rise <= 3; rise++) {
            if (!bank(chunk, first.relative(along,-2), rise) || !bank(chunk, first.relative(along,-1), rise)
                    || !bank(chunk, first.relative(along,length), rise)
                    || !bank(chunk, first.relative(along,length+1), rise)) continue;
            for (int i = 0; i < length; i++) if (!channel(chunk, first.relative(along,i), rise)) return false;

            // Pick irregular shoulders before writing, allowing a narrower waist over the lava.
            long pattern = RandomSupport.mixStafford13(world.getSeed() ^ first.asLong());
            int shoulders = 0;
            for (int i = 0; i < length; i++) {
                int edge = Math.min(i, length - 1 - i);
                for (int j = 0; j <= 1; j++) {
                    int bit = 1 << (2 * i + j);
                    if ((edge == 0 || (pattern & bit) != 0)
                            && channel(chunk, first.relative(along,i).relative(side,2*j-1), rise)) shoulders |= bit;
                }
            }
            if (shoulders == 0) return false;
            lay(world, chunk, first.above(rise), along, length, rise, shoulders);
            return true;
        }
        return false;
    }

    private static void lay(WorldGenLevel world, ChunkAccess chunk, BlockPos start, Direction along,
                            int length, int rise, int shoulders) {
        var column = Blocks.BASALT.defaultBlockState();
        var rib = column.setValue(RotatedPillarBlock.AXIS, along.getAxis());
        var side = along.getClockWise();
        for (int i = -1; i <= length; i++) {
            var pos = start.relative(along,i);
            if (i == -1 || i == length) {
                if (air(chunk, pos)) world.setBlock(pos, column, Block.UPDATE_CLIENTS);
                continue;
            }
            int edge = Math.min(i, length - 1 - i);
            world.setBlock(pos, edge == 0 ? column : rib, Block.UPDATE_CLIENTS);
            for (int d = 1; d < rise - edge; d++)
                world.setBlock(pos.below(d), column, Block.UPDATE_CLIENTS);
            for (int j = 0; j <= 1; j++) if ((shoulders & (1 << (2*i+j))) != 0)
                world.setBlock(pos.relative(side,2*j-1), edge == 0 ? column : Blocks.BLACKSTONE.defaultBlockState(),
                        Block.UPDATE_CLIENTS);
        }
    }
}
