package dev.theancientsouls.travel.orders;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.world.CalendarQuota;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Village offers are derived on demand. Only successful deliveries consume the daily quota. */
@EventBusSubscriber(modid = MOD_ID)
public final class VillageOrders {
    static final String LAST_DAY = "village_order_day";
    private static final CalendarQuota QUOTA = new CalendarQuota(LAST_DAY,"village_order_tick");

    private VillageOrders() {}

    record Order(String category, MerchantOffer offer) {
        Order(String category, Item item, int amount, ItemStack reward) {
            this(category, new MerchantOffer(new ItemCost(item, amount), reward, 1, 0, 0));
        }

        Component description() {
            var cost = offer.getCostA();
            var reward = offer.getResult();
            return text("offer", text(category), cost.getCount(), cost.getHoverName(),
                    reward.getCount(), reward.getHoverName());
        }
    }

    // A local rotation keeps nearby bells consistent without creating or scanning a village registry.
    static List<Order> offers(BlockPos bell, long day) {
        int rotation = Math.floorMod(day + (bell.getX() >> 7) - (bell.getZ() >> 7), 3);
        return List.of(
                new Order("gather", switch (rotation) {
                    case 0 -> Items.WHEAT;
                    case 1 -> Items.SUGAR_CANE;
                    default -> Items.CARROT;
                }, 8, new ItemStack(Items.LEATHER, 2)),
                new Order("cook", switch (rotation) {
                    case 0 -> Items.BREAD;
                    case 1 -> Items.BAKED_POTATO;
                    default -> Items.COOKED_COD;
                }, 3, Trauma.BANDAGE.toStack(2)),
                new Order("hunt", switch (rotation) {
                    case 0 -> Items.ROTTEN_FLESH;
                    case 1 -> Items.BONE;
                    default -> Items.STRING;
                }, rotation == 0 ? 8 : 4, new ItemStack(Items.EMERALD)));
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("orders." + MOD_ID + "." + key, args);
    }

    static boolean completed(ServerPlayer player, long day) {
        return !QUOTA.available(PlayerState.permanent(player),day,player.level().getGameTime());
    }

    public static boolean candidate(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (level.dimension() != Level.OVERWORLD || !level.getBlockState(pos).is(Blocks.BELL) || !level.isVillage(pos))
            return false;
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        if (completed(player, day)) return false;
        var held = player.getMainHandItem();
        return held.is(Items.PAPER) || held.is(Items.STICK) || offers(pos, day).stream().anyMatch(order -> {
            var cost = order.offer().getCostA();
            return held.getCount() >= cost.getCount() && ItemStack.isSameItemSameComponents(held, cost);
        });
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void bell(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        var level = event.getLevel();
        var pos = event.getPos();
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND || !player.isShiftKeyDown()
                || level.dimension() != Level.OVERWORLD || player.isSpectator() || !player.isAlive()
                || player.isRemoved() || player.isUsingItem() || player.isSleeping()
                || player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()
                || event.getUseBlock() == TriState.FALSE || event.getUseItem() == TriState.FALSE
                || !player.canInteractWithBlock(pos, 0) || !level.hasChunkAt(pos)
                || !level.getBlockState(pos).is(Blocks.BELL)) return;
        var held = player.getMainHandItem();
        if (held.isEmpty()) return;
        boolean inspect = held.is(Items.STICK) || held.is(Items.PAPER);
        long day = Math.floorDiv(level.getDayTime(), 24000L);
        var choices = offers(pos, day);
        var selected = choices.stream().filter(o -> held.is(o.offer().getCostA().getItem())).findFirst();
        if (!inspect && selected.isEmpty()) return;

        // Claim the same gesture on both sides so edible or plantable payments don't trigger item use.
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide()));
        event.setCanceled(true);
        if (!(player instanceof ServerPlayer owner) || owner.hasDisconnected()
                || !owner.serverLevel().getServer().isSameThread() || !level.mayInteract(owner, pos)) return;
        if (!owner.serverLevel().isVillage(pos)) {
            owner.displayClientMessage(text("outside"), true);
        } else if (completed(owner, day)) {
            owner.displayClientMessage(text("done"), true);
        } else if (inspect) {
            var message = Component.empty().append(text("title").copy().withStyle(ChatFormatting.GOLD));
            for (var order : choices) message.append("\n").append(order.description());
            owner.sendSystemMessage(message.append("\n").append(text("how")));
        } else {
            owner.displayClientMessage(deliver(owner, day, selected.orElseThrow()), true);
        }
    }

    private static Component deliver(ServerPlayer owner, long day, Order order) {
        var inventory = owner.getInventory();
        var offer = order.offer();
        var cost = offer.getCostA();
        var inHand = owner.getMainHandItem();
        // ItemCost alone allows extra components, including a player's name, lore and custom data.
        if (!ItemStack.isSameItemSameComponents(inHand, cost)) return text("plain");
        var payment = inHand.copy();
        if (!offer.take(payment, ItemStack.EMPTY)) return text("short", cost.getCount(), cost.getHoverName());

        // Never call Inventory.add on a partial delivery. Stage the exact slots, including a
        // newly freed hand, so no reward can spill into the world or vanish in creative mode.
        var next = new ArrayList<>(inventory.items);
        next.set(inventory.selected, payment.isEmpty() ? ItemStack.EMPTY : payment);
        var reward = offer.assemble();
        int left = reward.getCount();
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < Inventory.INVENTORY_SIZE && left > 0; i++) {
                var slot = next.get(i);
                if (pass == 0 ? !ItemStack.isSameItemSameComponents(slot, reward) : !slot.isEmpty()) continue;
                int count = Math.min(left, inventory.getMaxStackSize(reward) - slot.getCount());
                if (count <= 0) continue;
                next.set(i, reward.copyWithCount(slot.getCount() + count));
                left -= count;
            }
        }
        if (left != 0) return text("full");
        QUOTA.record(PlayerState.permanent(owner),day,owner.level().getGameTime());
        for (int i = 0; i < next.size(); i++) {
            if (next.get(i) != inventory.getItem(i)) inventory.setItem(i, next.get(i));
        }
        inventory.setChanged();
        owner.inventoryMenu.broadcastChanges();
        return text("paid", reward.getCount(), reward.getHoverName());
    }
}
