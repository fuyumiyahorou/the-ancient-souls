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
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

final class VeinMining {
    private VeinMining() {}

    private static final Direction[] FACES = Direction.values();
    private static final Direction[] TRUNK = {Direction.UP, Direction.DOWN};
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
        chain(event, player, limit, false);
    }

    static void fell(BlockDropsEvent event, ServerPlayer player, int limit) {
        chain(event, player, limit, true);
    }

    private static void chain(BlockDropsEvent event, ServerPlayer player, int limit, boolean tree) {
        if (event.isCanceled() || event.getBreaker() != player) return;
        var active = ACTIVE.get();
        if (active != null) {
            if (active.owner == player && event.getPos().equals(active.expected)) active.harvest = event;
            return;
        }
        var level = event.getLevel();
        var origin = event.getPos().immutable();
        var tool = player.getMainHandItem();
        var target = tree ? trunk(event.getState()) : family(event.getState());
        if (target == null || limit < 2 || !usable(player, level, tool) || !event.getTool().is(tool.getItem())
                || MaterialTraits.toolHead(tool) != MaterialTraits.toolHead(event.getTool()) || !cleared(level, origin)) return;
        if (tree && (MaterialTraits.axeEffects(tool).treeLimit() != limit || !canopy(level, origin, target))) return;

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
                for (var direction : tree ? TRUNK : FACES) {
                    var pos = center.relative(direction);
                    if (!seen.add(pos) || !level.isInWorldBounds(pos) || !level.mayInteract(player, pos)) continue;
                    var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                    if (chunk == null) continue;
                    var state = chunk.getBlockState(pos);
                    if (tree ? trunk(state) != target || Ecology.isPlaced(level, pos) : family(state) != target) continue;
                    if (!usable(player, level, tool)) return;
                    // A rear blade can break while the primary blade still works.
                    if (tree && MaterialTraits.axeEffects(tool).treeLimit() != limit) return;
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

    private static Block trunk(BlockState state) {
        if (state.hasBlockEntity() || !state.is(BlockTags.LOGS_THAT_BURN)
                || !state.is(BlockTags.MINEABLE_WITH_AXE) || !state.hasProperty(BlockStateProperties.AXIS)
                || state.getValue(BlockStateProperties.AXIS) != Direction.Axis.Y
                || AxeItem.getAxeStrippingState(state) == null) return null;
        return state.getBlock();
    }

    private static BlockState loaded(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) return Blocks.AIR.defaultBlockState();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    // A vertical cut stays in one column. Never follow a beam or cross into an
    // adjacent tree. Check only the uninterrupted upper trunk and its crown.
    private static boolean canopy(ServerLevel level, BlockPos origin, Block target) {
        var top = origin;
        for (int i = 0; i < 32; i++) {
            var next = top.above();
            if (trunk(loaded(level, next)) != target || Ecology.isPlaced(level, next)) break;
            top = next;
        }
        int leaves = 0;
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                var leaf = loaded(level, top.offset(dx, dy, dz));
                if (leaf.is(BlockTags.LEAVES) && leaf.hasProperty(BlockStateProperties.PERSISTENT)
                        && !leaf.getValue(BlockStateProperties.PERSISTENT) && ++leaves >= 2) return true;
            }
        }
        return false;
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
