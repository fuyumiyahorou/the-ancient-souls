package dev.theancientsouls.world;

import dev.theancientsouls.materials.Materials;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One server-wide, round-robin budget. No generated landmarks, tickets or permanent player data. */
@EventBusSubscriber(modid=MOD_ID)
public final class CaveListening {
    private CaveListening() {}
    private static final int COOLDOWN=200;
    private static final String[] DIRECTIONS={"e","se","s","sw","w","nw","n","ne"};
    private record Search(UUID owner,java.lang.ref.WeakReference<ServerPlayer> session,CaveListeningSurvey survey) {}
    private static final ArrayDeque<Search> QUEUE=new ArrayDeque<>();
    private static final Map<UUID,Long> READY=new HashMap<>();

    private static Component text(String key,Object... args) {
        return Component.translatable("listen."+MOD_ID+"."+key,args);
    }
    private static boolean plain(ItemStack stack) {
        return stack.is(Materials.STONE_BLANK.get()) && stack.isComponentsPatchEmpty();
    }

    @SubscribeEvent
    public static void hint(ItemTooltipEvent event) {
        if (plain(event.getItemStack())) event.getToolTip().add(text("hint").copy().withStyle(ChatFormatting.GRAY));
    }

    static boolean matches(PlayerInteractEvent.RightClickBlock event) {
        Player player=event.getEntity();
        Level level=event.getLevel();
        BlockPos pos=event.getPos();
        if (event.isCanceled() || event.getUseBlock()==TriState.FALSE || event.getUseItem()==TriState.FALSE
                || event.getHand()!=InteractionHand.MAIN_HAND || event.getFace()!=Direction.UP
                || level.dimension()!=Level.OVERWORLD || player instanceof FakePlayer
                || !player.isShiftKeyDown() || !player.isAlive() || player.isRemoved() || player.isSpectator()
                || player.isSleeping() || player.isUsingItem() || player.containerMenu!=player.inventoryMenu
                || !player.containerMenu.getCarried().isEmpty() || !plain(player.getMainHandItem())
                || !player.canInteractWithBlock(pos,0)) return false;
        return surface(level,pos);
    }

    public static boolean surface(Level level,BlockPos pos) {
        if (level.dimension()!=Level.OVERWORLD) return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return false;
        int surface=pos.getY();
        for (int n=0;n<2 && CaveListeningSurvey.cover(chunk.getBlockState(pos));n++) pos=pos.below();
        var state=chunk.getBlockState(pos);
        // The no-leaves map is a server live-world map and need not be sent to clients.
        return CaveListeningSurvey.ground(state) && state.getFluidState().isEmpty()
                && (level.isClientSide || chunk.hasPrimedHeightmap(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES)
                    && chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ())<=surface);
    }

    public static long remaining(ServerPlayer player) {
        return Math.max(0,READY.getOrDefault(player.getUUID(),0L)-player.level().getGameTime());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void listen(PlayerInteractEvent.RightClickBlock event) {
        if (!matches(event)) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        event.setCanceled(true);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        long now=player.level().getGameTime();
        UUID id=player.getUUID();
        if (QUEUE.stream().anyMatch(job->job.owner.equals(id))) return;
        long remaining=remaining(player);
        if (remaining>0) {
            // A held use key repeats the interaction. Leave the preceding result visible.
            if (remaining<=COOLDOWN-80 && remaining%20<4)
                player.displayClientMessage(text("wait",Math.ceilDiv(remaining,20)),true);
            return;
        }
        READY.put(id,now+COOLDOWN);
        QUEUE.addLast(new Search(id,new java.lang.ref.WeakReference<>(player),new CaveListeningSurvey(event.getPos())));
        player.displayClientMessage(text("start"),true);
        player.playNotifySound(SoundEvents.GRAVEL_STEP,SoundSource.PLAYERS,0.55f,0.65f);
    }

    static String direction(int dx,int dz) {
        return DIRECTIONS[(int)Math.round(Math.atan2(dz,dx)*4/Math.PI)&7];
    }

    static Component report(BlockPos origin,BlockPos entrance) {
        if (entrance==null) return text("none");
        int dx=entrance.getX()-origin.getX(),dz=entrance.getZ()-origin.getZ();
        double distance=Math.hypot(dx,dz);
        if (distance<5) return text("near");
        return text("found",text(direction(dx,dz)),10*Math.round(distance/10));
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (QUEUE.isEmpty() && READY.isEmpty()) return;
        var server=event.getServer();
        long now=server.overworld().getGameTime();
        if (now%100==0) READY.values().removeIf(end->end<=now);
        for (int i=0;i<2 && !QUEUE.isEmpty();i++) {
            var job=QUEUE.removeFirst();
            ServerPlayer player=server.getPlayerList().getPlayer(job.owner);
            var scan=job.survey;
            if (player==null || player!=job.session.get() || player.level()!=server.overworld()
                    || !player.isAlive() || player.isRemoved() || player.isSpectator()
                    || player.hasDisconnected() || player.isChangingDimension()) continue;
            if (!scan.origin.closerToCenterThan(player.position(),10)) {
                player.displayClientMessage(text("moved"),true);
            } else if (scan.advance(player.serverLevel())) {
                player.displayClientMessage(report(scan.origin,scan.entrance()),true);
            } else QUEUE.addLast(job);
        }
    }

    static boolean pending(ServerPlayer player) {
        return QUEUE.stream().anyMatch(job->job.session.get()==player);
    }

    @SubscribeEvent public static void leave(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        QUEUE.removeIf(job->job.session.get()==event.getEntity());
    }

    @SubscribeEvent public static void clonePlayer(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event) {
        QUEUE.removeIf(job->job.session.get()==event.getOriginal());
    }

    @SubscribeEvent public static void changedWorld(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        QUEUE.removeIf(job->job.session.get()==event.getEntity());
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        QUEUE.clear();
        READY.clear();
    }
}
