package dev.theancientsouls.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.entity.monster.Silverfish$SilverfishWakeUpFriendsGoal")
abstract class SilverfishWakeMixin {
    // Even with griefing denied, vanilla replaces infested blocks with their host.
    // Skip scheduling that scan. Silverfish still fight and react to broken blocks.
    @Inject(method = "notifyHurt", at = @At("HEAD"), cancellable = true)
    private void ancient$leaveInfestedBlocks(CallbackInfo ci) {
        ci.cancel();
    }
}
