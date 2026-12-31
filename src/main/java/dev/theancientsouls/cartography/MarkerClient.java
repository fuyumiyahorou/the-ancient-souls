package dev.theancientsouls.cartography;

import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class MarkerClient {
    private MarkerClient() {}
    private static LocalPlayer owner;
    private static ClientLevel level;
    private static BlockPos site;
    private static ClientPacketListener listener;
    private static MarkerInbox inbox;
    // Never reset on respawn: the same listener and entity ID may receive old pages.
    private static int sequence;
    private static long ticks;

    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MapMarkers.install(new MapMarkers.Bridge(
                MarkerClient::receive,MarkerClient::request,MarkerClient::visible)));
    }

    private static void clear() {
        inbox=null;
        owner=null;
        level=null;
        site=null;
        listener=null;
    }

    private static boolean current(Minecraft mc) {
        return inbox != null && owner == mc.player && level == mc.level && owner.level() == level
                && mc.getConnection() == listener && mc.getCameraEntity() == owner
                && owner.isAlive() && !owner.isRemoved() && !owner.isSpectator()
                && (site==null || AbyssSite.same(site,owner.blockPosition()));
    }

    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }
    @SubscribeEvent public static void replaced(ClientPlayerNetworkEvent.Clone event) { clear(); }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        ticks++;
        if (inbox == null) return;
        if (!current(Minecraft.getInstance())) clear();
        else inbox.tick(ticks);
    }

    private static void refresh(boolean opening) {
        var mc=Minecraft.getInstance();
        if (!current(mc)) {
            clear();
            if (mc.player == null || mc.level == null || mc.player.level() != mc.level
                    || mc.getConnection() == null || mc.getCameraEntity() != mc.player
                    || !mc.player.isAlive() || mc.player.isRemoved() || mc.player.isSpectator()) return;
            owner=mc.player;
            level=mc.level;
            site=level.dimension()==AbyssGates.ABYSS ? owner.blockPosition() : null;
            listener=mc.getConnection();
            inbox=new MarkerInbox();
        }
        if (inbox.due(ticks,opening)) {
            inbox.begin(level.dimension().location(),++sequence,ticks);
            MapMarkers.query(sequence);
        }
    }

    private static void receive(MapMarkers.Page page, IPayloadContext ctx) {
        if (current(Minecraft.getInstance()) && ctx.player() == owner && ctx.listener() == listener)
            inbox.accept(page,ticks);
    }

    private static void request() { refresh(true); }

    private static MarkerIndex visible() {
        refresh(false);
        return inbox == null ? MarkerIndex.EMPTY : inbox.snapshot();
    }
}
