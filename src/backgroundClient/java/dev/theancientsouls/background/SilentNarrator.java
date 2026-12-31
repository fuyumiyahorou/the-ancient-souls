package dev.theancientsouls.background;

import net.minecraft.client.GameNarrator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Narration uses a separate OS service, independent from the game's audio engine. */
@Mixin(GameNarrator.class)
abstract class SilentNarrator {
    @Inject(method={"sayChat","say","sayNow","updateNarratorStatus"},at=@At("HEAD"),cancellable=true)
    private void tas$skipNarration(CallbackInfo ci) {
        ci.cancel(); // An audio probe tests the game mixer, never the OS speech service.
    }
}
