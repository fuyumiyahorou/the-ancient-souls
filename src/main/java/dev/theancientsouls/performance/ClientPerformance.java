package dev.theancientsouls.performance;

import dev.theancientsouls.TheAncientSouls;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Wall-clock frame intervals include the frame limiter and stalls between frames. */
@EventBusSubscriber(modid = TheAncientSouls.MOD_ID, value = Dist.CLIENT)
public final class ClientPerformance {
    private static final long[] INTERVALS = new long[240];
    private static int next;
    private static long previous;

    private ClientPerformance() {}

    public static Timings snapshot() { return Timings.from(INTERVALS); }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            previous = 0;
            return;
        }
        long now = System.nanoTime();
        if (previous != 0) {
            INTERVALS[next] = now - previous;
            next = (next + 1) % INTERVALS.length;
        }
        previous = now;
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        previous = 0;
        next = 0;
        Arrays.fill(INTERVALS, 0);
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tasframes").executes(ctx -> {
            var player = Minecraft.getInstance().player;
            if (player == null) return 0;
            Timings frames = snapshot();
            player.sendSystemMessage(frames.describe("frames"));
            player.sendSystemMessage(Performance.heap());
            player.sendSystemMessage(Performance.loaded());
            return frames.count();
        }));
    }
}
