package dev.theancientsouls.check.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.check.TestModifiers;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InputConstants.class)
abstract class InventoryInput {
    @Inject(method="isKeyDown",at=@At("HEAD"),cancellable=true)
    private static void ancient$modifier(long window,int key,CallbackInfoReturnable<Boolean> cir) {
        if ((key==GLFW.GLFW_KEY_LEFT_SHIFT && TestModifiers.shift)
                || (key==GLFW.GLFW_KEY_LEFT_CONTROL && TestModifiers.ctrl)) cir.setReturnValue(true);
    }
}
