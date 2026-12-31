package dev.theancientsouls.myth.mount;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class FlightInput {
    private static int previous=-1,vehicle=-1,sent;

    private FlightInput() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre e) {
        var player=Minecraft.getInstance().player;
        if (player==null || !(player.getVehicle() instanceof FlightMount)) {
            previous=vehicle=-1;
            return;
        }
        active(player);
    }

    /** Also sampled at the actual use/attack decision. Release and the next attack are ordered
     * on the same connection even when key-up and the click share a client tick. */
    public static boolean active(LocalPlayer player) {
        if (!(player.getVehicle() instanceof FlightMount mount) || !mount.pilot(player)) return false;
        var mc=Minecraft.getInstance();
        var o=mc.options;
        int mask=mc.screen!=null || mc.getOverlay()!=null ? 0 :
                (o.keyUp.isDown()?1:0) | (o.keyDown.isDown()?2:0) |
                (o.keyLeft.isDown()?4:0) | (o.keyRight.isDown()?8:0) |
                (o.keyJump.isDown()?16:0) | (o.keySprint.isDown()?32:0);
        if (vehicle!=mount.getId() || previous!=mask || player.tickCount-sent>=6) {
            vehicle=mount.getId();
            previous=mask;
            sent=player.tickCount;
            mount.controls(player,mask);
            PacketDistributor.sendToServer(new FlightMounts.Input(vehicle,mask));
        }
        return mask!=0;
    }
}
