package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.equipment.Fittings;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Apply the normal two-handed pose to fitted bows without changing general item identity. */
@Mixin(ItemInHandRenderer.class)
abstract class RangedHandMixin {
    @WrapOperation(method = {"evaluateWhichHandsToRender", "selectionUsingItemWhileHoldingBowLike", "isChargedCrossbow"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"))
    private static boolean ancient$bowHands(ItemStack stack, Item expected, Operation<Boolean> original) {
        return original.call(stack, expected) || Fittings.fitted(stack) &&
            (expected == Items.BOW && stack.getItem() instanceof BowItem ||
             expected == Items.CROSSBOW && stack.getItem() instanceof CrossbowItem);
    }
}
