package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
abstract class LegacyToolMixin {
    @Inject(method = "getDestroySpeed", at = @At("HEAD"), cancellable = true)
    private void ancient$noMining(CallbackInfoReturnable<Float> cir) {
        if (GearPolicy.disabled((ItemStack)(Object)this)) cir.setReturnValue(0f);
    }

    @Inject(method = "isCorrectToolForDrops", at = @At("HEAD"), cancellable = true)
    private void ancient$noHarvest(CallbackInfoReturnable<Boolean> cir) {
        if (GearPolicy.disabled((ItemStack)(Object)this)) cir.setReturnValue(false);
    }
}
