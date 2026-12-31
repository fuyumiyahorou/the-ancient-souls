package dev.theancientsouls.bosses;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Combat decisions run at 2 Hz. Guard vanilla target changes and impacts between decisions. */
@EventBusSubscriber(modid = MOD_ID)
public final class GuardianCombat {
    private static final String HOME = MOD_ID + ":guardian_origin";
    private static final String REST = MOD_ID + ":guardian_away";
    private static final String SAMPLE = MOD_ID + ":guardian_sample";
    private static final String RETURN = MOD_ID + ":guardian_return";
    private static final String ACTION = MOD_ID + ":guardian_action";
    private static final int TIMEOUT = 1200;
    private static final int RADIUS = 48;
    private static final int REGROUP_DELAY = 60;
    private static final int PATROL_RADIUS = 12;
    private GuardianCombat() {}

    static void bind(Mob mob, BlockPos ground) {
        mob.getPersistentData().putLong(HOME, ground.asLong());
        mob.getPersistentData().putLong(SAMPLE, mob.level().getGameTime());
        mob.getPersistentData().putInt(ACTION, 40);
    }

    static BlockPos origin(Mob mob) {
        var data = mob.getPersistentData();
        // Existing encounters from 0.1 and 0.2 have the boss marker but no home.
        if (!data.contains(HOME)) bind(mob, mob.blockPosition().below());
        return BlockPos.of(data.getLong(HOME));
    }

    private static boolean inside(BlockPos home, Entity entity) {
        return home.closerToCenterThan(entity.position(), RADIUS);
    }

    private static boolean present(ServerLevel level, BlockPos home, Player player) {
        return player.level() == level && player.isAlive() && !player.isSpectator() && inside(home, player);
    }

    private static boolean occupied(ServerLevel level, Mob mob, BlockPos home) {
        if (mob.getTarget() instanceof Player p && present(level, home, p)) return true;
        for (var player : level.players()) if (present(level, home, player)) return true;
        return false;
    }

    // Only use game time: neither a night skipped in bed nor real time offline counts.
    // Older saves retain their accumulated REST and start measuring gaps on first tick.
    static long expiresAt(ServerLevel level, Mob mob) {
        var data = mob.getPersistentData();
        int previous = Math.clamp(data.getInt(REST), 0, TIMEOUT);
        long now = level.getGameTime();
        long sample = data.contains(SAMPLE, Tag.TAG_LONG) ? Math.min(data.getLong(SAMPLE), now) : now;
        return sample + TIMEOUT - previous;
    }

    static boolean expired(ServerLevel level, Mob mob) {
        return level.getGameTime() >= expiresAt(level, mob);
    }

    private static boolean validTarget(ServerLevel level, Mob mob, Entity target) {
        var home = origin(mob);
        return mob.level() == level && target.level() == level && target.isAlive()
                && inside(home, mob) && inside(home, target);
    }

    // Home coordinates and the active challenge roster belong to the original dimension.
    @SubscribeEvent
    public static void keepAtShrine(EntityTravelToDimensionEvent event) {
        var entity = event.getEntity();
        if (GuardianIdentity.isGuardian(entity) && entity.level() instanceof ServerLevel level
                && !level.dimension().equals(event.getDimension())) event.setCanceled(true);
    }

    // Vanilla melee, retaliation and ranged goals can acquire targets between combat decisions.
    @SubscribeEvent
    public static void changeTarget(LivingChangeTargetEvent event) {
        var target = event.getNewAboutToBeSetTarget();
        if (target != null && event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level
                && GuardianIdentity.isGuardian(mob) && !validTarget(level, mob, target))
            event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void checkRange(EntityTickEvent.Pre event) {
        var entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (entity instanceof SmallFireball shot && shot.getPersistentData().contains(HOME)
                && !inside(BlockPos.of(shot.getPersistentData().getLong(HOME)), shot)) {
            shot.discard();
            event.setCanceled(true);
            return;
        }
        if (!(entity instanceof Mob mob) || !GuardianIdentity.isGuardian(mob) || !mob.isAlive()) return;
        long remaining = expiresAt(level, mob) - level.getGameTime();
        if (remaining <= 0) {
            mob.discard();
            event.setCanceled(true);
            return;
        }
        // Catch arrivals during the last interval, before the next 2 Hz evaluation.
        if (remaining <= 10 && occupied(level, mob, origin(mob))) {
            mob.getPersistentData().remove(REST);
            mob.getPersistentData().putLong(SAMPLE, level.getGameTime());
        }
        if (mob.getTarget() != null && !validTarget(level, mob, mob.getTarget())) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void damage(LivingIncomingDamageEvent event) {
        var victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) return;
        // A reloaded section can receive environmental damage before the guardian's first tick.
        // An expired encounter must retreat without running the normal death and soul rewards.
        var attacker = event.getSource().getEntity();
        if (victim instanceof Mob mob && GuardianIdentity.isGuardian(mob)) {
            if (expired(level, mob)) {
                event.setCanceled(true);
                mob.discard();
                return;
            }
            if (attacker instanceof LivingEntity && !validTarget(level, mob, attacker)) event.setCanceled(true);
        }
        if (attacker instanceof Mob mob && GuardianIdentity.isGuardian(mob)
                && (!validTarget(level, mob, victim) || expired(level, mob)
                    || event.getSource().getDirectEntity() == mob && !clear(level, mob, victim)))
            event.setCanceled(true);
    }

    // Remember the launch site on both vanilla and extra shots, even if the owner later unloads.
    @SubscribeEvent
    public static void launch(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof SmallFireball shot && event.getLevel() instanceof ServerLevel
                && !shot.getPersistentData().contains(HOME)
                && shot.getOwner() instanceof Mob mob && GuardianIdentity.isGuardian(mob))
            shot.getPersistentData().putLong(HOME, origin(mob).asLong());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void impact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof SmallFireball shot) || !(shot.level() instanceof ServerLevel)
                || !shot.getPersistentData().contains(HOME)) return;
        var home = BlockPos.of(shot.getPersistentData().getLong(HOME));
        var hit = event.getRayTraceResult();
        if (!home.closerToCenterThan(hit.getLocation(), RADIUS)
                || hit instanceof EntityHitResult entity && !inside(home, entity.getEntity())
                || hit instanceof BlockHitResult block && !home.closerToCenterThan(
                        block.getBlockPos().relative(block.getDirection()).getCenter(), RADIUS)) {
            shot.discard();
            event.setCanceled(true);
        }
    }

    static boolean advance(ServerLevel level, Mob mob) {
        var home = origin(mob);
        var data = mob.getPersistentData();
        int elapsed = Math.clamp(level.getGameTime() - expiresAt(level, mob) + TIMEOUT, 0, TIMEOUT);
        boolean nearby = occupied(level, mob, home);
        if (elapsed >= TIMEOUT) {
            mob.discard();
            return false;
        }
        data.putLong(SAMPLE, level.getGameTime());
        if (nearby) data.remove(REST);
        else data.putInt(REST, elapsed);

        var target = mob.getTarget();
        if (target != null && !validTarget(level, mob, target)) {
            mob.setTarget(null);
            mob.getNavigation().stop();
            target = null;
        }
        // After a withdrawal a guardian left just inside the boundary can be
        // stranded out of sight of the shrine. Regroup without ending the encounter.
        boolean regroup = !nearby && target == null && elapsed >= REGROUP_DELAY
                && !home.closerToCenterThan(mob.position(), PATROL_RADIUS);
        if (regroup || !inside(home, mob)) {
            returnHome(level, mob, home);
            return true;
        }
        data.remove(RETURN);
        if (target == null || mob.isNoAi() || !mob.canAttack(target)) return true;
        int remaining = Math.max(0, data.getInt(ACTION) - 10);
        if (remaining == 0 && clear(level, mob, target)) {
            boolean wounded = mob.getHealth() * 2 <= mob.getMaxHealth();
            remaining = act(level, mob, target, wounded);
        }
        data.putInt(ACTION, remaining);
        return true;
    }

    private static boolean clear(ServerLevel level, Mob mob, Entity target) {
        var path = new AABB(mob.position(), target.position());
        return level.hasChunksAt(BlockPos.containing(path.minX, path.minY, path.minZ),
                BlockPos.containing(path.maxX, path.maxY, path.maxZ)) && mob.hasLineOfSight(target);
    }

    private static void returnHome(ServerLevel level, Mob mob, BlockPos home) {
        if (mob.getTarget() != null) mob.setTarget(null);
        mob.getNavigation().stop();
        var data = mob.getPersistentData();
        int attempts = Math.min(6, data.getInt(RETURN) + 1);
        data.putInt(RETURN, attempts);
        boolean wing = mob.getType() == EntityType.PHANTOM;
        var spawn = home.above(wing ? 5 : 1);
        var nearVoid = mob.getY() < level.getMinBuildHeight() + 2;
        // Steer back on ordinary knockback. If stranded far above/below the
        // shrine or pinned against a wall, recover only to a safe loaded space.
        if (nearVoid || attempts == 6 || !home.closerToCenterThan(mob.position(), 56)) {
            boolean grounded = !wing && mob.getType() != EntityType.BLAZE;
            for (var candidate : BlockPos.spiralAround(spawn, 3, Direction.EAST, Direction.SOUTH)) {
                if (!level.hasChunkAt(candidate)) continue;
                BlockPos at = candidate;
                // The clicked altar is solid, but a generated tomb binds to
                // the air at foot height above its blue ice floor.
                if (grounded && level.isEmptyBlock(candidate.below())) at = candidate.below();
                var dest = at.getBottomCenter();
                AABB box = mob.getBoundingBox().move(dest.subtract(mob.position()));
                if (!level.hasChunksAt(BlockPos.containing(box.minX - 1, box.minY, box.minZ - 1),
                            BlockPos.containing(box.maxX + 1, box.maxY, box.maxZ + 1))
                        || level.isOutsideBuildHeight(at) || !level.getWorldBorder().isWithinBounds(box)
                        || !level.noCollision(mob, box) || level.containsAnyLiquid(box)
                        || !level.getEntities(mob, box, Entity::isAlive).isEmpty()) continue;
                if (grounded && !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) continue;
                mob.moveTo(dest.x, dest.y, dest.z, mob.getYRot(), mob.getXRot());
                mob.setDeltaMovement(Vec3.ZERO);
                mob.fallDistance = 0;
                data.remove(RETURN);
                return;
            }
        }
        // Do not ask navigation to search through unloaded chunks.
        Vec3 step = spawn.getBottomCenter().subtract(mob.position()).normalize().scale(.55);
        boolean loaded = level.hasChunkAt(BlockPos.containing(mob.position().add(step)));
        if (nearVoid) {
            mob.fallDistance = 0;
            mob.setDeltaMovement(loaded ? step.x : 0, .65, loaded ? step.z : 0);
        } else if (loaded) mob.setDeltaMovement(step);
    }

    private static int act(ServerLevel level, Mob mob, LivingEntity target, boolean wounded) {
        Vec3 delta = target.getEyePosition().subtract(mob.getEyePosition());
        double range = delta.lengthSqr();
        if (mob.getType() == EntityType.STRAY) {
            // A short physical rush. The usual melee goal still has to connect to inflict damage.
            if (!mob.onGround() || range < 9 || range > 81 || Math.abs(delta.y) > 1.5) return 0;
            var vector = delta.multiply(1,0,1).normalize();
            var step = BlockPos.containing(mob.position().add(vector.scale(1.5)));
            if (!level.hasChunkAt(step) || !level.getBlockState(step.below()).isFaceSturdy(level, step.below(), Direction.UP)
                    || !level.getFluidState(step).isEmpty()) return 0;
            mob.setDeltaMovement(vector.scale(wounded ? .96 : .74).add(0,.23,0));
            return wounded ? 40 : 70;
        }
        if (mob.getType() == EntityType.BLAZE) {
            if (range < 16 || range > 26 * 26) return 0;
            var launch = mob.position().add(0, mob.getBbHeight() * .65, 0);
            var aim = target.getBoundingBox().getCenter().subtract(launch).normalize();
            for (int i = -1; i <= 1; i++) {
                if (!wounded && i == 0) continue;
                var shot = new SmallFireball(level, mob, aim.yRot(i * .105f));
                shot.setPos(launch);
                level.addFreshEntity(shot);
            }
            return wounded ? 60 : 100;
        }
        if (mob.getType() == EntityType.PHANTOM && range <= 8 * 8 && range > 1 && mob.getY() > target.getY()) {
            // Push along the wing plane during a low pass. Solid cover blocks this action.
            Vec3 push = delta.multiply(1,0,1).normalize().scale(wounded ? .68 : .42);
            target.push(push.x,.16,push.z);
            target.hurtMarked = true;
            return wounded ? 40 : 70;
        }
        return 0;
    }

    static Vec3 rewardPoint(ServerLevel level, Mob mob) {
        var home = origin(mob);
        // Keep the trophy on the island if the wing boss dies over a chasm.
        if ((mob.getType() == EntityType.PHANTOM || mob.isInLava()) && level.hasChunkAt(home)) {
            // A vanilla altar uses the clicked block. A generated shrine may return air directly above the floor.
            for (var pos : BlockPos.spiralAround(home, 3, Direction.EAST, Direction.SOUTH)) {
                if (!level.hasChunkAt(pos)) continue;
                for (int i = 0; i < 3; ++i) {
                    var floor = pos.below(i);
                    if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) continue;
                    var above = floor.above();
                    if (level.isEmptyBlock(above)) return above.getBottomCenter().add(0,.15,0);
                }
            }
        }
        return mob.position();
    }
}
