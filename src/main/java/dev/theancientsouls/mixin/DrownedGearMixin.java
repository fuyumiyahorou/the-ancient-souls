package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Drowned.class)
abstract class DrownedGearMixin {
    @Inject(method = "performRangedAttack", at = @At("HEAD"), cancellable = true)
    private void ancient$checkTrident(CallbackInfo ci) {
        var weapon = ((Drowned)(Object)this).getMainHandItem();
        if (!(weapon.getItem() instanceof TridentItem) || GearPolicy.disabled(weapon) || Equipment.broken(weapon)) ci.cancel();
    }
}
