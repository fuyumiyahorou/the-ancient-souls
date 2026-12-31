package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.Equipment;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class MobMeleeWearMixin {
    // Vanilla only runs the weapon callbacks for players. Finish the last hit's enchantments before wear.
    @Inject(method = "doHurtTarget", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;doPostAttackEffects(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private void ancient$wearMeleeWeapon(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (!(target instanceof LivingEntity victim)) return;
        var mob = (Mob)(Object)this;
        var weapon = mob.getMainHandItem();
        if (Equipment.isEquipment(weapon) && !Equipment.broken(weapon)
                && weapon.getItem().hurtEnemy(weapon, victim, mob))
            weapon.getItem().postHurtEnemy(weapon, victim, mob);
    }
}
