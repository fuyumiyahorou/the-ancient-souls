package dev.theancientsouls.golden.trade;

import java.util.Optional;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.golden.GoldenSovereign;
import dev.theancientsouls.infernal.command.BoneMarshal;
import dev.theancientsouls.infernal.command.MarshalWyrm;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Use loaded mobs only. No faction reputation, rally spawns or persistent anger. */
public final class Skirmishes {
    private Skirmishes() {}

    static boolean legion(Mob mob) {
        return mob instanceof WitherSkeleton || mob instanceof Blaze;
    }

    static boolean gold(Mob mob) {
        return mob instanceof AbstractPiglin || mob instanceof GoldenSovereign
                || (mob instanceof Hoglin || mob instanceof Zoglin || mob instanceof Wolf) && Affinity.GOLD.matches(mob);
    }

    private static boolean legionLeader(Mob mob) {
        return mob instanceof BoneMarshal || mob instanceof MarshalWyrm;
    }

    private static boolean opposite(Mob first,Mob second) {
        return gold(first) && legion(second) || gold(second) && legion(first);
    }

    public static boolean protectedPair(LivingEntity a,LivingEntity b) {
        if (!(a instanceof Mob first) || !(b instanceof Mob second)) return false;
        if (opposite(first,second)) return !PiglinTrade.combatant(first) || !PiglinTrade.combatant(second);
        return legionLeader(first) && gold(second) || legionLeader(second) && gold(first);
    }

    public static Optional<? extends LivingEntity> choose(AbstractPiglin pig,Optional<? extends LivingEntity> original) {
        if (pig instanceof Piglin normal && PiglinTrade.role(normal).ignoresGold()
                && !pig.getBrain().hasMemoryValue(MemoryModuleType.ANGRY_AT)) {
            var player=PiglinAi.getNearestVisibleTargetablePlayer(pig).filter(p->p.closerThan(pig,12));
            if (player.isPresent()) return player;
        }
        return original.filter(target->!protectedPair(pig,target));
    }

    @SubscribeEvent public static void target(LivingChangeTargetEvent event) {
        if (protectedPair(event.getEntity(),event.getNewAboutToBeSetTarget())) event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void damage(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof LivingEntity attacker && protectedPair(attacker,event.getEntity()))
            event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void impact(ProjectileImpactEvent event) {
        if (event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity victim
                && event.getProjectile().getOwner() instanceof LivingEntity attacker && protectedPair(attacker,victim)) {
            event.getProjectile().discard();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent public static void tick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
        if (mob instanceof Piglin pig) {
            var market=((PiglinMerchant)pig).ancient$market(pig.getPersistentData().contains(PiglinTrade.DATA));
            if (market!=null) market.tick(level);
        }
        if (level.dimension()!=Level.NETHER || (mob.tickCount+mob.getId())%20!=0 || mob.isNoAi()
                || (!gold(mob) && !legion(mob))) return;
        seek(mob);
    }

    static void seek(Mob mob) {
        var target=mob.getTarget();
        if (target!=null && protectedPair(mob,target)) {
            if (mob instanceof AbstractPiglin || mob instanceof Hoglin || mob instanceof Zoglin)
                mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            else mob.setTarget(null);
            target=null;
        }
        if (target!=null || !PiglinTrade.combatant(mob)) return;
        double distance=16*16;
        Mob nearest=null;
        for (var other:mob.level().getEntitiesOfClass(Mob.class,mob.getBoundingBox().inflate(16),e->opposite(mob,e))) {
            double d=mob.distanceToSqr(other);
            if (d<distance && PiglinTrade.combatant(other) && mob.canAttack(other) && mob.hasLineOfSight(other)) {
                nearest=other;
                distance=d;
            }
        }
        if (nearest==null) return;
        if (mob instanceof AbstractPiglin pig) {
            pig.getBrain().setMemoryWithExpiry(MemoryModuleType.NEAREST_VISIBLE_NEMESIS,nearest,30L);
            pig.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET,nearest);
        } else if (mob instanceof Hoglin || mob instanceof Zoglin)
            mob.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET,nearest);
        else mob.setTarget(nearest);
    }
}
