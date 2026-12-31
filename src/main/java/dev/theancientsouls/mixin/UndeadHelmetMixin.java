package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({AbstractSkeleton.class, Zombie.class})
abstract class UndeadHelmetMixin {
    // Sunlight would otherwise consume the saved helmet's durability and protect the mob.
    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z", ordinal = 0))
    private boolean ancient$noSunProtection(boolean empty) {
        var helmet = ((net.minecraft.world.entity.Mob)(Object)this).getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
        return empty || GearPolicy.disabled(helmet) || Equipment.broken(helmet);
    }
}
