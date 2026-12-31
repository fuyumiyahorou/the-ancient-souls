package dev.theancientsouls.food;

import dev.theancientsouls.ecology.Ecology;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Settle the original berry stack only once the bush has actually returned to its regrowth stage. */
public final class BerryHarvest {
    private BerryHarvest() {}

    public static void picked(ServerLevel level, BlockPos pos, BlockState before, ItemStack berries, Player picker) {
        var chunk = Food.loaded(level, pos);
        if (chunk == null || chunk.getBlockState(pos) != before.setValue(SweetBerryBushBlock.AGE, 1)) return;
        if (before.getValue(SweetBerryBushBlock.AGE) == SweetBerryBushBlock.MAX_AGE) {
            berries.setCount(Food.pickedBerries(level, pos, before, berries.getCount(), picker));
            Ecology.pickedBush(level, pos, before, picker);
        }
        Block.popResource(level, pos, berries);
    }
}
