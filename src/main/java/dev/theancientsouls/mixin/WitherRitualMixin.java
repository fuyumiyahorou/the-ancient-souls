package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.theancientsouls.expedition.WitherArts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.WitherSkullBlock;
import net.minecraft.world.level.block.state.pattern.BlockPattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(WitherSkullBlock.class)
abstract class WitherRitualMixin {
    // Return a failed full pattern before vanilla creates a boss or consumes the ritual.
    // The last skull can be across the boundary from the actual summoning column.
    @ModifyExpressionValue(method="checkSpawn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/SkullBlockEntity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/pattern/BlockPattern;find(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/pattern/BlockPattern$BlockPatternMatch;"))
    private static BlockPattern.BlockPatternMatch ancient$ritual(BlockPattern.BlockPatternMatch match,Level level) {
        if (match!=null && level instanceof ServerLevel server && level.dimension()==Level.END
                && !WitherArts.allowRitual(server,match.getBlock(1,2,0).getPos())) return null;
        return match;
    }
}
