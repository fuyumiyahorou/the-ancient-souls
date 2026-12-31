package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.theancientsouls.myth.mount.FlightInput;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
abstract class FlightHandsMixin {
    @ModifyReturnValue(method="isHandsBusy",at=@At("RETURN"))
    private boolean ancient$mountInput(boolean vanilla) {
        return vanilla || FlightInput.active((LocalPlayer)(Object)this);
    }
}
