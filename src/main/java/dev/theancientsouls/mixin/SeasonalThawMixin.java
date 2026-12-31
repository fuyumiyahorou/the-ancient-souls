package dev.theancientsouls.mixin;

import dev.theancientsouls.world.SeasonalSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SnowLayerBlock.class)
abstract class SeasonalThawMixin extends Block {
    private SeasonalThawMixin(Properties properties) { super(properties); }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        if (level instanceof ServerLevel server) SeasonalSnow.forget(server, pos);
        super.onRemove(state, level, pos, replacement, moving);
    }

    @Inject(method = "randomTick", at = @At("RETURN"))
    private void ancient$thaw(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        SeasonalSnow.thaw(level, pos, state);
    }
}
