package dev.theancientsouls.check.mixin;

import dev.theancientsouls.check.ProgressionEdges;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Screen.class)
abstract class EdgeControl {
    @Inject(method = "hasShiftDown", at = @At("HEAD"), cancellable = true)
    private static void tas$shift(CallbackInfoReturnable<Boolean> result) {
        Boolean key = ProgressionEdges.detailsKey();
        if (key != null) result.setReturnValue(key);
    }

    @Inject(method = "hasControlDown", at = @At("HEAD"), cancellable = true)
    private static void tas$control(CallbackInfoReturnable<Boolean> result) {
        Boolean key = ProgressionEdges.wheelControl();
        if (key != null) result.setReturnValue(key);
    }
}
