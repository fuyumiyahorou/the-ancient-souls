package dev.theancientsouls.mixin;

import dev.theancientsouls.accessories.StoredAmmo;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Player.class)
abstract class StoredAmmoPlayerMixin {
    // Only the final CommonHooks call supplies empty/default creative ammunition.
    // Keep the vanilla held and inventory branches, including held fireworks, untouched.
    @ModifyArg(method="getProjectile", index=2, at=@At(value="INVOKE", ordinal=2, remap=false,
            target="Lnet/neoforged/neoforge/common/CommonHooks;getProjectile(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack ancient$storedAmmo(LivingEntity shooter, ItemStack weapon, ItemStack original) {
        return StoredAmmo.fallback((Player)shooter, weapon, original);
    }
}
