package dev.theancientsouls.survival;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.gameevent.GameEvent;

/** A continuous, server-timed use of one empty flask. No item or fluid is reserved on start. */
final class RainFill {
    static final int TICKS=160;
    private static final Map<ServerPlayer,RainFill> ACTIVE=new WeakHashMap<>();
    private final InteractionHand hand;
    private final ItemStack flask;
    private final ResourceKey<Level> dimension;
    private int ticks;
    private int lastTick;

    private RainFill(ServerPlayer p,InteractionHand hand,ItemStack stack) {
        this.hand=hand;
        flask=stack;
        dimension=p.level().dimension();
        lastTick=p.tickCount-1;
    }

    private static boolean ready(Player p) {
        return p.getXRot()<=-45 && p.isAlive() && !p.isSpectator() && !p.isSleeping()
                && !p.isRemoved() && p.containerMenu==p.inventoryMenu
                && ThermalExposure.precipitation(p.level(),p.blockPosition())==Biome.Precipitation.RAIN;
    }

    static InteractionResultHolder<ItemStack> start(Player p,InteractionHand hand,ItemStack stack) {
        if (!ready(p)) return InteractionResultHolder.pass(stack);
        var result=ItemUtils.startUsingInstantly(p.level(),p,hand);
        if (p instanceof ServerPlayer player && p.isUsingItem() && p.getUseItem()==stack) {
            ACTIVE.put(player,new RainFill(player,hand,stack));
            p.displayClientMessage(CampSurvey.text("collect",0,TICKS/20),true);
        }
        return result;
    }

    private boolean current(ServerPlayer p,ItemStack stack) {
        return stack==flask && !stack.isEmpty() && p.getUsedItemHand()==hand && p.getItemInHand(hand)==stack
                && p.level().dimension()==dimension && !p.hasDisconnected() && !p.isChangingDimension() && ready(p);
    }

    static void tick(ServerPlayer p,ItemStack stack) {
        var action=ACTIVE.get(p);
        if (action==null || !action.current(p,stack)) {
            ACTIVE.remove(p);
            p.stopUsingItem();
            p.displayClientMessage(CampSurvey.text("cancel"),true);
            return;
        }
        if (action.lastTick==p.tickCount) return;
        action.lastTick=p.tickCount;
        if (++action.ticks%20==0 && action.ticks<TICKS)
            p.displayClientMessage(CampSurvey.text("collect",action.ticks/20,TICKS/20),true);
    }

    static void stop(ServerPlayer p) {
        if (ACTIVE.remove(p)!=null) p.displayClientMessage(CampSurvey.text("cancel"),true);
    }

    static ItemStack finish(ServerPlayer p,ItemStack stack,ItemStack result) {
        var action=ACTIVE.remove(p);
        if (action==null || action.ticks<TICKS || p.getUseItemRemainingTicks()>0 || !action.current(p,stack)) return stack;
        p.level().playSound(null,p.blockPosition(),SoundEvents.BOTTLE_FILL,SoundSource.PLAYERS,1,1);
        p.gameEvent(GameEvent.FLUID_PICKUP);
        // Rain completes water collection. Only finishing the drink earns CLEAN.
        dev.theancientsouls.guide.Milestone.WATER.mark(p);
        p.displayClientMessage(CampSurvey.text("collected"),true);
        return ItemUtils.createFilledResult(stack,p,result);
    }
}
