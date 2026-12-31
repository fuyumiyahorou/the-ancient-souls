package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.theancientsouls.food.GourdHarvest;
import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Adjust the one random growth gate; vanilla still validates soil, light and fruit space. */
@Mixin(StemBlock.class)
abstract class GourdStemMixin {
    @WrapOperation(method = "randomTick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/RandomSource;nextInt(I)I", ordinal = 0))
    private int ancient$seasonalAttempt(RandomSource random, int bound, Operation<Integer> original,
                                        BlockState state, ServerLevel level, BlockPos pos, RandomSource tickRandom) {
        int roll = original.call(random, bound);
        if (!state.is(Blocks.MELON_STEM) && !state.is(Blocks.PUMPKIN_STEM)) return roll;
        return GourdHarvest.seasonalRoll(roll, bound, tickRandom, Climate.season(level, pos));
    }
}
