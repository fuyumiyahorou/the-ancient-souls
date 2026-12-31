package dev.theancientsouls.souls.mixin;

import dev.theancientsouls.souls.Souls;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class SleepCounterMixin {
    @Inject(method = "isSleepingLongEnough", at = @At("HEAD"), cancellable = true)
    private void theAncientSouls$allowTimeToChoose(CallbackInfoReturnable<Boolean> result) {
        if ((Object)this instanceof ServerPlayer player && Souls.choosing(player)) result.setReturnValue(false);
    }
}
