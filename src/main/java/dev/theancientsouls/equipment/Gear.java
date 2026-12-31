package dev.theancientsouls.equipment;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;

final class Gear extends Item {
    final String kind;

    Gear(String kind) {
        super(new Properties().durability(2).setNoRepair());
        this.kind = kind;
    }

    @Override public boolean canPerformAction(ItemStack stack, ItemAbility action) {
        if (Equipment.broken(stack)) return false;
        return switch (kind) {
            case "sword" -> action == ItemAbilities.SHIELD_BLOCK ? hasGuard(stack)
                    : ItemAbilities.DEFAULT_SWORD_ACTIONS.contains(action);
            case "spear", "dagger" -> action == ItemAbilities.SWORD_DIG;
            case "axe" -> action == ItemAbilities.AXE_DIG || action == ItemAbilities.AXE_STRIP
                    && stack.getCount() == 1 && !Equipment.parts(stack).isEmpty();
            default -> action == ItemAbilities.PICKAXE_DIG;
        };
    }

    private static boolean hasGuard(ItemStack stack) {
        var parts = stack.get(Equipment.PARTS.get());
        if (parts == null || parts.getSlots() != 4) return false;
        var guard = parts.getStackInSlot(3);
        return Equipment.isGuard(guard) && !Equipment.inactive(guard);
    }

    @Override public UseAnim getUseAnimation(ItemStack stack) {
        return canPerformAction(stack, ItemAbilities.SHIELD_BLOCK) ? UseAnim.BLOCK : UseAnim.NONE;
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) {
        return canPerformAction(stack, ItemAbilities.SHIELD_BLOCK) ? 72000 : 0;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND || !player.getOffhandItem().isEmpty()
                || !canPerformAction(stack, ItemAbilities.SHIELD_BLOCK)) return InteractionResultHolder.pass(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        // A broken guard remains installed. isBlocking() already returns false before the next tick.
        if (!canPerformAction(stack, ItemAbilities.SHIELD_BLOCK) || !user.getOffhandItem().isEmpty())
            user.stopUsingItem();
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var stack = context.getItemInHand();
        if (player == null || !stack.is(this) || !canPerformAction(stack, ItemAbilities.AXE_STRIP))
            return InteractionResult.PASS;

        // A usable shield takes priority unless sneaking. Two assembled axes get one attempt.
        if (context.getHand() == InteractionHand.MAIN_HAND) {
            var off = player.getOffhandItem();
            if (!player.isSecondaryUseActive() && off.canPerformAction(ItemAbilities.SHIELD_BLOCK)
                    && !Equipment.broken(off) && !GearPolicy.disabled(off)) return InteractionResult.PASS;
        } else if (player.getMainHandItem().is(this) && player.getMainHandItem().canPerformAction(ItemAbilities.AXE_STRIP)) {
            return InteractionResult.PASS;
        }

        var level = context.getLevel();
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        var stripped = state.getToolModifiedState(context, ItemAbilities.AXE_STRIP, level.isClientSide);
        if (stripped == null || stripped == state) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer)
            CriteriaTriggers.ITEM_USED_ON_BLOCK.trigger(serverPlayer, pos, stack);
        if (!level.setBlock(pos, stripped, Block.UPDATE_ALL_IMMEDIATE)) return InteractionResult.PASS;
        level.playSound(null, pos, SoundEvents.AXE_STRIP, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(player, stripped));
        stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(context.getHand()));
        return InteractionResult.CONSUME;
    }

    @Override public Component getName(ItemStack stack) {
        if (kind.equals("sword") && dev.theancientsouls.curse.retinue.Retinue.blade(stack))
            return Component.translatable("assembly.the_ancient_souls.sepulchral_sword");
        var parts = stack.get(Equipment.PARTS.get());
        if (kind.equals("axe") && parts != null && parts.getSlots()==3
                && PartGrades.key(parts.getStackInSlot(0)).equals("royal"))
            return Component.translatable("assembly.the_ancient_souls.royal_axe");
        if (kind.equals("axe") && parts != null && parts.getSlots()==3
                && PartGrades.key(parts.getStackInSlot(0)).equals("regal"))
            return Component.translatable("assembly.the_ancient_souls.regal_axe");
        if (kind.equals("axe") && parts != null && parts.getSlots() == 4)
            return Component.translatable("assembly.the_ancient_souls.template.double_axe");
        return super.getName(stack);
    }

    @Override public boolean canGrindstoneRepair(ItemStack stack) { return false; }
    @Override public boolean isEnchantable(ItemStack stack) { return false; }
    @Override public boolean isBookEnchantable(ItemStack stack, ItemStack book) { return false; }
    @Override public void setDamage(ItemStack stack, int damage) {
        // Direct damage and mending must also update the raw parts read by passive traits.
        int previous = stack.getDamageValue();
        super.setDamage(stack, damage);
        if (previous == stack.getDamageValue()) return;
        var stored = stack.get(Equipment.PARTS.get());
        if (stored == null || stored.getSlots() == 0 ||
                stored.getStackInSlot(0).getDamageValue() == stack.getDamageValue()) return;
        var parts = Equipment.parts(stack);
        if (!parts.isEmpty()) {
            stack.set(Equipment.PARTS.get(), net.minecraft.world.item.component.ItemContainerContents.fromItems(parts));
        }
    }
    @Override public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        return !Equipment.broken(stack);
    }

    @Override public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        stack.hurtAndBreak(kind.equals("axe") || kind.equals("pickaxe") ? 2 : 1, attacker, EquipmentSlot.MAINHAND);
    }

    // Vanilla destroys a stack at max damage. A reserved final point represents a disabled assembly.
    @Override public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, T entity, Consumer<Item> onBroken) {
        if (amount <= 0 || Equipment.broken(stack) || entity != null && entity.hasInfiniteMaterials()) return 0;
        var parts = Equipment.parts(stack);
        if (parts.isEmpty()) return 0;
        ItemStack head = parts.getFirst();
        if (entity instanceof net.minecraft.server.level.ServerPlayer player) Honing.practice(head, player);
        if (entity != null && entity.level() instanceof ServerLevel level) {
            amount = EnchantmentHelper.processDurabilityChange(level, stack, amount);
        }
        int protection = FittingWear.wear(parts, amount,
            entity != null && entity.level() instanceof ServerLevel level ? level : null, entity);
        if (entity != null && entity.level() instanceof ServerLevel) {
            if (protection > 0 && entity.getRandom().nextInt(100) < protection) amount = 0;
            int chance = Honing.read(head).preservationPercent();
            if (chance > 0 && entity.getRandom().nextInt(100) < chance) amount = 0;
        }
        // Mending can change the parent between uses. Start from the actual effective wear.
        head.setDamageValue((int)Math.min(head.getMaxDamage(), (long)stack.getDamageValue() + amount));
        ItemStack next = Equipment.afterWear(stack, parts);
        if (next.isEmpty()) return 0;
        stack.applyComponents(next.getComponentsPatch());
        // Losing the last active rune can restore the default empty component (absent from the patch).
        stack.set(DataComponents.ENCHANTMENTS, next.getEnchantments());
        if (Equipment.broken(next)) {
            if (entity instanceof net.minecraft.server.level.ServerPlayer player)
                dev.theancientsouls.combat.Combat.broken(player);
            stack.remove(DataComponents.ATTRIBUTE_MODIFIERS);
            stack.remove(DataComponents.TOOL);
        }
        return 0;
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        var parts = Equipment.parts(stack);
        if (parts.isEmpty()) return;
        tooltip.add(Component.translatable("tooltip.the_ancient_souls.gear_level", Equipment.level(stack)).withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.the_ancient_souls.parts", parts.getFirst().getHoverName(),
            parts.get(1).getHoverName(), parts.get(2).getHoverName()).withStyle(ChatFormatting.GRAY));
        if (parts.get(1).getItem() instanceof WeaponGrip && !Equipment.broken(stack))
            tooltip.add(Component.translatable("tooltip.the_ancient_souls.grip_weight",
                    Equipment.gripWeight(stack)).withStyle(ChatFormatting.GRAY));
        if (parts.size() == 4) {
            var role = EquipmentTemplate.forParts(parts).role(kind.equals("sword") ? 2 : 1);
            tooltip.add(Component.translatable("assembly.the_ancient_souls.extra",role,
                    parts.get(3).getHoverName()).withStyle(ChatFormatting.GRAY));
        }
        if (Equipment.inactive(parts.getFirst()))
            tooltip.add(Component.translatable("tooltip.the_ancient_souls.gear_broken").withStyle(ChatFormatting.RED));
        if (Equipment.brokenGrip(stack, stack.get(Equipment.PARTS.get())))
            tooltip.add(Component.translatable(Equipment.isSpear(stack) || Equipment.isDagger(stack)
                    ? "tooltip.the_ancient_souls.haft_broken" : "tooltip.the_ancient_souls.grip_broken",
                FittingWear.supply(parts.get(1)).getDescription()).withStyle(ChatFormatting.RED));
        if (!Equipment.broken(stack))
            tooltip.add(Component.translatable("tooltip.the_ancient_souls.gear_swap", Component.keybind("key.sneak"), Component.keybind("key.use")).withStyle(ChatFormatting.DARK_GRAY));
        if (canPerformAction(stack, ItemAbilities.SHIELD_BLOCK))
            tooltip.add(Component.translatable("tooltip.the_ancient_souls.guard_block", Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
    }
}
