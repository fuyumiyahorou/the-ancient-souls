package dev.theancientsouls.materials;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Both hands stay in the player's inventory until a real slot transfer. */
@EventBusSubscriber(modid = dev.theancientsouls.TheAncientSouls.MOD_ID)
public final class AssemblyTableBlock extends Block {
    private static final MapCodec<AssemblyTableBlock> TABLE_CODEC = simpleCodec(AssemblyTableBlock::new);

    public AssemblyTableBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return TABLE_CODEC;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer owner) open(owner, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static void open(ServerPlayer owner, BlockPos pos) {
        if (owner.isSpectator() || !owner.isAlive() || !owner.canInteractWithBlock(pos, 0)) return;
        owner.openMenu(new SimpleMenuProvider((id, inventory, user) -> new AssemblyMenu(id, owner, pos),
                Component.translatable("assembly.the_ancient_souls.title")));
    }

    // Only claim the dedicated gesture. Ordinary rune work and the empty-hand vanilla route remain intact.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void reclaim(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getUseBlock() == TriState.FALSE
                || player.isSpectator() || !GearPolicy.disabled(event.getItemStack())) return;
        var state = event.getLevel().getBlockState(event.getPos());
        if (!(player.isShiftKeyDown() ? state.is(Blocks.GRINDSTONE) : state.is(Materials.ASSEMBLY_TABLE.get()))) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (player instanceof ServerPlayer owner) open(owner, event.getPos());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack head, BlockState state, Level level, BlockPos pos,
                                             Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (player.isSpectator()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        useWithoutItem(state,level,pos,player,hitResult);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
}
