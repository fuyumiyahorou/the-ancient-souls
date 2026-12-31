package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.theancientsouls.end.dragon.DragonBattle;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonPhaseInstance;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnderDragon.class)
abstract class EndDragonBattleMixin {
    @Inject(method="aiStep",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;checkCrystals()V"))
    private void ancient$battle(CallbackInfo ci) {
        DragonBattle.step((EnderDragon)(Object)this);
    }

    @WrapWithCondition(method="aiStep",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/boss/enderdragon/phases/DragonPhaseInstance;doServerTick()V"))
    private boolean ancient$vanillaAI(DragonPhaseInstance phase) {
        return !DragonBattle.active((EnderDragon)(Object)this);
    }

    @ModifyExpressionValue(method="aiStep",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/boss/enderdragon/phases/DragonPhaseInstance;getFlyTargetLocation()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 ancient$vanillaSteering(Vec3 old) {
        return DragonBattle.active((EnderDragon)(Object)this) ? null : old;
    }

    // Prevent the default contact hits and repeated wing pushes during recovery and blink grace.
    @Inject(method={"knockBack(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;)V","hurt(Ljava/util/List;)V"},
            at=@At("HEAD"),cancellable=true)
    private void ancient$contact(CallbackInfo ci) {
        if (DragonBattle.active((EnderDragon)(Object)this)) ci.cancel();
    }
}
