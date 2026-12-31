package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.world.RainBands;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Level.class)
abstract class RegionalRainMixin {
    // Retain vanilla sky access and roof checks, including the temperature system's isRainingAt query.
    @WrapOperation(method="isRainingAt", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation ancient$rainAt(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        return RainBands.local((Level)(Object)this, biome, pos, original.call(biome, pos));
    }
}
