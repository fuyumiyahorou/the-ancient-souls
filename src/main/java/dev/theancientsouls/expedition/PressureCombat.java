package dev.theancientsouls.expedition;

import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.infernal.command.MarshalWyrm;
import dev.theancientsouls.souls.SoulCatchUp;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class PressureCombat {
    private static final ResourceLocation VITALITY = ResourceLocation.fromNamespaceAndPath(MOD_ID, "pressure_health");
    private static final String HOSTILE_SHOT = MOD_ID + ":hostile_shot";
    private static final ThreadLocal<Entity> NON_DESTRUCTIVE = new ThreadLocal<>();

    private PressureCombat() {}

    private static boolean enemy(Entity actor) {
        return actor instanceof Mob && (actor instanceof Enemy || actor.getType().getCategory() == MobCategory.MONSTER);
    }

    public static boolean hostile(Entity source) {
        if (!(source instanceof Projectile shot)) return enemy(source);
        Entity owner = shot.getOwner();
        // A reflected fireball belongs to its new shooter. Keep the original
        // classification when a projectile simply outlives its shooter.
        return owner == null ? shot.getPersistentData().getBoolean(HOSTILE_SHOT) : enemy(owner);
    }

    public static void changedOwner(Projectile shot, Entity owner) {
        if (owner == null || shot.level().isClientSide || !shot.isAddedToLevel()) return;
        if (enemy(owner)) shot.getPersistentData().putBoolean(HOSTILE_SHOT, true);
        else shot.getPersistentData().remove(HOSTILE_SHOT);
    }

    // Quantise the time contribution to avoid rewriting every mob's attributes
    // for each tiny game-time increment. Early progress has a gentler slope.
    private static double growth(ServerLevel level) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) return 0;
        double fraction = Math.floor(Math.clamp(WorldPressure.points(level), 0, 100) * 10) / 1000;
        return fraction * fraction;
    }

    private static void refresh(Mob mob, double bonus) {
        var attribute = mob.getAttribute(Attributes.MAX_HEALTH);
        if (attribute == null || !mob.isAlive()) return;
        var previous = attribute.getModifier(VITALITY);
        if (previous == null ? bonus == 0 : previous.amount() == bonus) return;
        float health = mob.getHealth(), maximum = mob.getMaxHealth();
        // Permanent so that vanilla can restore health above the unmodified
        // cap during NBT loading, before EntityJoinLevelEvent is fired.
        if (bonus == 0) attribute.removeModifier(VITALITY);
        else attribute.addOrReplacePermanentModifier(new AttributeModifier(VITALITY, bonus,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        if (maximum > 0) mob.setHealth((float)((double)health / maximum * mob.getMaxHealth()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var entity = event.getEntity();
        if (enemy(entity)) refresh((Mob) entity, growth(level));
        else if (entity instanceof Projectile shot && enemy(shot.getOwner()))
            shot.getPersistentData().putBoolean(HOSTILE_SHOT, true);
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        var entity = event.getEntity();
        if (entity instanceof Mob mob && (mob.tickCount + mob.getId()) % 100 == 0
                && mob.level() instanceof ServerLevel level && enemy(mob)) refresh(mob, growth(level));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void incoming(LivingIncomingDamageEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        var source = event.getSource();
        boolean attack = hostile(source.getEntity()) || hostile(source.getDirectEntity());
        boolean victim = enemy(event.getEntity());
        if (!attack && !victim) return;
        double bonus = growth(level);
        if (victim) refresh((Mob)event.getEntity(), bonus);
        // A single pre-mitigation multiplier covers attribute-based melee,
        // projectiles and fixed damage (dragon, guardian or warden). Never
        // apply a second modifier to ATTACK_DAMAGE or bypass shield/armour.
        if (attack && bonus > 0 && event.getAmount() > 0) {
            // Only the recipient's pressure surcharge changes. Never lower shared mob
            // health or infer a projectile's origin from the nearest player.
            if (event.getEntity() instanceof ServerPlayer player && source.getEntity() instanceof Mob attacker)
                bonus = personalBonus(player, attacker, bonus);
            event.setAmount((float)(event.getAmount() * (1 + .6 * bonus)));
        }
    }

    static double personalBonus(ServerPlayer player, Mob attacker, double bonus) {
        double relief = SoulCatchUp.relief(player);
        if (relief <= 0 || attacker instanceof MarshalWyrm || attacker.getPersistentData().getBoolean(Elites.ELITE)
                || attacker.getPersistentData().contains(Hunters.HUNTER)
                || ThreatLedger.bossReward(attacker) || BossIdentities.of(attacker) != null) return bonus;
        return bonus * (1 - relief);
    }

    /** Preserve vanilla loot pickup, colour changes and temporary webs in air.
     * The original rule and other mods' event listeners still have the final say. */
    public static boolean nonDestructive(Level level, Entity actor) {
        if (!enemy(actor)) return EventHooks.canEntityGrief(level, actor);
        Entity prior = NON_DESTRUCTIVE.get();
        NON_DESTRUCTIVE.set(actor);
        try {
            return EventHooks.canEntityGrief(level, actor);
        } finally {
            NON_DESTRUCTIVE.set(prior);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void grief(EntityMobGriefingEvent event) {
        if (hostile(event.getEntity()) && NON_DESTRUCTIVE.get() != event.getEntity()) event.setCanGrief(false);
    }

    @SubscribeEvent
    public static void destroy(LivingDestroyBlockEvent event) {
        if (enemy(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void trample(BlockEvent.FarmlandTrampleEvent event) {
        if (enemy(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void detonate(ExplosionEvent.Detonate event) {
        var blast = event.getExplosion();
        if (hostile(blast.getDirectSourceEntity()) || enemy(blast.getIndirectSourceEntity()))
            event.getAffectedBlocks().clear();
    }

    @SubscribeEvent
    public static void impact(ProjectileImpactEvent event) {
        // SmallFireball bypasses the gamerule check if the shooter died in flight.
        if (event.getProjectile() instanceof SmallFireball shot && !shot.level().isClientSide
                && event.getRayTraceResult().getType() == HitResult.Type.BLOCK && hostile(shot)) {
            event.setCanceled(true);
            shot.discard();
        }
    }
}
