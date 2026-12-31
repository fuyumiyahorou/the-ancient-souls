package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.theancientsouls.clienthud.SeasonalColors;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Apply before vanilla's biome blending, leaving water, item colours and fixed evergreen hues intact. */
@Mixin(Biome.class)
abstract class SeasonalBiomeTintMixin {
    @Shadow public abstract float getBaseTemperature();

    @ModifyReturnValue(method = "getGrassColor", at = @At("RETURN"))
    private int ancient$grass(int base) {
        return SeasonalColors.apply(base, getBaseTemperature(), false);
    }

    @ModifyReturnValue(method = "getFoliageColor", at = @At("RETURN"))
    private int ancient$leaves(int base) {
        return SeasonalColors.apply(base, getBaseTemperature(), true);
    }
}
