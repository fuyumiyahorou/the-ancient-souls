package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.*;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
abstract class GearWearMixin {
    @Inject(method = "isEnchantable", at = @At("HEAD"), cancellable = true)
    private void ancient$enchantPartsOnly(CallbackInfoReturnable<Boolean> cir) {
        ItemStack stack = (ItemStack)(Object)this;
        if (Equipment.isEquipment(stack) || GearPolicy.disabled(stack)) cir.setReturnValue(false);
    }

    @Inject(method = "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"), cancellable = true)
    private void ancient$keepCore(int amount, net.minecraft.server.level.ServerLevel level,
            net.minecraft.world.entity.LivingEntity holder, java.util.function.Consumer<Item> callback,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        ItemStack stack = (ItemStack)(Object)this;
        if (!Fittings.fitted(stack)) return;
        ci.cancel();
        Fittings.wear(stack, amount, level, holder);
    }
}
