package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.world.RainBands;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class RainRendererMixin {
    @Shadow private ClientLevel level;

    // Keep column rendering, splash particles and the rain-sound sample on the same moving front.
    @WrapOperation(method={"renderSnowAndRain", "tickRain"}, require=2, at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation ancient$rainCurtain(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        return RainBands.local(level, biome, pos, original.call(biome, pos));
    }
}
