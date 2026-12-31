package dev.theancientsouls.world;

import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RegionalBiomeSourceTests {
    @GameTest(template = "empty")
    public static void regionalClimateReferences(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        var presets = access.registryOrThrow(Registries.WORLD_PRESET);
        var current = (GreatRangesGenerator) presets.getOrThrow(ResourceKey.create(Registries.WORLD_PRESET,
                GreatRangesGenerator.ID)).createWorldDimensions().overworld();
        // Saved generators hold density-function keys. Exercise the pre-0.55 keys as well
        // as a fresh preset so extending a world cannot silently adopt the new climate.
        var ops = access.createSerializationContext(JsonOps.INSTANCE);
        var data = ChunkGenerator.CODEC.encodeStart(ops, current).getOrThrow().getAsJsonObject();
        for (String key : List.of("temperature", "humidity")) {
            test.assertTrue(data.get(key).getAsString().equals(MOD_ID + ":great_ranges/local_" + key),
                    "new preset climate " + key);
            data.addProperty(key, MOD_ID + ":great_ranges/" + key);
        }
        var legacy = (GreatRangesGenerator) ChunkGenerator.CODEC.parse(ops, data).getOrThrow();
        test.assertTrue(data.equals(ChunkGenerator.CODEC.encodeStart(ops, legacy).getOrThrow()),
                "legacy generator changed on save");
        var noises = access.lookupOrThrow(Registries.NOISE);
        var oldRouter = RandomState.create(legacy.generatorSettings().value(), noises, 77113L).router();
        var newRouter = RandomState.create(current.generatorSettings().value(), noises, 77113L).router();
        double oldT=0, oldH=0, newT=0, newH=0;
        for (int z : new int[]{-1536, 1536}) {
            for (int x=-4096; x<4096; x+=64) {
                var here = new DensityFunction.SinglePointContext(x, 64, z);
                var next = new DensityFunction.SinglePointContext(x+64, 64, z);
                test.assertTrue(oldRouter.depth().compute(here)==newRouter.depth().compute(here)
                        && oldRouter.ridges().compute(here)==newRouter.ridges().compute(here)
                        && oldRouter.continents().compute(here)==newRouter.continents().compute(here),
                        "local climate shifted terrain");
                oldT+=Math.abs(oldRouter.temperature().compute(next)-oldRouter.temperature().compute(here));
                oldH+=Math.abs(oldRouter.vegetation().compute(next)-oldRouter.vegetation().compute(here));
                newT+=Math.abs(newRouter.temperature().compute(next)-newRouter.temperature().compute(here));
                newH+=Math.abs(newRouter.vegetation().compute(next)-newRouter.vegetation().compute(here));
            }
        }
        test.assertTrue(newT>oldT && newH>oldH, "missing regional climate transitions");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void regionalBiomeDistribution(GameTestHelper test) {
        inspect(test, LevelStem.OVERWORLD, Biomes.TAIGA, "frostwood");
        inspect(test, LevelStem.NETHER, Biomes.BASALT_DELTAS, "ember_crags");
        inspect(test, LevelStem.END, Biomes.END_HIGHLANDS, "luminous_heights");
        test.succeed();
    }

    @SuppressWarnings("deprecation")
    private static void inspect(GameTestHelper test, ResourceKey<LevelStem> dimension,
                                ResourceKey<Biome> parent, String name) {
        var access = test.getLevel().registryAccess();
        var presets = access.registryOrThrow(Registries.WORLD_PRESET);
        var ranges = presets.getOrThrow(ResourceKey.create(Registries.WORLD_PRESET, GreatRangesGenerator.ID));
        var generator = (NoiseBasedChunkGenerator) ranges.createWorldDimensions().get(dimension).orElseThrow().generator();
        var base = presets.getOrThrow(WorldPresets.NORMAL).createWorldDimensions().get(dimension)
                .orElseThrow().generator().getBiomeSource();
        var variant = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(
                ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, name)));
        var ops = access.createSerializationContext(JsonOps.INSTANCE);
        var json = ChunkGenerator.CODEC.encodeStart(ops, generator).getOrThrow();
        var restored = ChunkGenerator.CODEC.parse(ops, json).getOrThrow().getBiomeSource();
        var possible = restored.possibleBiomes();
        test.assertTrue(restored instanceof RegionalBiomeSource && !base.possibleBiomes().contains(variant)
                && possible.contains(variant) && possible.containsAll(base.possibleBiomes())
                && possible.size() == base.possibleBiomes().size() + 1, "possible biomes " + name);
        FeatureSorter.buildFeaturesPerStep(List.copyOf(possible), h -> generator.getBiomeGenerationSettings(h).features(), true);

        for (long seed : new long[]{24L, -776361L}) {
            // Feed both sources the exact same seeded router, including Great Ranges relief.
            var sampler = RandomState.create(generator.generatorSettings().value(),
                    access.lookupOrThrow(Registries.NOISE), seed).sampler();
            int kept = 0, changed = 0, cells = 0;
            boolean patch = false;
            // Coprime to the mask spacing, so samples do not all hit corner values.
            for (int z = -2048; z <= 2048; z += 63) {
                for (int x = -2048; x <= 2048; x += 63) {
                    cells++;
                    var original = base.getNoiseBiome(x, 16, z, sampler);
                    var actual = restored.getNoiseBiome(x, 16, z, sampler);
                    test.assertTrue(actual == generator.getBiomeSource().getNoiseBiome(x, 16, z, sampler),
                            "save changed biome " + name);
                    if (actual == variant) {
                        test.assertTrue(original.is(parent), "outside parent " + name);
                        if (changed++ == 0) {
                            var found = restored.findBiomeHorizontal(QuartPos.toBlock(x), 64, QuartPos.toBlock(z),
                                    8, h -> h == variant, RandomSource.create(seed), sampler);
                            test.assertTrue(found != null && found.getSecond() == variant, "locate " + name);
                        }
                        if (!patch) {
                            patch = true;
                            for (int dx = -4; dx <= 4 && patch; dx++) {
                                patch = restored.getNoiseBiome(x + dx, 16, z, sampler) == variant;
                            }
                        }
                    } else {
                        test.assertTrue(actual == original, "unexpected substitution " + name);
                        if (actual.is(parent)) kept++;
                    }
                }
            }
            System.out.println("TAS_REGIONAL_BIOME variant=" + name + " seed=" + seed + " cells=" + cells
                    + " original=" + kept + " replaced=" + changed + " contiguous=" + patch);
            test.assertTrue(kept > 0 && patch, "absent parent or patch " + name + " seed=" + seed);
        }
    }
}
