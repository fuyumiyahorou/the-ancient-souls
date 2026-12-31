package dev.theancientsouls.realms;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.travel.Travel;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The cool-down belongs to the player. The landing point is restricted to this visit to the End. */
@EventBusSubscriber(modid = MOD_ID)
public final class RealmGearAnchor {
    private record Footing(BlockPos feet, long expires) {}
    private static final Map<ServerPlayer, Footing> LANDINGS = new WeakHashMap<>();
    private static final String READY = "realm_anchor";

    private RealmGearAnchor() {}

    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) LANDINGS.remove(p);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) LANDINGS.remove(p);
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.Clone e) {
        if (e.getOriginal() instanceof ServerPlayer p) LANDINGS.remove(p);
    }

    static void tick(ServerPlayer p) {
        var level = p.serverLevel();
        if (level.dimension() != Level.END || p.isRemoved() || !p.isAlive() || p.isSpectator() || p.isCreative()
                || p.isPassenger() || p.getAbilities().flying || p.isSleeping()) {
            LANDINGS.remove(p);
            return;
        }
        boolean below = p.getY() < level.getMinBuildHeight() - 8;
        if (!below && p.tickCount % 10 != 0) return;
        long now = level.getGameTime();
        var point = LANDINGS.get(p);
        if (point != null && point.expires() <= now) {
            LANDINGS.remove(p);
            point = null;
        }
        if (point == null && (below || !p.onGround())) return;
        var state = PlayerState.permanent(p);
        if (state.getLong(READY) > now || !Accessories.wearsNeck(p, RealmGear.ANCHOR.getId())) {
            LANDINGS.remove(p);
            return;
        }
        if (!below) {
            if (p.onGround() && !p.isInWaterOrBubble() && !p.isInLava() && Travel.clear(level, p.blockPosition()))
                LANDINGS.put(p, new Footing(p.blockPosition().immutable(), now + 1200));
            return;
        }

        // Consume on the first crossing, even if the location became unsafe. Never retry while falling.
        LANDINGS.remove(p);
        var center = point.feet().getBottomCenter();
        double dx = center.x - p.getX(), dz = center.z - p.getZ();
        if (p.isFallFlying() || dx * dx + dz * dz > 64 * 64 || !Travel.clear(level, point.feet())) return;
        state.putLong(READY, now + 2400);
        // Same-level connection teleport. The cross-level overload would add a POST_TELEPORT ticket.
        p.teleportTo(center.x, center.y, center.z);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
        p.hurtMarked = true;
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x, center.y + 1, center.z, 24, .4, .7, .4, .1);
        p.displayClientMessage(Component.translatable("realms." + MOD_ID + ".recalled"), true);
    }
}
