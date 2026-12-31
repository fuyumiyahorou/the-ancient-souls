package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.events.EventEncounters;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EnderMan.class)
abstract class EventWalkerMixin {
    // Change only the teleport decision. The original arrow damage source reaches all listeners.
    @ModifyExpressionValue(method="hurt",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/damagesource/DamageSource;is(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean ancient$walkerDodge(boolean projectile, DamageSource source, float amount) {
        return projectile && !(source.is(DamageTypes.ARROW) && source.getDirectEntity() instanceof AbstractArrow arrow
                && source.getEntity()==arrow.getOwner() && EventEncounters.shoot(arrow,(EnderMan)(Object)this));
    }
}
