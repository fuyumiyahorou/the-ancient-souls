package dev.theancientsouls.golden.trade;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/** The merchant must be the actual entity. Vanilla casts it to Entity on a shift purchase. */
public interface PiglinMerchant extends Merchant {
    PiglinMarket ancient$market(boolean create);

    @Override default void setTradingPlayer(Player player) {
        var market=ancient$market(player!=null);
        if (market!=null) market.customer(player);
    }

    @Override default Player getTradingPlayer() {
        var market=ancient$market(false);
        return market==null?null:market.customer();
    }

    @Override default MerchantOffers getOffers() { return ancient$market(true).offers(); }
    @Override default void overrideOffers(MerchantOffers offers) {
        if (isClientSide()) ancient$market(true).clientOffers(offers);
    }
    @Override default void notifyTrade(MerchantOffer offer) { ancient$market(true).purchase(offer); }
    @Override default void notifyTradeUpdated(ItemStack stack) {
        if (!stack.isEmpty() && !isClientSide()) ((Piglin)this).playSound(getNotifyTradeSound(),.35f,1.1f);
    }
    @Override default int getVillagerXp() { return ancient$market(true).xp(); }
    @Override default void overrideXp(int xp) { ancient$market(true).applyXp(xp); }
    @Override default boolean showProgressBar() { return true; }
    @Override default boolean canRestock() { return true; }
    @Override default SoundEvent getNotifyTradeSound() { return SoundEvents.PIGLIN_ADMIRING_ITEM; }
    @Override default boolean isClientSide() { return ((Piglin)this).level().isClientSide; }
}
