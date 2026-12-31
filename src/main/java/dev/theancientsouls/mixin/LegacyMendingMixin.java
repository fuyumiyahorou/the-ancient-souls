package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.GearPolicy;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(EnchantmentHelper.class)
abstract class LegacyMendingMixin {
    // This lookup reads the raw enchantment component, bypassing GetEnchantmentLevelEvent.
    @ModifyVariable(method = "getRandomItemWith", at = @At("HEAD"), argsOnly = true)
    private static Predicate<ItemStack> ancient$excludeLegacy(Predicate<ItemStack> filter) {
        return filter.and(stack -> !GearPolicy.disabled(stack));
    }
}
