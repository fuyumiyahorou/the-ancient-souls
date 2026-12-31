package dev.theancientsouls.background;

import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Skip the playback device altogether, including initial startup and resource reloads. */
@Mixin(SoundEngine.class)
abstract class SilentAudio {
    @Inject(method="loadLibrary",at=@At("HEAD"),cancellable=true)
    private void tas$skipPlayback(CallbackInfo ci) {
        if (!Boolean.getBoolean("tas.testAudio")) {
            ci.cancel();
            System.out.println("TAS_AUDIO_MUTED playback_device=disabled");
        }
    }

    // The explicit device probe must not start music or incidental world sounds.
    @Inject(method="play",at=@At("HEAD"),cancellable=true)
    private void tas$probeOnly(net.minecraft.client.resources.sounds.SoundInstance sound, CallbackInfo ci) {
        if ("sounds".equals(System.getProperty("tas.saveCheck")) &&
                !sound.getLocation().equals(net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME.getLocation())) ci.cancel();
    }

    @Inject(method="shouldChangeDevice",at=@At("HEAD"),cancellable=true)
    private void tas$skipDevicePoll(CallbackInfoReturnable<Boolean> ci) {
        if (!Boolean.getBoolean("tas.testAudio")) ci.setReturnValue(false);
    }
}
