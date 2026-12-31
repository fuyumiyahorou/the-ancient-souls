package dev.theancientsouls.materials;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A low, walk-through pile. Losing its support uses the same loot table as breaking it. */
final class ForagePile extends Block {
    private static final MapCodec<ForagePile> CODEC = simpleCodec(ForagePile::new);
    private static final VoxelShape SHAPE = box(1, 0, 1, 15, 4, 15);

    ForagePile(Properties properties) {
        super(properties);
    }

    @Override protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
                                                LevelAccessor level, BlockPos pos, BlockPos adjacent) {
        if (side == Direction.DOWN && !neighbor.isFaceSturdy(level, adjacent, Direction.UP))
            return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, side, neighbor, level, pos, adjacent);
    }
}
