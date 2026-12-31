package dev.theancientsouls.check.mixin;

import dev.theancientsouls.check.ProgressionEdges;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiGraphics.class)
abstract class EdgeText {
    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I", at = @At("HEAD"))
    private void tas$footer(Font font, Component label, int x, int y, int color, CallbackInfoReturnable<Integer> result) {
        ProgressionEdges.footer(label);
    }

    @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I", at = @At("HEAD"))
    private void tas$number(Font font, String label, int x, int y, int color, boolean shadow, CallbackInfoReturnable<Integer> result) {
        ProgressionEdges.number(font, label, x, y);
    }
}
