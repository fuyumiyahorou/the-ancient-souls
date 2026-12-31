package dev.theancientsouls.trauma;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The panel can use supplies outside the hotbar. Release and close both interrupt its hold. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class BandageInput {
    private static boolean pressed;
    private static int serial;
    private static int started;
    private static CareRequest hold;

    public static boolean pressed() { return pressed; }

    /** Estimate the elapsed hold, never display completion before the owner's state arrives. */
    public static int percent(int part) {
        var player = Minecraft.getInstance().player;
        if (player == null || hold == null || hold.part() != part) return -1;
        int elapsed = Math.max(0, player.tickCount - started);
        return Math.min(99, elapsed * 100 / BandageCharge.TICKS);
    }

    static void end(int id) {
        if (hold != null && hold.serial() == id) hold = null;
    }

    private BandageInput() {}

    static void begin(CareRequest request) {
        if (pressed) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        pressed = true;
        started = player.tickCount;
        if (++serial == 0) serial++;
        hold = new CareRequest(request.part(), request.slot(), request.supply(), request.life(), request.revision(), serial);
        PacketDistributor.sendToServer(hold);
    }

    public static void cancel() {
        if (!pressed) return;
        pressed = false;
        if (hold != null && Minecraft.getInstance().getConnection() != null)
            PacketDistributor.sendToServer(new CareRequest(-1, -1, 0, 0, 0, hold.serial()));
        hold = null;
    }

    @SubscribeEvent(receiveCanceled = true)
    public static void mouse(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getButton() == 0) cancel();
    }

    @SubscribeEvent(receiveCanceled = true)
    public static void key(ScreenEvent.KeyReleased.Pre event) {
        if (net.minecraft.client.gui.navigation.CommonInputs.selected(event.getKeyCode())) cancel();
    }

    @SubscribeEvent
    public static void close(ScreenEvent.Closing event) { cancel(); }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        pressed = false;
        hold = null;
        serial = 0;
    }
}
