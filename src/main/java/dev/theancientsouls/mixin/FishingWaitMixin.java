package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.souls.Angling;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Capture the actual hand used only when the new hook reached the server world. */
@Mixin(FishingRodItem.class)
abstract class FishingWaitMixin {
    @Inject(method = "use", at = @At("RETURN"))
    private void ancient$cast(Level level, Player player, InteractionHand hand,
                              CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        if (level.isClientSide() || !Angling.modularRod(player.getItemInHand(hand))) return;
        FishingHook hook = player.fishing;
        if (hook != null && level.getEntity(hook.getId()) == hook) Angling.markCast(hook, player);
    }
}

/** Change only the third random roll in catchingFish: the initial 100–600 tick wait. */
@Mixin(FishingHook.class)
abstract class FishingHookWaitMixin {
    @Shadow @Final private int lureSpeed;

    @ModifyExpressionValue(method = "catchingFish", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/Mth;nextInt(Lnet/minecraft/util/RandomSource;II)I", ordinal = 2))
    private int ancient$wait(int roll) {
        return Angling.adjustRoll((FishingHook) (Object) this, roll, lureSpeed);
    }
}
