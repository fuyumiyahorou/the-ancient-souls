package dev.theancientsouls.mixin;

import dev.theancientsouls.combat.CombatClient;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppress vanilla's concurrent attack only while the player has a valid server stroke. */
@Mixin(HumanoidModel.class)
abstract class PlayerMeleePoseMixin {
    @Inject(method = "setupAttackAnimation(Lnet/minecraft/world/entity/LivingEntity;F)V",
        at = @At("HEAD"), cancellable = true)
    private void ancient$skipVanillaSwing(LivingEntity actor, float ageInTicks, CallbackInfo ci) {
        if (!(actor instanceof Player) || !((Object)this instanceof PlayerModel<?>)) return;
        var model = (HumanoidModel<?>)(Object)this;
        if (CombatClient.activePose(model, actor, ageInTicks)) ci.cancel();
    }
}
