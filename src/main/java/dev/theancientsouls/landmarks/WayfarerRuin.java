package dev.theancientsouls.landmarks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** One weathered roadside camp per accepted region, placed after surface vegetation. */
public final class WayfarerRuin extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
    private static final int[] CENTERS = {8, 7, 9, 6, 10, 5};
    public enum Climate { TEMPERATE, HOT, COLD }

    private WayfarerRuin() { super(NoneFeatureConfiguration.CODEC); }

    public static void register(IEventBus bus) {
        FEATURES.register("wayfarer_ruin", WayfarerRuin::new);
        FEATURES.register(bus);
    }

    /** The one-chunk borders keep even neighbouring regions' closest candidates three chunks apart. */
    public static boolean candidate(long seed, int cx, int cz) {
        long region = Math.floorDiv(cx, 6) * 341873128712L + Math.floorDiv(cz, 6) * 132897987541L;
        long bits = RandomSupport.mixStafford13(seed + region + 0x5741594641524552L);
        return Math.floorMod(cx, 6) == 1 + (bits & 3) && Math.floorMod(cz, 6) == 1 + (bits >>> 2 & 3);
    }

    public static boolean isCache(BlockEntity be) { return WayfarerCache.isCache(be); }
    public static BlockPos cache(BlockPos floor) { return floor.offset(3, 1, 2); }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion world) || world.getLevel().dimension() != Level.OVERWORLD)
            return false;
        var chunk = world.getCenter();
        if (chunk.x != context.origin().getX() >> 4 || chunk.z != context.origin().getZ() >> 4
                || !candidate(world.getSeed(), chunk.x, chunk.z)) return false;
        var access = world.getChunk(chunk.x, chunk.z);
        if (!access.getPersistedStatus().isBefore(ChunkStatus.FEATURES) || access.hasAnyStructureReferences()
                || access.getAllStarts().values().stream().anyMatch(start -> start.isValid())) return false;

        // Sample the live surface once per column. A tree, pile, ore or roof excludes just the
        // overlapping footprints. At most 36 possible centres, all within the decorating chunk.
        int[] heights = new int[256];
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            var column = chunk.getBlockAt(x, 0, z);
            int y = world.getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ()) - 1;
            for (int i = 0; i < 3 && y >= world.getSeaLevel() - 1; i++, y--) {
                var state = world.getBlockState(column.atY(y));
                if (ground(state)) { heights[x + z * 16] = y; break; }
                if (!cover(state)) break;
            }
        }
        for (int x : CENTERS) for (int z : CENTERS) {
            int floor = fitHeight(heights, x, z);
            if (floor == 0) continue;
            var origin = chunk.getBlockAt(x, floor, z);
            var biome = world.getBiome(origin.above());
            if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER)
                    || biome.is(Biomes.MUSHROOM_FIELDS) || biome.is(Biomes.DEEP_DARK)) continue;
            float temperature = biome.value().getBaseTemperature();
            Climate climate = temperature <= .25F || biome.value().coldEnoughToSnow(origin.above())
                ? Climate.COLD : temperature >= .9F ? Climate.HOT : Climate.TEMPERATE;
            if (tryPlace(world, origin, climate)) return true;
        }
        // Only after every full courtyard failed. Reuse this candidate and its sampled surface.
        return !access.isUpgrading() && access.getBlockEntitiesPos().isEmpty()
                && WayfarerStop.place(world, chunk, heights);
    }

    // Choose the smallest change to the tower's natural elevation while keeping every cut/fill <= 1.
    static int fitHeight(int[] heights, int x, int z) {
        int center = heights[x + z * 16], low = center, high = center;
        for (int i = x - 4; i <= x + 4; i++) for (int j = z - 4; j <= z + 4; j++) {
            int y = heights[i + j * 16];
            if (y == 0) return 0;
            low = Math.min(low, y);
            high = Math.max(high, y);
            if (high - low > 2) return 0;
        }
        return Math.clamp(center, high - 1, low + 1);
    }

    static boolean ground(BlockState s) {
        return !s.hasBlockEntity() && s.getFluidState().isEmpty() && (s.is(GRASS_BLOCK) || s.is(DIRT)
            || s.is(COARSE_DIRT) || s.is(PODZOL) || s.is(SNOW_BLOCK) || s.is(SAND) || s.is(RED_SAND)
            || s.is(SANDSTONE) || s.is(RED_SANDSTONE) || s.is(BlockTags.BADLANDS_TERRACOTTA)
            || s.is(GRAVEL) || s.is(STONE) || s.is(ANDESITE) || s.is(DIORITE) || s.is(GRANITE));
    }

    static boolean cover(BlockState s) {
        return !s.hasBlockEntity() && s.getFluidState().isEmpty() && (s.isAir() || s.is(SNOW)
            || s.is(SHORT_GRASS) || s.is(TALL_GRASS) || s.is(FERN) || s.is(LARGE_FERN)
            || s.is(DEAD_BUSH) || s.is(BlockTags.SMALL_FLOWERS) || s.is(BlockTags.TALL_FLOWERS));
    }

    private static boolean supported(WorldGenLevel level, BlockPos pos, int clearance) {
        if (!ground(level.getBlockState(pos.below(2))) || !ground(level.getBlockState(pos.below()))) return false;
        boolean solid = true;
        for (int i = 0; i <= clearance; i++) {
            var state = level.getBlockState(pos.above(i));
            if (solid && i <= 1 && ground(state)) continue;
            if (!cover(state)) return false;
            solid = false;
        }
        return true;
    }

    static boolean tryPlace(WorldGenLevel level, BlockPos origin, Climate climate) {
        int x = origin.getX() & 15, z = origin.getZ() & 15;
        var low = origin.offset(-4, -2, -4);
        var high = origin.offset(4, 10, 5);
        if (x < 5 || x > 10 || z < 5 || z > 10 || level.isOutsideBuildHeight(low) || level.isOutsideBuildHeight(high)
                || !level.getWorldBorder().isWithinBounds(low) || !level.getWorldBorder().isWithinBounds(high)
                || !level.ensureCanWrite(low) || !level.ensureCanWrite(high)) return false;
        // No partial clearing. Reject even an isolated obstruction over the courtyard or the tower.
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++)
            if (!supported(level, origin.offset(dx, 0, dz), 10)) return false;
        var approach = origin.south(5);
        if (!supported(level, approach, 4)) return false;
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            var pos = origin.offset(dx, 0, dz);
            // At most a one-block rise plus a double-height plant. Remove the upper half first.
            for (int y = 3; y > 0; y--) {
                var at = pos.above(y);
                if (!level.isEmptyBlock(at)) level.setBlock(at, AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            var material = paving(level, pos, dx, dz, climate);
            if (!level.getBlockState(pos).is(material))
                level.setBlock(pos, material.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        WayfarerLayout.build(level, origin, climate);
        WayfarerCache.place(level, cache(origin), climate);
        return true;
    }

    private static Block paving(WorldGenLevel world, BlockPos pos, int x, int z, Climate climate) {
        var surface = world.getBlockState(pos);
        int wear = (int)(RandomSupport.mixStafford13(world.getSeed() ^ pos.asLong()) & 7);
        boolean path = z == 2 && Math.abs(x) <= 3 || z > 2 && Math.abs(x) <= 1 || x == 0 && z == 1;
        if (!path && ground(surface) && (Math.max(Math.abs(x), Math.abs(z)) == 4 || wear < 5))
            return surface.getBlock();
        return switch (climate) {
            case HOT -> wear < 2 ? CUT_SANDSTONE : wear < 6 ? SANDSTONE : SAND;
            case COLD -> wear < 2 ? ANDESITE : wear < 6 ? COBBLESTONE : GRAVEL;
            case TEMPERATE -> wear < 2 ? MOSSY_COBBLESTONE : wear < 5 ? COARSE_DIRT : COBBLESTONE;
        };
    }
}
