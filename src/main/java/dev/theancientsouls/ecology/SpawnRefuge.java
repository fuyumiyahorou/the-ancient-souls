package dev.theancientsouls.ecology;

import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.illager.raid.VillageSieges;
import dev.theancientsouls.myth.drakes.ElementalDrake;
import dev.theancientsouls.ecology.water.Predator;
import dev.theancientsouls.ecology.land.LandPredator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import net.minecraft.world.level.Level;

/** Keep the shared arrival area clear without touching beds, other dimensions or existing terrain. */
@EventBusSubscriber(modid=MOD_ID)
public final class SpawnRefuge {
    private static final String WILD_NEST=MOD_ID+":natural_nest";
    private static final String ALERTED=MOD_ID+":refuge_alerted";
    private SpawnRefuge() {}

    // Read the stored position only. The border fallback in getSharedSpawnPos can query
    // terrain, which is not safe from a decorating chunk. The provisional spawn can move
    // during initial terrain selection, so also check actual targets after generation.
    public static boolean excludesDen(Level level, int x, int z) {
        return level.dimension() == Level.OVERWORLD
                && nearDen(level.getLevelData().getSpawnPos(), x, z);
    }

    static boolean nearDen(BlockPos spawn, int x, int z) {
        long dx = (long) x - spawn.getX(), dz = (long) z - spawn.getZ();
        // 24 arrival blocks + 30 elder-drake range + shelf offsets and margin.
        return dx * dx + dz * dz <= 64 * 64;
    }

    public static boolean protects(Level level, BlockPos pos) {
        return level.dimension() == Level.OVERWORLD
                && opening(level.getGameTime()) && inside(level.getLevelData().getSpawnPos(), pos);
    }

    static boolean opening(long ticks) { return ticks >= 0 && ticks < 3L * 24000; }

    // Roost features create residents directly, without finalizeSpawn metadata.
    public static void naturalNest(Mob resident) {
        resident.getPersistentData().putBoolean(WILD_NEST,true);
    }

    private static boolean wild(Mob mob) {
        return mob.getSpawnType()==MobSpawnType.NATURAL || mob.getSpawnType()==MobSpawnType.CHUNK_GENERATION
                || mob.getSpawnType()==null && mob.getPersistentData().getBoolean(WILD_NEST);
    }

    private static boolean guarded(Mob mob) {
        return mob instanceof LandPredator || mob instanceof RockBeast || mob instanceof GnarledTreant || mob instanceof Tidecoil
                || mob instanceof RedcragDrake || mob instanceof Predator predator && predator.shark()
                || mob instanceof ElementalDrake;
    }

    // This is a grace period for initial acquisition, never invulnerability or a leash.
    public static boolean protects(Mob mob, BlockPos pos) {
        return protects(mob.level(),pos) && guarded(mob) && wild(mob)
                && !(mob.getTarget() instanceof Player) && !(mob.getLastHurtByMob() instanceof Player)
                && !mob.getPersistentData().getBoolean(ALERTED)
                && !(mob instanceof RockBeast beast && beast.denChief())
                && !(mob instanceof ElementalDrake drake && drake.elder())
                && !VillageSieges.member(mob) && BossIdentities.of(mob)==null;
    }

    private static boolean tracked(Mob mob) {
        return !mob.level().isClientSide() && mob.level().dimension()==Level.OVERWORLD
                && opening(mob.level().getGameTime()) && guarded(mob) && wild(mob);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void acquired(LivingChangeTargetEvent event) {
        if (event.getEntity() instanceof Mob mob && event.getNewAboutToBeSetTarget() instanceof Player && tracked(mob))
            mob.getPersistentData().putBoolean(ALERTED,true);
    }

    @SubscribeEvent
    public static void struck(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(event.getNewDamage()>0) || !tracked(mob)) return;
        var source=event.getSource().getEntity();
        if (source instanceof Player || source instanceof OwnableEntity pet && pet.getOwner() instanceof Player)
            mob.getPersistentData().putBoolean(ALERTED,true);
    }

    static boolean inside(BlockPos spawn, BlockPos pos) {
        long dx = (long) pos.getX() - spawn.getX(), dz = (long) pos.getZ() - spawn.getZ();
        return Math.abs(pos.getY() - spawn.getY()) <= 24 && dx * dx + dz * dz <= 24 * 24;
    }
}
