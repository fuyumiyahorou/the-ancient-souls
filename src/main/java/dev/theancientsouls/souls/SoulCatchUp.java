package dev.theancientsouls.souls;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A personal, one-time allowance. Neither spending nor losing souls replenishes it. */
@EventBusSubscriber(modid = MOD_ID)
public final class SoulCatchUp {
    private static final String LIMIT = "catch_up_limit";
    private static final String PAID = "catch_up_paid";
    private static final String HALF = "catch_up_half";
    private static final int GRACE_TICKS = 2 * 60 * 60 * 20;

    private SoulCatchUp() {}

    private static int played(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var data = PlayerState.permanent(player);
        if (data.contains(LIMIT)) return;
        // Mark even the original settlers. A later stage or a reload cannot grant another allowance.
        data.putInt(LIMIT, 0);
        int stage = WorldPressure.stage(player.serverLevel());
        if (stage <= 0 || played(player) > 0 || PlayerState.souls(player) > 0) return;
        for (String id : Souls.IDS)
            if (PlayerState.skill(player, id) > 1 || PlayerState.perk(player, id) > 0) return;
        int limit = stage * 8 * Rules.server().skillBase();
        data.putInt(LIMIT, limit);
        player.sendSystemMessage(Component.translatable("souls." + MOD_ID + ".catch_up", limit));
    }

    /** Only real orb transfers count. Carry the odd point across stacks, saves and deaths. */
    static int bonus(ServerPlayer player, int collected, int space) {
        if (collected <= 0 || player.isCreative() || player.isSpectator()) return 0;
        var data = PlayerState.permanent(player);
        int limit = data.getInt(LIMIT), paid = Math.max(0, data.getInt(PAID));
        if (paid >= limit) return 0;
        long points = (long)collected + (data.getBoolean(HALF) ? 1 : 0);
        int award = (int)Math.min(points / 2, Math.min(space, limit - paid));
        data.putInt(PAID, paid + award);
        data.putBoolean(HALF, (points & 1) != 0 && paid + award < limit);
        return award;
    }

    /** The personal damage grace ends even if the player deliberately avoids orbs. */
    public static double relief(ServerPlayer player) {
        if (player.isCreative() || player.isSpectator() || player instanceof FakePlayer) return 0;
        var data = PlayerState.permanent(player);
        int limit = data.getInt(LIMIT);
        if (limit <= 0) return 0;
        double used = Math.max(data.getInt(PAID) / (double)limit, played(player) / (double)GRACE_TICKS);
        return .75 * Math.clamp(1 - used, 0, 1);
    }
}
