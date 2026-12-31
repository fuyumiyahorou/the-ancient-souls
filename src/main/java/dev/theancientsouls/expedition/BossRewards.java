package dev.theancientsouls.expedition;

import dev.theancientsouls.golden.gear.RoyalGear;
import dev.theancientsouls.infernal.command.MarshalRelics;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;

/** Register once per persistent boss identity during content registration. No separate death listeners. */
public final class BossRewards {
    private BossRewards() {}
    @FunctionalInterface
    public interface Reward {
        void give(Mob defeated,int stageBeforeKill);
    }

    private static final Map<String,Reward> REWARDS=new ConcurrentHashMap<>();
    static {
        register("golden_sovereign",(mob,stage)->RoyalGear.reward(mob));
        register("bone_marshal",MarshalRelics::reward);
        for (var prize:WitherSpoils.Prize.values()) register(prize.origin,(mob,stage)->WitherSpoils.reward(mob));
    }

    public static void register(String id,Reward reward) {
        if (id==null || !id.matches("[a-z0-9_.:/-]{1,128}"))
            throw new IllegalArgumentException("Invalid reward identity "+id);
        if (REWARDS.putIfAbsent(id,Objects.requireNonNull(reward))!=null)
            throw new IllegalStateException("Duplicate reward for "+id);
    }

    /** ThreatLedger has already consumed the hunt, and has evaluated drops cancellation and gamerules. */
    static void dispatch(Mob mob,String id,int stageBeforeKill) {
        if (id==null || !(mob.level() instanceof ServerLevel level) || !mob.isDeadOrDying()
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        var reward=REWARDS.get(id);
        if (reward!=null) reward.give(mob,stageBeforeKill);
    }
}
