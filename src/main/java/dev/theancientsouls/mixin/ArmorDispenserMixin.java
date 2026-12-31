package dev.theancientsouls.mixin;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ArmorItem.class)
abstract class ArmorDispenserMixin {
    @Inject(method = "dispenseArmor", at = @At("HEAD"), cancellable = true)
    private static void ancient$blockDispenser(BlockSource source, ItemStack armor, CallbackInfoReturnable<Boolean> cir) {
        if (GearPolicy.disabled(armor) || Equipment.broken(armor)) cir.setReturnValue(false);
    }
}
