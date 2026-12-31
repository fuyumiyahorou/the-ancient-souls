package dev.theancientsouls.equipment;

import dev.theancientsouls.souls.SkillEffects;

import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.traits.MaterialTraits;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = Equipment.MOD)
public final class EquipmentEvents {
    private EquipmentEvents() {}

    private static MutableComponent patchText(String key, Object... args) {
        return Component.translatable("patch.the_ancient_souls." + key, args);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void patch(PlayerInteractEvent.RightClickItem event) {
        FieldRepair.patch(event);
    }

    /** Catch air-use before bows, wearable armor and shields activate their default behavior. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void swap(PlayerInteractEvent.RightClickItem event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND
                || !Equipment.canSwap(event.getEntity(), event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive()) return;
        ItemStack spare = player.getOffhandItem();
        ItemStack held = player.getMainHandItem();
        if (held.getCount() != 1 || spare.getCount() > spare.getMaxStackSize()) return;
        // Keep the shot tied to the parts it was loaded with, just as at the assembly table.
        if (net.minecraft.world.item.CrossbowItem.isCharged(held)) {
            player.displayClientMessage(Component.translatable("assembly.the_ancient_souls.loaded"), true);
            return;
        }
        var parts = Equipment.parts(held);
        if (parts.isEmpty() || parts.stream().anyMatch(part -> part.getCount() != 1)) return;
        int index = Equipment.socket(spare);
        if (index >= parts.size()) {
            player.displayClientMessage(Component.translatable("fitting.the_ancient_souls.conflict"),true);
            return;
        }
        // A damaged secondary axe blade can be replaced in the field. The table always
        // lets the player choose both axe blade positions explicitly.
        if (index == 0 && parts.size() == 4 && !Equipment.inactive(parts.getFirst())
                && Equipment.inactive(parts.get(3)) && EquipmentTemplate.forHead(spare) == EquipmentTemplate.AXE
                && EquipmentTemplate.forParts(parts) == EquipmentTemplate.DOUBLE_AXE) index = 3;
        ItemStack previous = parts.set(index, spare.copyWithCount(1));
        ItemStack result = Equipment.withParts(held, parts);
        if (result.isEmpty()) {
            player.displayClientMessage(Component.translatable("fitting.the_ancient_souls.conflict"), true);
            return;
        }
        // Do not drop a unique part on the ground when the offhand remains occupied.
        int destination = spare.getCount() == 1 ? -1 : player.getInventory().getFreeSlot();
        if (spare.getCount() > 1 && destination < 0) {
            player.displayClientMessage(Component.translatable("fitting.the_ancient_souls.full"), true);
            return;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, result);
        if (destination < 0) player.setItemInHand(InteractionHand.OFF_HAND, previous);
        else {
            spare.shrink(1);
            player.getInventory().setItem(destination, previous);
        }
        player.getInventory().setChanged();
        player.displayClientMessage(Component.translatable("fitting.the_ancient_souls.detached", previous.getHoverName()), true);
    }

    @SubscribeEvent public static void breakSpeed(PlayerEvent.BreakSpeed event) {
        Player player = event.getEntity();
        ItemStack tool = player.getMainHandItem();
        if (!Equipment.isEquipment(tool)) return;
        if (Equipment.broken(tool)) event.setCanceled(true);
        else event.setNewSpeed(event.getNewSpeed() * (SkillEffects.mining(Equipment.deficit(player, tool)) / 100f)
              * MaterialTraits.harvestMultiplier(tool, player, event.getState()) * Specialization.mining(tool));
    }

    @SubscribeEvent public static void attack(AttackEntityEvent event) {
        if (Equipment.broken(event.getEntity().getMainHandItem())) event.setCanceled(true);
    }

    private static boolean melee(net.minecraft.world.damagesource.DamageSource source) {
        return source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
            || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO);
    }

    // Include NORMAL-priority flat bonuses. In 1.21.1 a mace smash is also PLAYER_ATTACK.
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void hit(LivingIncomingDamageEvent event) {
        if (!melee(event.getSource())) return;
        if (!(event.getSource().getDirectEntity() instanceof LivingEntity attacker)) return;
        ItemStack stack = Combat.weapon(attacker);
        if (!Equipment.isEquipment(stack)) return;
        if (Equipment.broken(stack)) {
            event.setCanceled(true);
            return;
        }
        if (attacker instanceof Player player) {
            event.setAmount(event.getAmount() * (SkillEffects.damage(Equipment.deficit(player, stack)) / 100f));
        }
    }

    @SubscribeEvent public static void landed(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0 || event.getEntity().level().isClientSide || !melee(event.getSource())) return;
        if (event.getSource().getDirectEntity() instanceof LivingEntity attacker)
            MaterialTraits.onHit(Combat.effectWeapon(attacker), event.getEntity(), attacker);
    }

    /** Read-only component view for frequent trait checks. Changes still go through Equipment.withParts. */
    public static ItemContainerContents installedParts(ItemStack stack) {
        return stack.getOrDefault(Equipment.PARTS.get(), ItemContainerContents.EMPTY);
    }

    @SubscribeEvent public static void fittingTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        MaterialTraits.tooltip(stack, event.getToolTip());
        if (stack.is(Equipment.FIELD_PATCH.get())) {
            event.getToolTip().add(patchText("use", Component.keybind("key.sneak"), Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(patchText("target").withStyle(ChatFormatting.DARK_GRAY));
            var player = event.getEntity();
            if (player != null) {
                var held = player.getMainHandItem();
                var preview = FieldRepair.preview(held, stack);
                if (preview != null) event.getToolTip().add(patchText("next",
                    EquipmentTemplate.partName(held, preview.index()), preview.limit(), preview.max())
                    .withStyle(ChatFormatting.GREEN));
            }
        } else if (FittingWear.detached(stack)) {
            fittingStatus(event, stack);
            if (stack.isDamaged()) {
                event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.fitting_repair",
                    FittingWear.supply(stack).getDescription()).withStyle(ChatFormatting.DARK_GRAY));
            }
        } else if (Equipment.isEquipment(stack)) {
            var parts = Equipment.parts(stack);
            if (parts.isEmpty()) return;
            boolean ready = false;
            for (int i = 1; i < parts.size(); i++) {
                fittingStatus(event,parts.get(i));
                if (Honing.read(parts.get(i)).ready()) ready = true;
            }
            if (ready)
                event.getToolTip().add(Component.translatable("honing.the_ancient_souls.detach").withStyle(ChatFormatting.GREEN));
        }
        if (Equipment.broken(stack) || Equipment.inactive(stack) && (Equipment.isHead(stack) || FittingWear.detached(stack)))
            event.getToolTip().add(patchText("hint").withStyle(ChatFormatting.GRAY));
    }

    private static void fittingStatus(ItemTooltipEvent event, ItemStack part) {
        boolean inactive = Equipment.inactive(part);
        var growth = Honing.read(part);
        Component status = growth.target() == 0 ? Component.translatable("honing.the_ancient_souls.full")
            : Component.translatable("honing.the_ancient_souls.practice", growth.practice(), growth.target());
        event.getToolTip().add(Component.translatable(inactive ? "tooltip.the_ancient_souls.fitting_broken"
            : "tooltip.the_ancient_souls.fitting_wear", part.getHoverName(),
            part.getMaxDamage() - part.getDamageValue(), part.getMaxDamage())
            .withStyle(inactive ? ChatFormatting.RED : ChatFormatting.GRAY)
            .append(Component.translatable("honing.the_ancient_souls.fitting_progress", growth.reinforcement(), status)
                .withStyle(growth.ready() ? ChatFormatting.GREEN : ChatFormatting.AQUA)));
    }

    @SubscribeEvent public static void repair(AnvilUpdateEvent event) {
        RepairSelection.update(event);
    }
}
