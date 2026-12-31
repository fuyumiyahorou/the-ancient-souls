package dev.theancientsouls.mixin;

import dev.theancientsouls.clienthud.KeyCaps;
import net.minecraft.client.GameNarrator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Screens also narrate flattened strings. Expand just our font range before it reaches text to speech. */
@Mixin(GameNarrator.class)
abstract class KeyCapNarrationMixin {
    @ModifyArg(method = {"sayChat","say","sayNow(Ljava/lang/String;)V"}, index = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/text2speech/Narrator;say(Ljava/lang/String;Z)V"))
    private String ancient$readKeyCaps(String text) {
        return KeyCaps.spoken(text);
    }
}
