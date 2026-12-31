package dev.theancientsouls;

import com.mojang.serialization.JsonOps;
import dev.theancientsouls.world.GreatRangesGenerator;
import java.util.HashSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.WorldPresetTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class WorldPresetTests {
    @GameTest(template = "empty")
    public static void greatRangesPreset(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        var presets = access.registryOrThrow(Registries.WORLD_PRESET);
        var key = ResourceKey.create(Registries.WORLD_PRESET, GreatRangesGenerator.ID);
        var preset = presets.getHolderOrThrow(key);
        test.assertTrue(preset.is(WorldPresetTags.NORMAL), "preset absent from Create World");
        var dimensions = preset.value().createWorldDimensions();
        test.assertTrue(dimensions.dimensions().size() == 3, "unexpected dimension count");
        test.assertTrue(dimensions.get(LevelStem.NETHER).orElseThrow().generator() instanceof NoiseBasedChunkGenerator nether
                && nether.stable(NoiseGeneratorSettings.NETHER), "Nether settings changed");
        test.assertTrue(dimensions.get(LevelStem.END).orElseThrow().generator() instanceof NoiseBasedChunkGenerator end
                && end.stable(NoiseGeneratorSettings.END), "End settings changed");

        var normal = (NoiseBasedChunkGenerator) presets.getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        test.assertTrue(normal.stable(NoiseGeneratorSettings.OVERWORLD), "vanilla overworld replaced");
        var ops = access.createSerializationContext(JsonOps.INSTANCE);
        var data = ChunkGenerator.CODEC.encodeStart(ops, dimensions.overworld()).getOrThrow();
        var restored = ChunkGenerator.CODEC.parse(ops, data).getOrThrow();
        test.assertTrue(restored instanceof GreatRangesGenerator, "lost generator on save");
        for (long seed : new long[]{21987L, -776361L}) {
            inspectTerrain(test, seed, (GreatRangesGenerator) restored, normal);
        }
        test.succeed();
    }

    private static void inspectTerrain(GameTestHelper test, long seed,
                                       GreatRangesGenerator ranges, NoiseBasedChunkGenerator normal) {
        var level = test.getLevel();
        var noises = level.registryAccess().lookupOrThrow(Registries.NOISE);
        var state = RandomState.create(ranges.generatorSettings().value(), noises, seed);
        var control = RandomState.create(normal.generatorSettings().value(), noises, seed);
        boolean higher = false, valley = false, lowland = false, diverse = false;
        double regionalVariation = 0, normalVariation = 0;
        for (int z = -8192; z <= 8192; z += 512) {
            var localBiomes = new HashSet<ResourceKey<Biome>>();
            double last = 0, lastNormal = 0;
            int previousBand = -1;
            for (int x = -4096; x <= 4096; x += 128) {
                var point = new DensityFunction.SinglePointContext(x, 64, z);
                double t = state.router().temperature().compute(point);
                double vanilla = control.router().temperature().compute(point);
                if (x != -4096) {
                    regionalVariation += Math.abs(t - last);
                    normalVariation += Math.abs(vanilla - lastNormal);
                }
                last = t;
                lastNormal = vanilla;
                int band = t < -0.45 ? 0 : t < -0.15 ? 1 : t < 0.2 ? 2 : t < 0.55 ? 3 : 4;
                if (previousBand != band) localBiomes.clear();
                previousBand = band;
                if (!diverse && state.router().continents().compute(point) > -0.11) {
                    var biome = ranges.getBiomeSource().getNoiseBiome(x / 4, 16, z / 4, state.sampler());
                    localBiomes.add(biome.unwrapKey().orElseThrow());
                    diverse = localBiomes.size() >= 3;
                }

                if (higher && valley && lowland) continue;
                double delta = state.router().depth().compute(point) - control.router().depth().compute(point);
                if (!higher && delta > 0.25) {
                    int oldY = normal.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, control);
                    int newY = ranges.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                    higher = newY > oldY + 16;
                }
                if (!valley && delta < -0.03) {
                    var column = ranges.getBaseColumn(x, z, level, state);
                    valley = column.getBlock(62).getFluidState().isSource();
                }
                if (!lowland && delta == 0 && state.router().continents().compute(point) > 0) {
                    int y = ranges.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state);
                    lowland = y >= 64 && y <= 90;
                }
            }
        }
        test.assertTrue(regionalVariation < normalVariation, "temperature regions too small for seed " + seed);
        test.assertTrue(diverse, "no multi-biome region for seed " + seed);
        test.assertTrue(higher && valley && lowland, "missing uplift, river water or lowland for seed " + seed
                + " (" + higher + ", " + valley + ", " + lowland + ")");
    }
}
