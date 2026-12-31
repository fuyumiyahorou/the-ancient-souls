package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PiglinAi.class)
abstract class ArmorAbilityMixin {
    @WrapOperation(method = "isWearingGold", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;makesPiglinsNeutral(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private static boolean ancient$usableGold(ItemStack stack, LivingEntity wearer, Operation<Boolean> original) {
        if (GearPolicy.disabled(stack) || Equipment.broken(stack)) return false;
        if (!Fittings.fitted(stack)) return original.call(stack, wearer);
        var plate=ArmorSets.piece(stack);
        return plate.active() && ArmorSets.goldKind(plate.material())==ArmorSets.GoldKind.PURE
                && stack.getItem() instanceof net.minecraft.world.item.ArmorItem armor
                && wearer.getItemBySlot(armor.getEquipmentSlot())==stack;
    }
}
