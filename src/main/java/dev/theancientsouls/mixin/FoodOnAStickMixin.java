package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.Fittings;
import net.minecraft.world.item.FoodOnAStickItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keep the vanilla boost and durability logic, returning the same kind of core used to make the lure. */
@Mixin(FoodOnAStickItem.class)
abstract class FoodOnAStickMixin {
    @ModifyArg(method = "use", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/ItemStack;hurtAndConvertOnBreak(ILnet/minecraft/world/level/ItemLike;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"),
        index = 1)
    private ItemLike ancient$returnRodCore(ItemLike original) {
        Item lure = (Item)(Object)this;
        return original == Items.FISHING_ROD && (lure == Items.CARROT_ON_A_STICK || lure == Items.WARPED_FUNGUS_ON_A_STICK)
            ? Fittings.core("fishing_rod").getItem() : original;
    }
}
