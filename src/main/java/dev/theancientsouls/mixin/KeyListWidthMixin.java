package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** At the minimum GUI width, keep the native rows, their 10px gutter and 6px scrollbar on screen. */
@Mixin(KeyBindsList.class)
abstract class KeyListWidthMixin {
    @ModifyReturnValue(method = "getRowWidth", at = @At("RETURN"))
    private int ancient$fitKeyList(int original) {
        return Math.min(original, ((KeyBindsList)(Object)this).getWidth()-34);
    }
}
