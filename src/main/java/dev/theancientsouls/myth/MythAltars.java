package dev.theancientsouls.myth;

import dev.theancientsouls.myth.drakes.ElderSites;
import dev.theancientsouls.myth.east.EasternTerritory;
import dev.theancientsouls.myth.west.sites.WesternLedger;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Uses server-side site records, never a player-built imitation of an altar. */
@EventBusSubscriber(modid=MOD_ID)
public final class MythAltars {
    public static final int COOLDOWN=24000;
    private MythAltars() {}

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer
                || event.isCanceled() || event.getHand()!=InteractionHand.MAIN_HAND || !p.isShiftKeyDown()
                || !p.getMainHandItem().is(Items.AMETHYST_SHARD) || event.getFace()!=Direction.UP
                || !p.isAlive() || p.isRemoved() || p.isSpectator() || p.isUsingItem() || p.isSleeping()) return;
        var level=p.serverLevel();
        var pos=event.getPos();
        if (!level.getServer().isSameThread() || !level.hasChunkAt(pos) || !p.canInteractWithBlock(pos,0)
                || !level.mayInteract(p,pos) || !level.getBlockState(pos).isFaceSturdy(level,pos,Direction.UP)) return;
        if (level.dimension()==Level.OVERWORLD || level.dimension()==Level.NETHER)
            WesternLedger.challenge(event,p);
        if (level.dimension()!=Level.OVERWORLD || event.isCanceled()) return;
        EasternTerritory.challenge(event,p);
        if (!event.isCanceled()) ElderSites.challenge(event,p);
    }

    public static void attempt(PlayerInteractEvent.RightClickBlock event,ServerPlayer p,BlockPos floor,
                               long ready,BooleanSupplier spawn) {
        var pos=event.getPos();
        if (pos.getY()!=floor.getY() || Math.abs(pos.getX()-floor.getX())>1
                || Math.abs(pos.getZ()-floor.getZ())>1) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        var payment=p.getMainHandItem();
        long now=p.serverLevel().getGameTime();
        String message;
        if (ready<0) message="busy";
        else if (now<ready) message="wait";
        else if (p.serverLevel().getDifficulty()==Difficulty.PEACEFUL || !spawn.getAsBoolean()) message="blocked";
        else {
            if (!p.isCreative()) payment.shrink(1);
            message="started";
        }
        String key="rematch."+MOD_ID+"."+message;
        p.displayClientMessage(message.equals("wait") ? Component.translatable(key,Math.ceilDiv(ready-now,20))
                : Component.translatable(key),true);
    }
}
