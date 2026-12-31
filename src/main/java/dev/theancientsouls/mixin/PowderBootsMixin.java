package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.PowderSnowBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PowderSnowBlock.class)
abstract class PowderBootsMixin {
    @WrapOperation(method = "canEntityWalkOnPowderSnow", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;canWalkOnPowderedSnow(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private static boolean ancient$leatherBoots(ItemStack stack, LivingEntity wearer, Operation<Boolean> original) {
        if (GearPolicy.disabled(stack) || Equipment.broken(stack)) return false;
        if (Fittings.fitted(stack) && stack.getItem() instanceof ArmorItem armor
                && armor.getType() == ArmorItem.Type.BOOTS && armor.getMaterial() == ArmorMaterials.LEATHER) return true;
        return original.call(stack, wearer);
    }
}
