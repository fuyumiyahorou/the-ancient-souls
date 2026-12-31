package dev.theancientsouls.mixin;

import dev.theancientsouls.golden.trade.Skirmishes;
import java.util.Optional;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.PiglinBruteAi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PiglinBruteAi.class)
abstract class PiglinBruteTargetMixin {
    @Inject(method="findNearestValidAttackTarget",at=@At("RETURN"),cancellable=true)
    private static void ancient$role(AbstractPiglin brute,CallbackInfoReturnable<Optional<? extends LivingEntity>> cir) {
        cir.setReturnValue(Skirmishes.choose(brute,cir.getReturnValue()));
    }
}
