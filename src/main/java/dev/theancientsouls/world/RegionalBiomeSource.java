package dev.theancientsouls.world;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A subregion of one seeded biome, used only by new Great Ranges presets. */
public final class RegionalBiomeSource extends BiomeSource {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "regional");
    public static final MapCodec<RegionalBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    BiomeSource.CODEC.fieldOf("base").forGetter(source -> source.base),
                    RegistryFixedCodec.create(Registries.BIOME).fieldOf("parent").forGetter(source -> source.parent),
                    RegistryFixedCodec.create(Registries.BIOME).fieldOf("variant").forGetter(source -> source.variant)
            ).apply(instance, instance.stable(RegionalBiomeSource::new)));

    private final BiomeSource base;
    private final Holder<Biome> parent;
    private final Holder<Biome> variant;
    private final int salt;

    private RegionalBiomeSource(BiomeSource base, Holder<Biome> parent, Holder<Biome> variant) {
        this.base = base;
        this.parent = parent;
        this.variant = variant;
        this.salt = variant.unwrapKey().orElseThrow().location().hashCode();
    }

    @Override
    protected MapCodec<RegionalBiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(base.possibleBiomes().stream(), Stream.of(variant));
    }

    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
        Holder<Biome> original = base.getNoiseBiome(x, y, z, sampler);
        return original == parent && inPatch(x, z) ? variant : original;
    }

    // Only the parent biome pays for the mask. Interpolate four corners every 256 blocks
    // using quart coordinates, including across zero. No extra climate sample or RNG state.
    private boolean inPatch(int x, int z) {
        int a = x >> 6;
        int b = z >> 6;
        double u = Mth.smoothstep((x & 63) / 64.0);
        double v = Mth.smoothstep((z & 63) / 64.0);
        return Mth.lerp2(u, v, corner(a, b), corner(a + 1, b),
                corner(a, b + 1), corner(a + 1, b + 1)) > 0.20;
    }

    private double corner(int x, int z) {
        return Mth.murmurHash3Mixer(salt + 73428767 * x + 912931 * z) * 0x1.0p-31;
    }

    @Override
    public void addDebugInfo(List<String> info, BlockPos pos, Climate.Sampler sampler) {
        base.addDebugInfo(info, pos, sampler);
    }
}
