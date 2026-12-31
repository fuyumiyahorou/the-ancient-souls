package dev.theancientsouls.traits;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class PickaxeEvents {
    static final int STEEL_LIMIT = 6, GOLD_LIMIT = 12;

    private PickaxeEvents() {}

    // After prospecting. NeoForge supplies the pre-wear tool, even on its final use.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void harvest(BlockDropsEvent event) {
        if (event.isCanceled() || !(event.getBreaker() instanceof ServerPlayer player)
                || player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                || player.serverLevel() != event.getLevel()) return;
        var tool = event.getTool();
        var state = event.getState();
        if (!state.is(BlockTags.MINEABLE_WITH_PICKAXE) || !tool.canPerformAction(ItemAbilities.PICKAXE_DIG)
                || !tool.isCorrectToolForDrops(state)) return;
        switch (MaterialTraits.toolHead(tool)) {
            case SMELT_PICK -> PickSmelting.smelt(event, player);
            case VEIN_PICK -> VeinMining.mine(event, player, STEEL_LIMIT);
            case VEIN_GOLD_PICK -> VeinMining.mine(event, player, GOLD_LIMIT);
            default -> {}
        }
    }
}
