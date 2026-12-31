package dev.theancientsouls.survival;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.CampfireBlock;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class CampSurvey {
    private static final Map<ServerPlayer,Integer> NEXT=new WeakHashMap<>();

    private CampSurvey() {}

    static Component text(String key,Object... args) {
        return Component.translatable("camp."+MOD_ID+"."+key,args);
    }

    static Component report(ServerPlayer player) {
        var sample=ThermalExposure.sample(player);
        // A skylight can leave the player in direct sun while still keeping the rain out.
        String cover=sample.cover()==ThermalExposure.Cover.OPEN
                && ThermalExposure.interceptsRain(player.level(),player.blockPosition().above())
                ? "transparent" : sample.cover().name().toLowerCase(Locale.ROOT);
        return text("report",text("cover."+cover),
                text("weather."+sample.weather().name().toLowerCase(Locale.ROOT)),
                Math.round(Survival.environment(player,sample)),sample.heat());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void inspect(PlayerInteractEvent.RightClickBlock event) {
        var p=event.getEntity();
        var pos=event.getPos();
        var level=event.getLevel();
        if (event.getHand()!=InteractionHand.MAIN_HAND || !p.isShiftKeyDown() || !p.getMainHandItem().isEmpty()
                || !p.getOffhandItem().isEmpty() || p.isUsingItem() || !p.isAlive() || p.isSpectator() || p.isSleeping()
                || event.getUseBlock()==TriState.FALSE || !p.canInteractWithBlock(pos,0)
                || !CampfireBlock.isLitCampfire(new LoadedTerrain(level).getBlockState(pos))) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide()));
        event.setCanceled(true);
        if (!(p instanceof ServerPlayer player) || !level.mayInteract(p,pos)
                || player.tickCount<NEXT.getOrDefault(player,0)) return;
        NEXT.put(player,player.tickCount+20);
        player.displayClientMessage(report(player),true);
    }
}
