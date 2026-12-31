package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.world.RainBands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
abstract class RainBlockMixin {
    // Cauldrons and other precipitation-aware blocks bypass Level.isRainingAt.
    @WrapOperation(method="tickPrecipitation", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation ancient$rainOnBlock(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        return RainBands.local((ServerLevel)(Object)this, biome, pos, original.call(biome, pos));
    }
}
