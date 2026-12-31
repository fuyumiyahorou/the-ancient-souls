package dev.theancientsouls.equipment;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Vanilla handles campfires, candles, portals and ordinary fires. TNT checks item identity instead. */
@EventBusSubscriber(modid = Equipment.MOD)
public final class FireStriker extends FlintAndSteelItem {
    FireStriker(Properties properties) {
        super(properties);
    }

    @SubscribeEvent
    public static void preventLegacyPriming(PlayerInteractEvent.RightClickBlock event) {
        // TNT processes the stack before Item.useOn, independently of the event's useItem flag.
        if (event.getItemStack().is(Items.FLINT_AND_STEEL)
                && event.getLevel().getBlockState(event.getPos()).is(Blocks.TNT)) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var stack = context.getItemInHand();
        if (Equipment.broken(stack)) return InteractionResult.FAIL;
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        if (!state.is(Blocks.TNT)) return super.useOn(context);
        var player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        state.onCaughtFire(level, pos, context.getClickedFace(), player);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 11);
        stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(context.getHand()));
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
