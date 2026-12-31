package dev.theancientsouls.landmarks;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Local minima of the existing surface-structure rarity rolls. No neighbouring terrain reads. */
public final class DungeonSpacing {
    private static final int STEP = GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
    private static final int RADIUS = 2;
    private final ResourceLocation id;
    // The same feature can be used by several saves or presets. Never retain their generators.
    private final Map<ChunkGenerator, Integer> indices = Collections.synchronizedMap(new WeakHashMap<>());

    DungeonSpacing(String site) {
        id = ResourceLocation.fromNamespaceAndPath(MOD_ID, site + "_dungeon");
    }

    @SuppressWarnings("deprecation") // Use the generator's settings getter, just as ChunkGenerator does.
    boolean accepts(WorldGenLevel level, ChunkGenerator generator, BlockPos sample) {
        int index = indices.computeIfAbsent(generator, g -> {
            var ordered = FeatureSorter.buildFeaturesPerStep(List.copyOf(g.getBiomeSource().possibleBiomes()),
                    holder -> g.getBiomeGenerationSettings(holder).features(), true);
            var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(id);
            return placed == null || STEP >= ordered.size() ? -1 : ordered.get(STEP).features().indexOf(placed);
        });
        // The first placement modifier already applied the data pack's rarity filter.
        // Any lower roll in the neighbourhood would have passed the same filter.
        return index >= 0 && allows(level.getSeed(), sample.getX() >> 4, sample.getZ() >> 4, index, 1);
    }

    /** Replay both the initial 1/chance check and the minimum spacing check for a survey. */
    public static boolean allows(long seed, int cx, int cz, int featureIndex, int chance) {
        if (chance <= 0 || featureIndex < 0) return false;
        var random = new WorldgenRandom(new XoroshiroRandomSource(seed));
        float roll = rarity(random, seed, cx, cz, featureIndex);
        if (roll >= 1f / chance) return false;
        for (int dz = -RADIUS; dz <= RADIUS; dz++) {
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                if (dx == 0 && dz == 0) continue;
                float other = rarity(random, seed, cx + dx, cz + dz, featureIndex);
                // Break equal 24-bit rolls by (z,x), including across negative coordinates.
                if (other < roll || other == roll && (dz < 0 || dz == 0 && dx < 0)) return false;
            }
        }
        return true;
    }

    private static float rarity(WorldgenRandom random, long seed, int cx, int cz, int featureIndex) {
        long decoration = random.setDecorationSeed(seed, cx << 4, cz << 4);
        random.setFeatureSeed(decoration, featureIndex, STEP);
        return random.nextFloat();
    }
}
