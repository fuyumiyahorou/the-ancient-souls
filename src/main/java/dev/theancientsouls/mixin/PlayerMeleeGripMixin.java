package dev.theancientsouls.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.combat.CombatClient;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class PlayerMeleeGripMixin {
    @Shadow @Final private boolean slim;
    @Unique private CombatClient.Grip ancient$grip;

    // Apply immediately after the base pose, before PlayerModel copies its clothing layers.
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
        at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/model/HumanoidModel;setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V"))
    private void ancient$pose(LivingEntity actor, float stride, float speed, float age, float yaw, float pitch,
                              CallbackInfo ci) {
        ancient$grip = CombatClient.applyPose((PlayerModel<?>)(Object)this, actor, age, slim);
    }

    @Inject(method = "translateToHand", at = @At("TAIL"))
    private void ancient$wrist(HumanoidArm arm, PoseStack pose, CallbackInfo ci) {
        if (ancient$grip == null || ancient$grip.arm() != arm) return;
        // ItemInHandLayer's grip in arm space, after vanilla's slim-arm adjustment.
        // Rotating about X leaves the mirrored lateral offset untouched.
        pose.translate(0, 10 / 16F, -2 / 16F);
        pose.mulPose(Axis.XP.rotationDegrees(ancient$grip.pitch()));
        pose.translate(0, -10 / 16F, 2 / 16F);
    }
}
