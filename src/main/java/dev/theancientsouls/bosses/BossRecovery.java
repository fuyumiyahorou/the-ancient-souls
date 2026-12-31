package dev.theancientsouls.bosses;

import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Tick from the encounter's own target check. Only loaded, uncontested ticks
 * count. Keep the clock with the wounded entity across unloads and restarts. */
@EventBusSubscriber(modid = MOD_ID)
public final class BossRecovery {
    public static final int DELAY = 260;
    public static final float FRACTION = .02f;
    private static final String IDLE = MOD_ID + ":boss_rest";
    private BossRecovery() {}

    public static void interrupt(Mob boss) {
        boss.getPersistentData().remove(IDLE);
    }

    @SubscribeEvent
    public static void damage(LivingDamageEvent.Post event) {
        if (event.getNewDamage() > 0 && event.getEntity() instanceof Mob mob && !mob.level().isClientSide)
            interrupt(mob);
    }

    /** True exactly once on full recovery. A new target or hit starts a fresh grace period. */
    public static boolean rest(Mob boss) {
        if (!boss.isAlive() || boss.level().isClientSide) return false;
        var data = boss.getPersistentData();
        int ticks = data.getInt(IDLE);
        if (ticks < 0 && boss.getHealth() >= boss.getMaxHealth()) return false;
        if (ticks < DELAY - 1) {
            data.putInt(IDLE, Math.max(0, ticks) + 1);
            return false;
        }
        data.putInt(IDLE, DELAY - 20);
        if (boss.getHealth() < boss.getMaxHealth()) boss.heal(boss.getMaxHealth() * FRACTION);
        if (boss.getHealth() < boss.getMaxHealth()) return false;
        data.putInt(IDLE, -1);
        return true;
    }
}
