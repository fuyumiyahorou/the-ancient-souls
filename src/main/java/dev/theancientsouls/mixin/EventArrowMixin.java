package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.souls.Specialties;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.entity.PartEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractArrow.class)
abstract class EventArrowMixin {
    // Non-living targets such as boats do not receive LivingIncomingDamageEvent.
    @ModifyExpressionValue(method="onHitEntity",at=@At(value="FIELD",
            target="Lnet/minecraft/world/entity/projectile/AbstractArrow;baseDamage:D"))
    private double ancient$impactBase(double base, EntityHitResult result) {
        var target = result.getEntity();
        if (target instanceof PartEntity<?> part) target = part.getParent();
        return target instanceof LivingEntity ? Specialties.impactBase((AbstractArrow)(Object)this, base) : base;
    }

    // Only the reference comparison that skips fire and post-hit effects reads this
    // constant. Do not target an ISTORE: damage and the skip flag share the JVM int type.
    @ModifyExpressionValue(method="onHitEntity",at=@At(value="FIELD",
            target="Lnet/minecraft/world/entity/EntityType;ENDERMAN:Lnet/minecraft/world/entity/EntityType;"))
    private EntityType<?> ancient$applyArrowEffects(EntityType<?> skip, EntityHitResult result) {
        if (result.getEntity() instanceof EnderMan walker
                && EventEncounters.shoot((AbstractArrow)(Object)this,walker)) return null;
        return skip;
    }
}
