package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({AbstractSkeleton.class, Pillager.class, Piglin.class})
abstract class RangedMixin {
    @Inject(method = "canFireProjectileWeapon", at = @At("HEAD"), cancellable = true)
    private void ancient$weapon(ProjectileWeaponItem weapon, CallbackInfoReturnable<Boolean> cir) {
        if (weapon == Items.BOW || weapon == Items.CROSSBOW) {
            cir.setReturnValue(false);
            return;
        }
        Mob shooter = (Mob)(Object)this;
        ItemStack held = shooter.getMainHandItem().is(weapon) ? shooter.getMainHandItem() : shooter.getOffhandItem();
        boolean equipped = held.is(weapon);
        if (Fittings.fitted(equipped ? held : weapon.getDefaultInstance())) {
            boolean compatible = shooter instanceof AbstractSkeleton ? weapon instanceof BowItem : weapon instanceof CrossbowItem;
            cir.setReturnValue(compatible && (!equipped || !Equipment.broken(held)));
        }
    }

    @Inject(method = "performRangedAttack", at = @At("HEAD"), cancellable = true)
    private void ancient$checkShot(CallbackInfo ci) {
        Mob shooter = (Mob)(Object)this;
        Class<?> kind = shooter instanceof AbstractSkeleton ? BowItem.class : CrossbowItem.class;
        ItemStack weapon = shooter.getItemInHand(ProjectileUtil.getWeaponHoldingHand(shooter, kind::isInstance));
        if (!kind.isInstance(weapon.getItem()) || !GearPolicy.usableProjectileWeapon(weapon)) ci.cancel();
    }
}
