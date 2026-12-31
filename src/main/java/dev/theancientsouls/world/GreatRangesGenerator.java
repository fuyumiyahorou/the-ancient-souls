package dev.theancientsouls.world;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only used by the opt-in world preset. Save the input references, never the expanded noise graph. */
@EventBusSubscriber(modid = MOD_ID)
public final class GreatRangesGenerator extends NoiseBasedChunkGenerator {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "great_ranges");
    private static final MapCodec<GreatRangesGenerator> RANGE_CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("biome_source").forGetter(GreatRangesGenerator::getBiomeSource),
                    NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(g -> g.base),
                    DensityFunction.HOLDER_HELPER_CODEC.fieldOf("temperature").forGetter(g -> g.temperature),
                    DensityFunction.HOLDER_HELPER_CODEC.fieldOf("humidity").forGetter(g -> g.humidity),
                    DensityFunction.HOLDER_HELPER_CODEC.fieldOf("relief").forGetter(g -> g.relief)
            ).apply(instance, instance.stable(GreatRangesGenerator::new)));

    private final Holder<NoiseGeneratorSettings> base;
    private final DensityFunction temperature;
    private final DensityFunction humidity;
    private final DensityFunction relief;

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> RANGE_CODEC);
        event.register(Registries.BIOME_SOURCE, RegionalBiomeSource.ID, () -> RegionalBiomeSource.CODEC);
    }

    private GreatRangesGenerator(BiomeSource biomes, Holder<NoiseGeneratorSettings> base,
                                 DensityFunction temperature, DensityFunction humidity, DensityFunction relief) {
        super(biomes, Holder.direct(settings(base.value(), temperature, humidity, relief)));
        this.base = base;
        this.temperature = temperature;
        this.humidity = humidity;
        this.relief = relief;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return RANGE_CODEC;
    }

    @Override
    public void applyBiomeDecoration(net.minecraft.world.level.WorldGenLevel level,
            net.minecraft.world.level.chunk.ChunkAccess chunk, net.minecraft.world.level.StructureManager manager) {
        super.applyBiomeDecoration(level, chunk, manager);
        TrailCave.place(level, chunk);
    }

    @SuppressWarnings("deprecation")
    private static NoiseGeneratorSettings settings(NoiseGeneratorSettings base, DensityFunction temperature,
                                                    DensityFunction humidity, DensityFunction relief) {
        // The 1.21.1 overworld depth gradient falls by 1/128 per block. Apply relief before
        // cave carving, to both surface estimates and the solid terrain, as well as biome depth.
        var gradient = DensityFunctions.yClampedGradient(-64, 320, 1.5, -1.5);
        var shaped = DensityFunctions.add(gradient, relief);
        DensityFunction.Visitor adjust = function -> gradient.equals(function) ? shaped : function;
        var r = base.noiseRouter();
        var router = new NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(),
                r.lavaNoise(), temperature, humidity, r.continents(), r.erosion(), r.depth().mapAll(adjust),
                r.ridges(), r.initialDensityWithoutJaggedness().mapAll(adjust), r.finalDensity().mapAll(adjust),
                r.veinToggle(), r.veinRidged(), r.veinGap());
        return new NoiseGeneratorSettings(base.noiseSettings(), base.defaultBlock(), base.defaultFluid(), router,
                base.surfaceRule(), base.spawnTarget(), base.seaLevel(), base.disableMobGeneration(),
                base.isAquifersEnabled(), base.oreVeinsEnabled(), base.useLegacyRandomSource());
    }
}
