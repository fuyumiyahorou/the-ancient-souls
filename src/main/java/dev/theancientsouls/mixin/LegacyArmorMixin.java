package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class LegacyArmorMixin {
    // Falling blocks and freezing check the slot directly instead of reading armor attributes.
    @ModifyExpressionValue(method = {"hurt", "canFreeze"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getItemBySlot(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack ancient$noLegacyProtection(ItemStack stack) {
        return GearPolicy.disabled(stack) || Equipment.broken(stack) ? ItemStack.EMPTY : stack;
    }
}
