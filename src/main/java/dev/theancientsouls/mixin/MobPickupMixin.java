package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.*;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(net.minecraft.world.entity.Mob.class)
abstract class MobPickupMixin {
    @Inject(method = "dropCustomDeathLoot", at = @At("HEAD"))
    private void ancient$recoverParts(CallbackInfo ci) {
        GearPolicy.dropIssuedEquipment((net.minecraft.world.entity.Mob)(Object)this);
    }

    // Vanilla only compares SwordItem and DiggerItem. Our blades share a modular item class.
    @Inject(method = "canReplaceCurrentItem", at = @At("HEAD"), cancellable = true)
    private void ancient$compare(ItemStack candidate, ItemStack existing, CallbackInfoReturnable<Boolean> cir) {
        if (existing.isEmpty() || !Equipment.isEquipment(candidate)) return;
        if (GearPolicy.disabled(existing) || Equipment.broken(existing)) {
            cir.setReturnValue(!Equipment.broken(candidate));
            return;
        }
        if (GearPolicy.sameRangedKind(candidate, existing)) {
            int next = Equipment.level(candidate), current = Equipment.level(existing);
            // Let vanilla compare durability and components on equal-tier weapons.
            if (Equipment.broken(candidate) || next != current)
                cir.setReturnValue(!Equipment.broken(candidate) && next > current);
            return;
        }
        if (!(existing.getItem() instanceof BlockItem) && !GearPolicy.generated(existing)
                && !Equipment.skills(existing).contains("attack")) return;
        if (!Equipment.skills(candidate).contains("attack") || existing.getItem() instanceof ProjectileWeaponItem) return;
        cir.setReturnValue(!Equipment.broken(candidate) && Equipment.level(candidate) > Equipment.level(existing));
    }

    @Inject(method = "equipItemIfPossible", at = @At("HEAD"), cancellable = true)
    private void ancient$checkPickup(ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (GearPolicy.disabled(stack) || Equipment.broken(stack)) cir.setReturnValue(ItemStack.EMPTY);
    }
}
