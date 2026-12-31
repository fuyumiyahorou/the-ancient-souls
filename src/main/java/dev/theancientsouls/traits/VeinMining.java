package dev.theancientsouls.traits;

import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.ArrayDeque;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

final class VeinMining {
    private VeinMining() {}

    private static final Direction[] FACES = Direction.values();
    private static final ThreadLocal<Chain> ACTIVE = new ThreadLocal<>();

    // destroyBlock can report true even if removal failed. Only expand from a confirmed
    // child harvest, after the entire nested drops event (including cancellation) returns.
    private static final class Chain {
        final ServerPlayer owner;
        BlockPos expected;
        BlockDropsEvent harvest;

        Chain(ServerPlayer owner) { this.owner = owner; }
    }

    static void mine(BlockDropsEvent event, ServerPlayer player, int limit) {
        if (event.isCanceled() || event.getBreaker() != player) return;
        var active = ACTIVE.get();
        if (active != null) {
            if (active.owner == player && event.getPos().equals(active.expected)) active.harvest = event;
            return;
        }
        var level = event.getLevel();
        var origin = event.getPos().immutable();
        var tool = player.getMainHandItem();
        var ore = family(event.getState());
        if (ore == null || limit < 2 || !usable(player, level, tool) || !event.getTool().is(tool.getItem())
                || MaterialTraits.toolHead(tool) != MaterialTraits.toolHead(event.getTool()) || !cleared(level, origin)) return;

        var chain = new Chain(player);
        ACTIVE.set(chain);
        try {
            var queue = new ArrayDeque<BlockPos>();
            var seen = new HashSet<BlockPos>();
            queue.add(origin);
            seen.add(origin);
            int remaining = limit - 1;
            while (!queue.isEmpty()) {
                var center = queue.removeFirst();
                for (var direction : FACES) {
                    var pos = center.relative(direction);
                    if (!seen.add(pos) || !level.isInWorldBounds(pos) || !level.mayInteract(player, pos)) continue;
                    var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                    if (chunk == null) continue;
                    var state = chunk.getBlockState(pos);
                    if (family(state) != ore) continue;
                    if (!usable(player, level, tool)) return;
                    if (!state.canHarvestBlock(level, pos, player) || !(state.getDestroyProgress(player, level, pos) > 0))
                        continue;
                    chain.expected = pos;
                    chain.harvest = null;
                    if (!player.gameMode.destroyBlock(pos)) continue;
                    boolean cleared = cleared(level, pos);
                    if (!cleared && chain.harvest == null) continue;
                    // A suppressed drop still consumed a block and counts against the limit.
                    if (--remaining == 0 || !usable(player, level, tool)) return;
                    if (cleared && chain.harvest != null && !chain.harvest.isCanceled()) queue.addLast(pos);
                }
            }
        } finally {
            ACTIVE.remove();
        }
    }

    private static boolean usable(ServerPlayer player, ServerLevel level, ItemStack tool) {
        return player.level() == level && player.isAlive() && !player.hasDisconnected()
                && !player.isCreative() && !player.isSpectator() && !player.isShiftKeyDown()
                && player.getMainHandItem() == tool && !tool.isEmpty() && !Equipment.broken(tool);
    }

    private static boolean cleared(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var state = chunk.getBlockState(pos);
        return state.isAir() || state == state.getFluidState().createLegacyBlock();
    }

    private static Block family(BlockState state) {
        if (state.hasBlockEntity() || !Ecology.isOre(state) && !state.is(Materials.AETHER_ORE.get())) return null;
        if (state.is(Blocks.DEEPSLATE_COAL_ORE)) return Blocks.COAL_ORE;
        if (state.is(Blocks.DEEPSLATE_IRON_ORE)) return Blocks.IRON_ORE;
        if (state.is(Blocks.DEEPSLATE_COPPER_ORE)) return Blocks.COPPER_ORE;
        if (state.is(Blocks.DEEPSLATE_GOLD_ORE)) return Blocks.GOLD_ORE;
        if (state.is(Blocks.DEEPSLATE_REDSTONE_ORE)) return Blocks.REDSTONE_ORE;
        if (state.is(Blocks.DEEPSLATE_LAPIS_ORE)) return Blocks.LAPIS_ORE;
        if (state.is(Blocks.DEEPSLATE_EMERALD_ORE)) return Blocks.EMERALD_ORE;
        if (state.is(Blocks.DEEPSLATE_DIAMOND_ORE)) return Blocks.DIAMOND_ORE;
        if (state.is(Materials.DEEPSLATE_TIN_ORE.get())) return Materials.TIN_ORE.get();
        if (state.is(Materials.DEEPSLATE_FROST_IRON_ORE.get())) return Materials.FROST_IRON_ORE.get();
        return state.getBlock();
    }
}
