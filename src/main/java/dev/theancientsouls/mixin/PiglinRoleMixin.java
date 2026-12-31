package dev.theancientsouls.mixin;

import dev.theancientsouls.golden.trade.PiglinMarket;
import dev.theancientsouls.golden.trade.PiglinMerchant;
import dev.theancientsouls.golden.trade.PiglinTrade;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Piglin.class)
abstract class PiglinRoleMixin implements PiglinMerchant {
    @Unique private PiglinMarket ancient$account;

    @Override public PiglinMarket ancient$market(boolean create) {
        if (create && ancient$account==null) ancient$account=new PiglinMarket((Piglin)(Object)this);
        return ancient$account;
    }

    @Inject(method="mobInteract",at=@At("RETURN"),cancellable=true)
    private void ancient$visit(Player player,InteractionHand hand,CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue()==InteractionResult.PASS)
            cir.setReturnValue(PiglinTrade.visit((Piglin)(Object)this,player));
    }
}
