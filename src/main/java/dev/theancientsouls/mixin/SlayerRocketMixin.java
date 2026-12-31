package dev.theancientsouls.mixin;

import dev.theancientsouls.enchant.Slayers;
import dev.theancientsouls.souls.Specialties;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CrossbowItem.class)
abstract class SlayerRocketMixin {
    @Inject(method="createProjectile",at=@At("RETURN"))
    private void ancient$rocket(Level level,LivingEntity shooter,ItemStack weapon,ItemStack ammo,
                                boolean critical,CallbackInfoReturnable<Projectile> result) {
        if (!level.isClientSide && result.getReturnValue() instanceof FireworkRocketEntity rocket) {
            if (shooter instanceof ServerPlayer player) Specialties.rocketLaunch(rocket,player,weapon);
            Slayers.launched(rocket,shooter,weapon);
        }
    }
}
