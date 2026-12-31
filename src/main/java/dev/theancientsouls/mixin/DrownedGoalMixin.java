package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "net.minecraft.world.entity.monster.Drowned$DrownedTridentAttackGoal")
abstract class DrownedGoalMixin {
    @Redirect(method = "canUse", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"))
    private boolean ancient$usableTrident(ItemStack weapon, Item vanillaTrident) {
        return weapon.getItem() instanceof TridentItem && !GearPolicy.disabled(weapon) && !Equipment.broken(weapon);
    }
}
