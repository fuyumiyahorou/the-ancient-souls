package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.SkeletonModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkeletonModel.class)
abstract class SkeletonPoseMixin {
    @Unique
    private static boolean ancient$bow(ItemStack stack) {
        return stack.getItem() instanceof BowItem && Fittings.fitted(stack) && GearPolicy.usableProjectileWeapon(stack);
    }

    @Inject(method = "prepareMobModel(Lnet/minecraft/world/entity/Mob;FFF)V", at = @At("RETURN"))
    private void ancient$draw(Mob entity, float swing, float amount, float tick, CallbackInfo ci) {
        if (!entity.isAggressive()) return;
        boolean main = ancient$bow(entity.getMainHandItem());
        if (!main && !ancient$bow(entity.getOffhandItem())) return;
        HumanoidArm arm = main ? entity.getMainArm() : entity.getMainArm().getOpposite();
        SkeletonModel<?> model = (SkeletonModel<?>)(Object)this;
        model.rightArmPose = arm == HumanoidArm.RIGHT ? HumanoidModel.ArmPose.BOW_AND_ARROW : HumanoidModel.ArmPose.EMPTY;
        model.leftArmPose = arm == HumanoidArm.LEFT ? HumanoidModel.ArmPose.BOW_AND_ARROW : HumanoidModel.ArmPose.EMPTY;
    }

    // SkeletonModel applies its melee animation after the humanoid bow pose.
    @WrapOperation(method = "setupAnim(Lnet/minecraft/world/entity/Mob;FFFFF)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;isAggressive()Z"))
    private boolean ancient$melee(Mob mob, Operation<Boolean> original) {
        return original.call(mob) && !ancient$bow(mob.getMainHandItem()) && !ancient$bow(mob.getOffhandItem());
    }
}
