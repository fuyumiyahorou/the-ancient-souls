package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractSkeleton.class)
abstract class SkeletonGearMixin {
    // This goal selector checks instanceof BowItem directly, even for weapons it can't fire.
    @ModifyExpressionValue(method = "reassessWeaponGoal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/monster/AbstractSkeleton;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack ancient$chooseMelee(ItemStack weapon) {
        return GearPolicy.usableProjectileWeapon(weapon) ? weapon : ItemStack.EMPTY;
    }
}
