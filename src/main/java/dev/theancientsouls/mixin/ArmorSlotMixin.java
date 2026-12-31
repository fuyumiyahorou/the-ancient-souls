package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.*;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.inventory.ArmorSlot")
abstract class ArmorSlotMixin {
    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
    private void ancient$checkArmor(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (GearPolicy.disabled(stack) || Equipment.broken(stack)) cir.setReturnValue(false);
    }
}
