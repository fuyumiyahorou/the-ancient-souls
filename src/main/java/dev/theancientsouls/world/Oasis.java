package dev.theancientsouls.world;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A sheltered spring formed during surface decoration of a new dryland chunk. */
public final class Oasis extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
    private static final TagKey<Biome> DRYLANDS = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "oasis"));

    private Oasis() { super(NoneFeatureConfiguration.CODEC); }

    public static void register(IEventBus bus) {
        FEATURES.register("oasis", Oasis::new);
        FEATURES.register(bus);
    }

    /** One of the four inner chunks per 4x4 region, including west and north of the origin. */
    public static boolean candidate(long seed, int chunkX, int chunkZ) {
        long region = Math.floorDiv(chunkX, 4) * 341873128712L + Math.floorDiv(chunkZ, 4) * 132897987541L;
        long bits = RandomSupport.mixStafford13(seed + region + 0x4f415349535f3137L);
        return Math.floorMod(chunkX, 4) == 1 + (bits & 1) && Math.floorMod(chunkZ, 4) == 1 + (bits >>> 1 & 1);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region) || region.getLevel().dimension() != Level.OVERWORLD)
            return false;
        var pos = region.getCenter();
        if (pos.x != context.origin().getX() >> 4 || pos.z != context.origin().getZ() >> 4
                || !candidate(region.getSeed(), pos.x, pos.z)) return false;
        var chunk = region.getChunk(pos.x, pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)) return false;
        return build(region, chunk);
    }

    static boolean build(WorldGenLevel world, ChunkAccess chunk) {
        var site = OasisPlot.find(chunk);
        if (site == null) return false;
        var spring = site.spring();
        var low = spring.offset(-5, -2, -5);
        var high = spring.offset(5, 8, 5);
        if (world.isOutsideBuildHeight(low) || world.isOutsideBuildHeight(high)
                || !world.getWorldBorder().isWithinBounds(low) || !world.getWorldBorder().isWithinBounds(high)
                || !world.ensureCanWrite(low) || !world.ensureCanWrite(high)) return false;
        // The centre of a placement can be in a different biome from the original decorator sample.
        if (world instanceof WorldGenRegion && !world.getBiome(spring.above()).is(DRYLANDS)) return false;
        OasisBank.build(world, site);
        return true;
    }

    /** Read the two exposed spring vents and their distinct beds, without a marker entity or saved index. */
    @Nullable
    public static BlockPos locate(@Nullable LevelChunk chunk) {
        if (chunk == null) return null;
        for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) {
            int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (y < chunk.getMinBuildHeight() + 2) continue;
            var pos = chunk.getPos().getBlockAt(x, y, z);
            var vent = OasisBank.vent(pos);
            if (chunk.getBlockState(pos.below(2)).is(Blocks.CLAY)
                    && chunk.getBlockState(vent.below(2)).is(Blocks.CALCITE)
                    && source(chunk, pos) && source(chunk, pos.below())
                    && source(chunk, vent) && source(chunk, vent.below())) return pos;
        }
        return null;
    }

    private static boolean source(LevelChunk chunk, BlockPos pos) {
        var state = chunk.getBlockState(pos);
        return state.is(Blocks.WATER) && state.getFluidState().isSource();
    }
}
