package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only final point awards count. Orb pickup precedes Mending and level changes can accompany the same award. */
@EventBusSubscriber(modid = MOD_ID)
public final class ExperienceSouls {
    private static final String HALF = "xp_half_soul";
    private static final Map<ServerPlayer, List<PlayerXpEvent.XpChange>> PENDING = new IdentityHashMap<>();

    private ExperienceSouls() {}

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void points(PlayerXpEvent.XpChange event) {
        // A later handler at the same priority can change or cancel the award.
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer))
            PENDING.computeIfAbsent(player, ignored -> new ArrayList<>()).add(event);
    }

    static void settle(ServerPlayer player, ServerPlayer recipient) {
        var awards = PENDING.remove(player);
        if (awards == null) return;
        var data = PlayerState.permanent(recipient);
        long points = data.getBoolean(HALF) ? 1 : 0;
        for (var award : awards)
            if (!award.isCanceled() && award.getAmount() > 0) points += award.getAmount();
        if (points >= 2) PlayerState.addSouls(recipient, (int)Math.min(Integer.MAX_VALUE, points / 2));
        if ((points & 1) != 0) data.putBoolean(HALF, true);
        else data.remove(HALF);
    }

    @SubscribeEvent
    public static void finish(ServerTickEvent.Post event) {
        if (!PENDING.isEmpty()) for (var player : List.copyOf(PENDING.keySet())) settle(player, player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) settle(p, p);
    }

    @SubscribeEvent
    public static void clone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer old && event.getEntity() instanceof ServerPlayer next)
            settle(old, next);
    }
}
