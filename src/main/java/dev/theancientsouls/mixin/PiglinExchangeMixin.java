package dev.theancientsouls.mixin;

import dev.theancientsouls.golden.trade.PiglinTrade;
import dev.theancientsouls.golden.trade.Skirmishes;
import java.util.Optional;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PiglinAi.class)
abstract class PiglinExchangeMixin {
    @Inject(method={"canAdmire","wantsToPickup"},at=@At("HEAD"),cancellable=true)
    private static void ancient$noCurrency(Piglin pig,ItemStack stack,CallbackInfoReturnable<Boolean> cir) {
        if (PiglinTrade.currency(stack)) cir.setReturnValue(false);
    }

    @Inject(method="pickUpItem",at=@At("HEAD"),cancellable=true)
    private static void ancient$skipIngot(Piglin pig,ItemEntity stack,CallbackInfo ci) {
        if (PiglinTrade.currency(stack.getItem())) ci.cancel();
    }

    @Inject(method="stopHoldingOffHandItem",at=@At("HEAD"),cancellable=true)
    private static void ancient$returnOldIngot(Piglin pig,boolean barter,CallbackInfo ci) {
        if (PiglinTrade.refund(pig)) ci.cancel();
    }

    @Inject(method="findNearestValidAttackTarget",at=@At("RETURN"),cancellable=true)
    private static void ancient$role(Piglin pig,CallbackInfoReturnable<Optional<? extends LivingEntity>> cir) {
        cir.setReturnValue(Skirmishes.choose(pig,cir.getReturnValue()));
    }

    @Inject(method="setAngerTarget",at=@At("HEAD"),cancellable=true)
    private static void ancient$noChain(AbstractPiglin pig,LivingEntity other,CallbackInfo ci) {
        if (Skirmishes.protectedPair(pig,other)) ci.cancel();
    }
}
