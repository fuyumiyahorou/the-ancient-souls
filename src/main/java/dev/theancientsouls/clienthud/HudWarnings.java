package dev.theancientsouls.clienthud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class HudWarnings {
    private HudWarnings() {}
    private static final Heartbeat pulse=new Heartbeat();
    private static LocalPlayer owner;
    private static ClientLevel world;

    private static void reset() {
        owner=null;
        world=null;
        pulse.reset();
    }

    private static boolean current(Minecraft mc) {
        return owner!=null && owner==mc.player && world==mc.level && owner.level()==world
                && owner.isAlive() && !owner.isRemoved() && !owner.isSpectator() && !owner.isCreative()
                && mc.getConnection()!=null;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) { reset(); }

    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if (owner==null) return;
        var mc=Minecraft.getInstance();
        if (!current(mc) || !pulse.expire(mc.gui.getGuiTicks())) reset();
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void receive(ClientChatReceivedEvent.System e) {
        if (!e.isOverlay() || !(e.getMessage().getContents() instanceof TranslatableContents tr)) return;
        var mc=Minecraft.getInstance();
        if (owner!=null && !current(mc)) reset();
        if (!pulse.accept(tr,mc.gui.getGuiTicks())) return;
        e.setCanceled(true);
        owner=mc.player;
        world=mc.level;
        if (!current(mc)) reset();
    }

    private static boolean nearby(int id) {
        return world.getEntity(id) instanceof Mob mob && mob.isAlive() && owner.distanceToSqr(mob)<=36;
    }

    public static int dangerLevel() {
        var mc=Minecraft.getInstance();
        return current(mc) ? pulse.level(mc.gui.getGuiTicks(),HudWarnings::nearby) : 0;
    }

    /** Offset only the red heart icon, never its count, hit box or surrounding layout. */
    public static int heartOffset(float partial) {
        var mc=Minecraft.getInstance();
        return current(mc) ? pulse.offset(mc.gui.getGuiTicks(),partial,HudWarnings::nearby) : 0;
    }
}
