package dev.theancientsouls.adventure.cache;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.core.Direction;

/** A generated cache must be a fresh block. Never set loot on an existing container. */
public final class CachePlacement {
    private CachePlacement() {}

    public static @Nullable BarrelBlockEntity create(WorldGenLevel level, BlockPos pos, Direction facing) {
        if (level.getBlockState(pos).hasBlockEntity()) return null;
        if (!level.setBlock(pos, Blocks.BARREL.defaultBlockState()
                .setValue(BarrelBlock.FACING, facing), Block.UPDATE_CLIENTS)) return null;
        return level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel ? barrel : null;
    }

    /** Vanilla treats zero as "use the opener's random source". Keep even that edge case deterministic. */
    public static long seed(long generated) {
        return generated == 0 ? 0x51ec4c8f34d207abL : generated;
    }
}
