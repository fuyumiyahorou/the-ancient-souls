package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Change only the local health reading. Vanilla handles icons, flashes, effects and absorption. */
@Mixin(Gui.class)
abstract class HealthHudMixin {
    @ModifyExpressionValue(method = "renderHealthLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;getHealth()F"))
    private float ancient$overallHealth(float health) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.getCameraEntity() != player || !player.isAlive() || player.isSpectator()) return health;
        return Trauma.displayedHealth(player);
    }
}
