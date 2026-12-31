package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MerchantOffer.class)
abstract class MerchantOfferMixin {
    // The save codec reads the original field. Network previews and actual purchases use these methods.
    @ModifyReturnValue(method = {"getResult", "assemble"}, at = @At("RETURN"))
    private ItemStack ancient$tradePart(ItemStack original) {
        return GearPolicy.replacement(original);
    }
}
