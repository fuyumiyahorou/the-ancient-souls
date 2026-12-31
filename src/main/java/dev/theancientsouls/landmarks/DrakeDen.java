package dev.theancientsouls.landmarks;

import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.ecology.SpawnRefuge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One site per six-chunk region before terrain checks. No resident spawn loop or chunk-load hook. */
public final class DrakeDen extends Feature<NoneFeatureConfiguration> {
    public static final String MARKER = MOD_ID + ":drake_den";
    private static final int MIN_SURFACE_Y = 94;
    // Local 6..9 keeps every shelf write at 1..14, even the western fire probe stays inside the chunk.
    private static final int[] OFFSETS = {0, -1, 1, -2};
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
    private static final Direction[] MOUTHS = {Direction.SOUTH, Direction.NORTH, Direction.EAST};
    private final boolean deep;

    private DrakeDen(boolean deep) {
        super(NoneFeatureConfiguration.CODEC);
        this.deep = deep;
    }

    public static void register(IEventBus bus) {
        FEATURES.register("drake_surface", () -> new DrakeDen(false));
        FEATURES.register("drake_deep", () -> new DrakeDen(true));
        FEATURES.register(bus);
    }

    private static long roll(long seed, int cx, int cz, boolean deep) {
        long region = Math.floorDiv(cx, 6) * 341873128712L + Math.floorDiv(cz, 6) * 132897987541L;
        return RandomSupport.mixStafford13(seed + region + (deep ? 0x52444344L : 0x52444353L));
    }

    /** The one-chunk margin on each edge leaves at least three chunks between like sites. */
    public static boolean candidate(long seed, int cx, int cz, boolean deep) {
        long bits = roll(seed, cx, cz, deep);
        return Math.floorMod(cx, 6) == 1 + (bits & 3) && Math.floorMod(cz, 6) == 1 + (bits >>> 2 & 3);
    }

    /** Survey prediction for a successful candidate in non-peaceful worlds. */
    public static boolean occupied(long seed, int cx, int cz, boolean deep) {
        return candidate(seed, cx, cz, deep) && (roll(seed, cx, cz, deep) >>> 4 & 255) >= 77;
    }

    /** Bits 0–3 choose the site and 4–11 its occupancy. Age consumes no terrain or loot RNG. */
    public static boolean juvenile(long seed, int cx, int cz, boolean deep) {
        return !deep && occupied(seed, cx, cz, false) && (roll(seed, cx, cz, false) >>> 12 & 3) == 0;
    }

    public static BlockPos supplies(BlockPos nest) { return nest.offset(4, 0, 2); }

    public enum SurfaceReason {
        WRONG_DIMENSION, UNLOADED, NOT_CANDIDATE, STRUCTURE, EXISTING, NEAR_SPAWN,
        BELOW_94, CENTER_TERRAIN, BUILD_HEIGHT, WRITE_BOUNDS, WORLD_BORDER,
        FIRE_RISK, NO_SUPPORT, OVERHEAD, BLOCK_ENTITY, FLUID, UNSTABLE_FILL,
        ORE, NON_TERRAIN, SLOPE, POOL_BASE, FALLING_ROOF, COVERED, FITS
    }

    /** First failed check. Chunk-wide exclusions have no feet, and only local failures have an obstacle. */
    public record SurfaceProbe(SurfaceReason reason, BlockPos feet, BlockPos obstacle) {}

    /** Read the current terrain of a loaded chunk on the server thread. Decoration-time
     * vegetation, height and feature ordering cannot be reconstructed from a saved world. */
    public static SurfaceProbe inspectSurface(ServerLevel level, LevelChunk chunk) {
        var pos = chunk.getPos();
        if (level.dimension() != Level.OVERWORLD) return new SurfaceProbe(SurfaceReason.WRONG_DIMENSION, null, null);
        if (level.getChunkSource().getChunkNow(pos.x, pos.z) != chunk) return new SurfaceProbe(SurfaceReason.UNLOADED, null, null);
        if (!candidate(level.getSeed(), pos.x, pos.z, false)) return new SurfaceProbe(SurfaceReason.NOT_CANDIDATE, null, null);
        var gate = checkChunk(level, chunk, false);
        if (gate != SurfaceReason.FITS) return new SurfaceProbe(gate, null, null);
        return shelf(level, pos.getMiddleBlockX(), pos.getMiddleBlockZ());
    }

    private static SurfaceReason checkChunk(WorldGenLevel world, ChunkAccess chunk, boolean deep) {
        if (chunk.hasAnyStructureReferences()) return SurfaceReason.STRUCTURE;
        int x = chunk.getPos().getMiddleBlockX(), z = chunk.getPos().getMiddleBlockZ();
        for (var at : chunk.getBlockEntitiesPos()) {
            int dx = at.getX() - x - 4, dz = at.getZ() - z - 2;
            if ((deep ? dx == 0 && dz == 0 : dx >= -2 && dx <= 1 && dz >= -2 && dz <= 1)
                    && world.getBlockEntity(at) instanceof BarrelBlockEntity barrel
                    && (deep ? "deep" : "surface").equals(barrel.getPersistentData().getString(MARKER))) return SurfaceReason.EXISTING;
        }
        if (SpawnRefuge.excludesDen(world.getLevel(), x, z)) return SurfaceReason.NEAR_SPAWN;
        return SurfaceReason.FITS;
    }

    // This step follows vegetation. WORLD_SURFACE_WG can miss the new canopy.
    private static SurfaceProbe surfaceCenter(WorldGenLevel world, int x, int z) {
        var feet = new BlockPos(x, world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
        while (feet.getY() >= MIN_SURFACE_Y && DenLayout.cover(world.getBlockState(feet.below()))) feet = feet.below();
        if (feet.getY() < MIN_SURFACE_Y) return new SurfaceProbe(SurfaceReason.BELOW_94, feet, null);
        if (!DenLayout.ground(world.getBlockState(feet.below())))
            return new SurfaceProbe(SurfaceReason.CENTER_TERRAIN, feet, feet.below());
        return new SurfaceProbe(SurfaceReason.FITS, feet, null);
    }

    // Preserve every original successful site and retain its first failure reason when no alternate fits.
    static SurfaceProbe shelf(WorldGenLevel world, int x, int z) {
        SurfaceProbe first = null;
        for (int dx : OFFSETS) for (int dz : OFFSETS) {
            var result = surfaceCenter(world, x + dx, z + dz);
            if (result.reason() == SurfaceReason.FITS) {
                var layout = new DenLayout(world, result.feet(), false);
                var reason = layout.validate();
                if (reason == SurfaceReason.FITS) return result;
                result = new SurfaceProbe(reason, result.feet(), layout.obstacle());
            }
            if (first == null) first = result;
        }
        return first;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        var world = context.level();
        // Only decorate new terrain. Never retrofit a generated chunk, even with /place feature.
        if (!(world instanceof WorldGenRegion) || world.getLevel().dimension() != Level.OVERWORLD) return false;
        int cx = context.origin().getX() >> 4, cz = context.origin().getZ() >> 4;
        if (!candidate(world.getSeed(), cx, cz, deep)) return false;
        if (checkChunk(world, world.getChunk(cx, cz), deep) != SurfaceReason.FITS) return false;
        int x = cx * 16 + 8, z = cz * 16 + 8;
        boolean inhabited = occupied(world.getSeed(), cx, cz, deep) && world.getDifficulty() != Difficulty.PEACEFUL;
        if (!deep) {
            var center = shelf(world, x, z);
            return center.reason() == SurfaceReason.FITS && build(world, center.feet(), false, inhabited);
        }
        // Start at the lip of a real cave. Only inspect three columns at each height.
        for (int y = -10; y >= -48; y--) {
            var feet = new BlockPos(x, y, z);
            if (mouth(world, feet) != null && !world.getBiome(feet).is(Biomes.DEEP_DARK)
                    && build(world, feet, true, inhabited)) return true;
        }
        return false;
    }

    // Local coordinate 1 or 15 stays untouched. A two-block-high opening must already exist
    // on both sides of the future entrance, with a walkable threshold in the cave.
    static Direction mouth(WorldGenLevel world, BlockPos feet) {
        for (var side : MOUTHS) {
            var lip = feet.relative(side, 7);
            if (!world.isEmptyBlock(lip) || !world.isEmptyBlock(lip.above())
                    || !DenLayout.ground(world.getBlockState(lip.below()))) continue;
            var inner = feet.relative(side, 6);
            if (world.isEmptyBlock(inner) && world.isEmptyBlock(inner.above())) return side;
        }
        return null;
    }

    static boolean build(WorldGenLevel world, BlockPos nest, boolean deep, boolean inhabited) {
        int x = nest.getX() & 15, z = nest.getZ() & 15;
        if (deep ? x != 8 || z != 8 : x < 6 || z < 6 || x > 9 || z > 9) return false;
        Direction door = deep ? mouth(world, nest) : Direction.SOUTH;
        if (door == null) return false;
        var layout = new DenLayout(world, nest, deep);
        if (layout.validate() != SurfaceReason.FITS) return false;
        if (inhabited && !layout.roomForAdult(door)) return false;
        var drake = inhabited ? RedcragDrake.TYPE.get().create(world.getLevel()) : null;
        if (inhabited && drake == null) return false;
        layout.place(inhabited);
        if (drake != null) {
            drake.moveTo(nest.getX() + .5, nest.getY(), nest.getZ() + .5, door.toYRot(), 0);
            drake.setYBodyRot(door.toYRot());
            drake.setYHeadRot(door.toYRot());
            drake.bindNest(nest, deep);
            SpawnRefuge.naturalNest(drake);
            if (juvenile(world.getSeed(), nest.getX() >> 4, nest.getZ() >> 4, deep)) drake.setBaby(true);
            drake.setPersistenceRequired();
            // WorldGenRegion stores this entity in the protochunk. A failed insertion leaves
            // an empty den, never a retry or a second guardian on chunk load.
            world.addFreshEntity(drake);
        }
        return true;
    }
}
