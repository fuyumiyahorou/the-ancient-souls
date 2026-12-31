package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.food.GourdHarvest;
import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** PitcherCropBlock has no CropGrowEvent in NeoForge 21.1.268. Keep both halves under vanilla's control. */
@Mixin(PitcherCropBlock.class)
abstract class SeasonalPitcherMixin {
    @WrapOperation(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/RandomSource;nextInt(I)I", ordinal = 0))
    private int ancient$pitcherChance(RandomSource random, int bound, Operation<Integer> original,
                                      BlockState state, ServerLevel level, BlockPos pos, RandomSource tickRandom) {
        int roll = original.call(random, bound);
        return GourdHarvest.seasonalRoll(roll, bound, tickRandom, Climate.season(level, pos));
    }

    @Inject(method = "grow", at = @At("RETURN"))
    private void ancient$pitcherMaturity(ServerLevel level, BlockState before, BlockPos pos, int steps, CallbackInfo ci) {
        Food.pitcherGrown(level, pos, before);
    }
}
