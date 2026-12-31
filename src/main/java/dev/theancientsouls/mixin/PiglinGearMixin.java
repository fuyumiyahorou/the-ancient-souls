package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Piglin.class)
abstract class PiglinGearMixin {
    // Piglins remove a stack from the ground before attempting to equip it, unlike generic Mob pickup.
    @Inject(method = "wantsToPickUp", at = @At("HEAD"), cancellable = true)
    private void ancient$skipUnusable(ItemStack candidate, CallbackInfoReturnable<Boolean> cir) {
        if (GearPolicy.disabled(candidate) || Equipment.broken(candidate)) cir.setReturnValue(false);
    }

    // PiglinAi already recognises CrossbowItem. The adult's pickup preference still compares the vanilla ID.
    @WrapOperation(method = "canReplaceCurrentItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"))
    private boolean ancient$preferCrossbow(ItemStack stack, Item item, Operation<Boolean> original) {
        if (item == Items.CROSSBOW && stack.getItem() instanceof CrossbowItem && Fittings.fitted(stack))
            return GearPolicy.usableProjectileWeapon(stack);
        return original.call(stack, item);
    }
}
