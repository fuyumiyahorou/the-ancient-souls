package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.theancientsouls.end.islands.IslandBands;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TheEndBiomeSource.class)
abstract class IslandBiomeMixin {
    @Unique private IslandBands ancient$islands;

    @Inject(method="<init>",at=@At("RETURN"))
    private void ancient$palette(Holder<Biome> center,Holder<Biome> high,Holder<Biome> mid,
                                 Holder<Biome> small,Holder<Biome> barrens,CallbackInfo ci) {
        ancient$islands=new IslandBands(high);
    }

    @ModifyReturnValue(method="collectPossibleBiomes",at=@At("RETURN"))
    private Stream<Holder<Biome>> ancient$additional(Stream<Holder<Biome>> original) {
        return ancient$islands.possible(original);
    }

    @ModifyReturnValue(method="getNoiseBiome",at=@At("RETURN"))
    private Holder<Biome> ancient$variants(Holder<Biome> original,int x,int y,int z,Climate.Sampler sampler) {
        return ancient$islands.select(original,x,z);
    }
}
