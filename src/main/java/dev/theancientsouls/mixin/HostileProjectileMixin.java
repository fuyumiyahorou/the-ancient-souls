package dev.theancientsouls.mixin;

import dev.theancientsouls.expedition.PressureCombat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
abstract class HostileProjectileMixin {
    @Inject(method = "setOwner", at = @At("TAIL"))
    private void ancient$changeShooter(Entity owner, CallbackInfo ci) {
        PressureCombat.changedOwner((Projectile)(Object)this, owner);
    }

    // Vanilla allows ownerless projectiles to ignite TNT and break pots even when
    // their original shooter could not. Keep impact damage and explosion processing.
    @Inject(method = "mayInteract", at = @At("RETURN"), cancellable = true)
    private void ancient$protectBlocks(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && PressureCombat.hostile((Projectile)(Object)this)) cir.setReturnValue(false);
    }

    // Candle callbacks omit Projectile.mayInteract entirely.
    @Inject(method = "onHitBlock", at = @At("HEAD"), cancellable = true)
    private void ancient$candle(BlockHitResult hit, CallbackInfo ci) {
        var shot = (Projectile)(Object)this;
        if (!shot.level().isClientSide && shot.isOnFire() && PressureCombat.hostile(shot)
                && shot.level().getBlockState(hit.getBlockPos()).getBlock() instanceof AbstractCandleBlock)
            ci.cancel();
    }
}
