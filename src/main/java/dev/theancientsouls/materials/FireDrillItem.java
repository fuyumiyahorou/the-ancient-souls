package dev.theancientsouls.materials;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;

/** One drill restarts a dry hearth without replacing the block or its cooking inventory. */
final class FireDrillItem extends Item {
    FireDrillItem(Properties properties) {
        super(properties);
    }

    @Override public boolean canPerformAction(ItemStack stack, ItemAbility ability) {
        return ability == ItemAbilities.FIRESTARTER_LIGHT;
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var stack = context.getItemInHand();
        if (player == null || !player.isAlive() || player.isSpectator() || !stack.is(this))
            return InteractionResult.PASS;
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        if (!CampfireBlock.canLight(state)) return InteractionResult.PASS;
        var lit = state.getToolModifiedState(context, ItemAbilities.FIRESTARTER_LIGHT, level.isClientSide);
        if (lit == null || !lit.is(state.getBlock()) || !CampfireBlock.isLitCampfire(lit))
            return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!level.setBlock(pos, lit, Block.UPDATE_ALL_IMMEDIATE)) return InteractionResult.PASS;
        stack.consume(1, player);
        level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.7F, 1.0F);
        level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(player, lit));
        return InteractionResult.CONSUME;
    }
}
