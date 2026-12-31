package dev.theancientsouls.balance;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = MOD_ID,value = Dist.CLIENT)
public final class ClientBalance {
    private ClientBalance() {}
    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        Balance.disconnect();
        dev.theancientsouls.workshop.Workshop.disconnect();
    }
}
