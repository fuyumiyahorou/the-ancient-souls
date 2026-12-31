package dev.theancientsouls.traits;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/** Called after tool eligibility and normal loot rolls, including Fortune and prospecting. */
final class PickSmelting {
    private PickSmelting() {}

    static void smelt(BlockDropsEvent event, ServerPlayer player) {
        var level = event.getLevel();
        var state = event.getState();
        var tool = event.getTool();
        if (event.isCanceled() || event.getDrops().isEmpty() || event.getBreaker() != player
                || player.serverLevel() != level || player.isCreative() || player.isSpectator()
                || state.hasBlockEntity() || event.getBlockEntity() != null || tool.isEmpty()) return;
        var silk = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH);
        if (tool.getEnchantmentLevel(silk) > 0) return;

        var blockItem = state.getBlock().asItem();
        boolean log = state.is(BlockTags.LOGS);
        ItemStack oreProduct = null;
        // Insert overflow behind the iterator cursor: never cook a result a second time.
        var drops = event.getDrops().listIterator();
        while (drops.hasNext()) {
            var entity = drops.next();
            var stack = entity.getItem();
            if (stack.isEmpty() || log && !stack.is(blockItem) || !plain(stack)) continue;
            var result = cook(level, stack);
            if (result.isEmpty()) continue;
            // Own drop (including ancient debris), stone -> cobblestone -> stone,
            // or the block's raw ore. Do not cook unrelated bonus loot.
            if (!stack.is(blockItem) && !result.is(blockItem) && !rawOre(state, stack)) {
                if (!state.is(Tags.Blocks.ORES)) continue;
                if (oreProduct == null) oreProduct = cook(level, blockItem.getDefaultInstance());
                if (!ItemStack.isSameItemSameComponents(oreProduct, result)) continue;
            }

            int limit = result.getMaxStackSize();
            long total = (long) stack.getCount() * result.getCount();
            // Avoid unbounded entity creation from malformed counts; leave the original untouched.
            if (limit < 1 || total > (long) Item.ABSOLUTE_MAX_STACK_SIZE * Item.ABSOLUTE_MAX_STACK_SIZE) continue;
            entity.setItem(result.copyWithCount((int) Math.min(total, limit)));
            for (long rest = total - limit; rest > 0; rest -= limit) {
                var extra = entity.copy();
                extra.setItem(result.copyWithCount((int) Math.min(rest, limit)));
                extra.setDeltaMovement(entity.getDeltaMovement());
                extra.setTarget(entity.getTarget());
                var owner = entity.getOwner();
                if (owner != null) extra.setThrower(owner);
                if (entity.hasPickUpDelay()) extra.setDefaultPickUpDelay();
                drops.add(extra);
            }
        }
    }

    private static boolean plain(ItemStack stack) {
        return stack.isComponentsPatchEmpty() && !stack.hasCraftingRemainingItem()
                && !stack.has(DataComponents.CUSTOM_DATA) && !stack.has(DataComponents.BLOCK_ENTITY_DATA)
                && !stack.has(DataComponents.ENTITY_DATA) && !stack.has(DataComponents.BUCKET_ENTITY_DATA)
                && !stack.has(DataComponents.CONTAINER) && !stack.has(DataComponents.CONTAINER_LOOT)
                && !stack.has(DataComponents.BUNDLE_CONTENTS) && !stack.has(DataComponents.CHARGED_PROJECTILES)
                && stack.getCapability(Capabilities.ItemHandler.ITEM) == null
                && stack.getCapability(Capabilities.FluidHandler.ITEM) == null
                && stack.getCapability(Capabilities.EnergyStorage.ITEM) == null;
    }

    /** Also works for untagged ore variants and packs with only a raw-material recipe. */
    private static boolean rawOre(BlockState state, ItemStack stack) {
        var ore = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        var drop = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String raw = drop.getPath();
        if (!raw.startsWith("raw_") || !ore.getNamespace().equals(drop.getNamespace())) return false;
        String normal = raw.substring(4) + "_ore";
        return ore.getPath().equals(normal) || ore.getPath().equals("deepslate_" + normal);
    }

    private static ItemStack cook(ServerLevel level, ItemStack stack) {
        var input = new SingleRecipeInput(stack.copyWithCount(1));
        var holder = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level).orElse(null);
        if (holder == null) return ItemStack.EMPTY;
        var result = holder.value().assemble(input, level.registryAccess());
        return result.isItemEnabled(level.enabledFeatures()) ? result : ItemStack.EMPTY;
    }
}
