package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class PlayerHelmetMixin {
    @WrapOperation(method = "turtleHelmetTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"))
    private boolean ancient$turtleShell(ItemStack stack, Item expected, Operation<Boolean> original) {
        if (expected != Items.TURTLE_HELMET) return original.call(stack, expected);
        return stack.getItem() instanceof ArmorItem armor && armor.getMaterial() == ArmorMaterials.TURTLE
                && Fittings.fitted(stack) && !Equipment.broken(stack);
    }
}
