package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.theancientsouls.food.BerryHarvest;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SweetBerryBushBlock.class)
abstract class BerryHarvestMixin {
    // Vanilla rolls and drops the fruit before attempting the reset. Hold that exact stack
    // for this invocation only. Sound, vibration, hand selection and bone meal stay vanilla.
    @WrapWithCondition(method = "useWithoutItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/SweetBerryBushBlock;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V"))
    private boolean ancient$deferBerries(Level level, BlockPos pos, ItemStack stack,
                                         @Share("berries") LocalRef<ItemStack> pending) {
        if (!(level instanceof ServerLevel) || !stack.is(Items.SWEET_BERRIES)) return true;
        pending.set(stack);
        return false;
    }

    @WrapOperation(method = "useWithoutItem", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean ancient$resetBush(Level level, BlockPos pos, BlockState next, int flags, Operation<Boolean> reset,
                                     @Local(argsOnly = true) BlockState before,
                                     @Local(argsOnly = true) Player player,
                                     @Share("berries") LocalRef<ItemStack> pending) {
        if (!(level instanceof ServerLevel server) || pending.get() == null)
            return reset.call(level, pos, next, flags);
        if (server.getBlockState(pos) != before || !reset.call(level, pos, next, flags)) return false;
        BerryHarvest.picked(server, pos, before, pending.get(), player);
        return true;
    }
}
