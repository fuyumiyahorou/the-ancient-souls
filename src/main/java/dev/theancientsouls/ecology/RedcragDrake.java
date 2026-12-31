package dev.theancientsouls.ecology;

import java.util.Set;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A territorial predator. Only open surface nests allow an aerial intercept. */
public final class RedcragDrake extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<RedcragDrake>> TYPE = TYPES.register("redcrag_drake", id ->
        EntityType.Builder.<RedcragDrake>of(RedcragDrake::new, MobCategory.MONSTER)
            .sized(3.8F, 3.55F).eyeHeight(2.92F).fireImmune().clientTrackingRange(10).build(id.toString()));
    private static final EntityDimensions YOUNG = EntityDimensions.scalable(2.35F, 1.95F).withEyeHeight(1.52F);
    private static final EntityDataAccessor<Boolean> BABY =
            SynchedEntityData.defineId(RedcragDrake.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DEEP =
            SynchedEntityData.defineId(RedcragDrake.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BREATH =
            SynchedEntityData.defineId(RedcragDrake.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Byte> FLIGHT =
            SynchedEntityData.defineId(RedcragDrake.class, EntityDataSerializers.BYTE);
    private static final byte GROUND = 0, CLIMB = 1, CIRCLE = 2, DIVE = 4, HOME = 5, LAND = 6;
    private static final int ORBIT_TICKS = 60, FLIGHT_COOLDOWN = 140;
    private static final int BURN_TICKS = 15;
    private static final double HALF_ANGLE = Math.toRadians(27);
    private final MythAge age = new MythAge();
    @Nullable private BlockPos home;
    private int biteWait, leapWait, flameWait, breathTicks, pathWait;
    private boolean returning, hunting;
    private Vec3 aim = Vec3.ZERO;
    private int flightWait, phaseTicks, lockedPrey;
    private double bearing;
    private Vec3 strike = Vec3.ZERO;
    @Nullable private Vec3 approachPoint;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 80).add(Attributes.ARMOR, 6)
                .add(Attributes.ATTACK_DAMAGE, 9).add(Attributes.MOVEMENT_SPEED, .24)
                .add(Attributes.FOLLOW_RANGE, 24).add(Attributes.STEP_HEIGHT, 1)
                .add(Attributes.KNOCKBACK_RESISTANCE, .55).build()));
    }

    private RedcragDrake(EntityType<? extends RedcragDrake> type, Level level) {
        super(type, level);
        xpReward = 22;
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BABY, false);
        builder.define(DEEP, false);
        builder.define(BREATH, false);
        builder.define(FLIGHT, GROUND);
    }

    public boolean breathing() { return isAlive() && entityData.get(BREATH); }
    public boolean airborne() { return isAlive() && entityData.get(FLIGHT) != GROUND; }
    public boolean circling() { return isAlive() && entityData.get(FLIGHT) == CIRCLE; }
    public boolean diving() { return isAlive() && entityData.get(FLIGHT) == DIVE; }
    public boolean denWatcher() { return entityData.get(DEEP); }
    public BlockPos nest() { return home == null ? blockPosition() : home; }
    private int territory() { return denWatcher() ? 20 : 16; }
    private int reach() { return (denWatcher() ? 8 : 7) + (isBaby() ? 0 : 2); }
    private double biteReach() { return isBaby() ? 2.65 : 4.25; }
    private double leapReach() { return isBaby() ? 4.5 : 4.95; }
    private double altitude() { return isBaby() ? 5.5 : 7.5; }

    @Override public boolean isBaby() { return entityData.get(BABY); }

    @Override public void setBaby(boolean baby) {
        if (!age.change(this, BABY, baby)) return;
        float fraction = getHealth() / getMaxHealth();
        updateStats();
        setHealth(fraction * getMaxHealth());
        endBreath();
        getNavigation().stop();
        pathWait = 0;
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BABY.equals(key)) refreshDimensions();
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && isAlive()) age.tick(this, () -> !airborne() && onGround());
    }

    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        return isBaby() ? YOUNG : getType().getDimensions();
    }

    public void bindNest(BlockPos nest, boolean deep) {
        if (airborne()) phase(GROUND);
        boolean fresh = home == null && getHealth() == getMaxHealth();
        home = nest.immutable();
        entityData.set(DEEP, deep);
        restrictTo(home, territory());
        setPersistenceRequired();
        updateStats();
        setHealth(fresh ? getMaxHealth() : Math.min(getHealth(), getMaxHealth()));
    }

    private void updateStats() {
        boolean deep = denWatcher();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(isBaby() ? (deep ? 58 : 40) : (deep ? 112 : 80));
        getAttribute(Attributes.ARMOR).setBaseValue(isBaby() ? (deep ? 7 : 4) : (deep ? 10 : 6));
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(isBaby() ? (deep ? 7 : 5) : (deep ? 12 : 9));
        getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(isBaby() ? 20 : 24);
        xpReward = isBaby() ? (deep ? 20 : 14) : (deep ? 32 : 22);
    }

    // The articulated tail and raised wings can be visible before the hitbox enters view.
    @Override public AABB getBoundingBoxForCulling() {
        return isBaby() ? getBoundingBox().inflate(1.95, .75, 1.95)
                : new AABB(getX() - 8, getY() - 5, getZ() - 8, getX() + 8, getY() + 9, getZ() + 8);
    }

    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, 4, true, false, null));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Animal.class, 16, true, false, null));
    }

    private boolean withinNest(Entity entity) {
        int range = territory();
        return entity.position().distanceToSqr(nest().getBottomCenter()) <= range * range;
    }

    @Override public boolean canAttack(LivingEntity target) {
        if (returning || target.level() != level() || level().getDifficulty() == Difficulty.PEACEFUL
                || !withinNest(this) || !withinNest(target) || !loadedTo(target.position())
                || !super.canAttack(target) || isAlliedTo(target)) return false;
        if (target instanceof Player player) return !player.isCreative() && !player.isSpectator()
                && !SpawnRefuge.protects(this, player.blockPosition());
        return target instanceof Animal animal && !animal.hasCustomName() && !animal.isLeashed()
                && !animal.isVehicle() && !animal.isPassenger()
                && !(animal instanceof TamableAnimal tame && tame.isTame())
                && !(animal instanceof AbstractHorse horse && horse.isTamed());
    }

    // All rays and path searches stay in currently resident chunks.
    private boolean loadedTo(Vec3 point) {
        return loadedLine(position(), point);
    }

    private boolean loadedLine(Vec3 from, Vec3 point) {
        var start = BlockPos.containing(from);
        var end = BlockPos.containing(point);
        var source = level().getChunkSource();
        for (int x = Math.min(start.getX(), end.getX()) >> 4; x <= Math.max(start.getX(), end.getX()) >> 4; ++x)
            for (int z = Math.min(start.getZ(), end.getZ()) >> 4; z <= Math.max(start.getZ(), end.getZ()) >> 4; ++z)
                if (!source.hasChunk(x, z)) return false;
        return true;
    }

    private boolean clear(Vec3 point) {
        return clearFrom(getEyePosition(), point);
    }

    private boolean clearFrom(Vec3 from, Vec3 point) {
        return loadedLine(from, point) && level().clip(new ClipContext(from, point,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    // The tall adult can see over two blocks. Its lowered neck must still have a clear path.
    private boolean neckClear(Vec3 point) {
        return clear(point) && (isBaby() || clearFrom(position().add(0, 1.5, 0), point));
    }

    private static Vec3 center(LivingEntity entity) {
        return new Vec3(entity.getX(), entity.getY(.6), entity.getZ());
    }

    @Override public boolean doHurtTarget(Entity victim) {
        return !airborne() && bite(victim);
    }

    private boolean bite(Entity victim) {
        if (biteWait > 0 || breathing() || !(victim instanceof LivingEntity target) || !canAttack(target)
                || distanceToSqr(target) > biteReach() * biteReach() || !neckClear(center(target))) return false;
        biteWait = denWatcher() ? 20 : 25;
        swing(InteractionHand.MAIN_HAND);
        return super.doHurtTarget(target);
    }

    private void endBreath() {
        breathTicks = 0;
        entityData.set(BREATH, false);
    }

    private void guardNest() {
        if (getTarget() != null) setTarget(null);
        if (hunting || breathing()) {
            hunting = false;
            endBreath();
            getNavigation().stop();
            pathWait = 0;
            setDeltaMovement(getDeltaMovement().multiply(.1, 1, .1));
        }
        Vec3 destination = nest().getBottomCenter();
        returning = position().distanceToSqr(destination) > 2.5 * 2.5;
        if (returning) approach(destination, 1.1);
        else getNavigation().stop();
    }

    @Override protected PathNavigation createNavigation(Level world) {
        return new GroundPathNavigation(this, world) {
            @Override protected Path createPath(Set<BlockPos> targets, int margin, boolean above, int accuracy, float range) {
                int radius = (int)(range + margin);
                int x = mob.getBlockX(), z = mob.getBlockZ();
                for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; ++cx)
                    for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; ++cz)
                        if (!level.getChunkSource().hasChunk(cx, cz)) return null;
                return super.createPath(targets, margin, above, accuracy, range);
            }
        };
    }

    private void approach(Vec3 destination, double speed) {
        if (!loadedTo(destination)) {
            getNavigation().stop();
            return;
        }
        if (pathWait == 0) {
            pathWait = 10;
            getNavigation().moveTo(destination.x, destination.y, destination.z, speed);
        }
        // At the edge of simulation distance a full path search may require unloaded neighbours.
        if (getNavigation().isDone() && clear(destination.add(0, 1, 0)))
            getMoveControl().setWantedPosition(destination.x, destination.y, destination.z, speed);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (home == null) bindNest(blockPosition(), false);
        if (biteWait > 0) --biteWait;
        if (leapWait > 0) --leapWait;
        if (flameWait > 0) --flameWait;
        if (pathWait > 0) --pathWait;
        if (airborne()) {
            fly();
            return;
        }
        if (flightWait > 0) --flightWait;
        // The last fraction of a block uses ordinary collision and gravity. Keep the
        // return lock until the feet really touch down, even if a target is nearby.
        if (returning && flightWait > 0 && !onGround() && !isInWater()) return;
        var target = getTarget();
        if (target == null || !canAttack(target) || !neckClear(center(target))) {
            guardNest();
            return;
        }
        hunting = true;
        var gap = target.position().subtract(position());
        double distance = gap.lengthSqr();
        if (breathTicks > 0) {
            breathe();
            return;
        }
        getLookControl().setLookAt(target, 35, 25);
        if (distance <= biteReach() * biteReach()) {
            getNavigation().stop();
            doHurtTarget(target);
        } else if (distance <= leapReach() * leapReach() && leapWait == 0 && onGround() && Math.abs(gap.y) <= 1) {
            getNavigation().stop();
            setDeltaMovement(gap.multiply(1, 0, 1).normalize().scale(.53).add(0, .21, 0));
            leapWait = 45;
        } else if (distance >= leapReach() * leapReach() && distance <= reach() * reach() && flameWait == 0 && !isInWater()) {
            aim = center(target).subtract(getEyePosition()).normalize();
            breathTicks = BURN_TICKS;
            flameWait = denWatcher() ? 75 : 100;
            playSound(SoundEvents.BLAZE_SHOOT, .9f, isBaby() ? 1.1f : .7f);
            getNavigation().stop();
            entityData.set(BREATH, true);
            breathe();
        } else if (distance > reach() * reach() && canLaunch(target)) {
            getNavigation().stop();
            phase(CLIMB);
            fly();
        } else {
            approach(target.position(), 1);
        }
    }

    private void phase(byte next) {
        entityData.set(FLIGHT, next);
        phaseTicks = 0;
        fallDistance = 0;
        setDeltaMovement(Vec3.ZERO);
    }

    private boolean openNest() {
        return !denWatcher() && level().dimension() == Level.OVERWORLD && level().hasChunkAt(nest())
                && level().getHeight(Heightmap.Types.MOTION_BLOCKING, nest().getX(), nest().getZ()) <= nest().getY();
    }

    private boolean canLaunch(LivingEntity target) {
        return flightWait == 0 && onGround() && !isPassenger() && !isInWater()
                && position().distanceToSqr(nest().getBottomCenter()) <= 2.5 * 2.5
                && openNest() && Cragplume.exposed(this) && Cragplume.exposed(target)
                && target.getY() < nest().getY() + altitude() - 1
                && clearAir(flightBox().expandTowards(0, nest().getY() + altitude() - getY(), 0));
    }

    private AABB flightBox() {
        return isBaby() ? getBoundingBox() : getBoundingBox().inflate(.35, 0, .35);
    }

    // Both wing roots and the feet must fit. Test resident chunks before any block or fluid query.
    private boolean clearAir(AABB swept) {
        if (swept.maxY > level().getMaxBuildHeight() || swept.minY < level().getMinBuildHeight()
                || !level().getWorldBorder().isWithinBounds(swept)) return false;
        var chunks = level().getChunkSource();
        for (int x = (int)Math.floor(swept.minX) >> 4; x <= (int)Math.floor(swept.maxX) >> 4; ++x)
            for (int z = (int)Math.floor(swept.minZ) >> 4; z <= (int)Math.floor(swept.maxZ) >> 4; ++z)
                if (!chunks.hasChunk(x, z)) return false;
        return level().noCollision(this, swept) && !level().containsAnyLiquid(swept);
    }

    private void face(Vec3 delta) {
        if (delta.horizontalDistanceSqr() < 1.0E-5) return;
        float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
    }

    private boolean steer(Vec3 destination, double speed) {
        Vec3 delta = destination.subtract(position());
        Vec3 step = delta.lengthSqr() > speed * speed ? delta.normalize().scale(speed) : delta;
        Vec3 next = position().add(step);
        Vec3 base = nest().getBottomCenter();
        double limit = territory() * territory();
        if (returning) limit = Math.max(limit, position().distanceToSqr(base));
        if (next.distanceToSqr(base) > limit) return false;
        if (!clearAir(flightBox().expandTowards(step))) return false;
        face(step);
        setDeltaMovement(step);
        return true;
    }

    private void returnHome() {
        phase(HOME);
        flightWait = FLIGHT_COOLDOWN;
        returning = true;
        hunting = false;
        pathWait = 0;
        setTarget(null);
        lockedPrey = 0;
        strike = Vec3.ZERO;
        approachPoint = null;
    }

    // A player may have built on the original perch while the drake was away. Prefer
    // the nest center, then the nearest supported column with room all the way down.
    private Vec3 landingApproach(Vec3 above) {
        for (var pos : BlockPos.withinManhattan(nest(), 2, 0, 2)) {
            if (pos.distSqr(nest()) > 6 || !level().hasChunkAt(pos)) continue;
            var base = pos.getBottomCenter();
            var column = flightBox().move(base.subtract(position())).expandTowards(0, altitude(), 0);
            if (clearAir(column) && level().getBlockState(pos.below()).isFaceSturdy(level(), pos.below(), Direction.UP))
                return base.add(0, altitude(), 0);
        }
        return above;
    }

    private void fly() {
        ++phaseTicks;
        Vec3 above = nest().getBottomCenter().add(0, altitude(), 0);
        var phase = entityData.get(FLIGHT);
        if (phase == HOME) {
            // Rise clear of the nest walls before traversing. A blocked or unloaded route
            // switches to a local descent, leaving the ordinary ground navigator to walk home.
            if (approachPoint == null && position().distanceToSqr(above) < .09)
                approachPoint = landingApproach(above);
            if (approachPoint != null) above = approachPoint;
            if (position().distanceToSqr(above) < .001 || phaseTicks > 100 || !loadedTo(above)) phase(LAND);
            else if (getY() < above.y - .3 && steer(new Vec3(getX(), above.y, getZ()), .38)) return;
            else if (!steer(above, .38)) phase(LAND);
            return;
        }
        if (phase == LAND) {
            if (phaseTicks > 70 || !steer(position().add(0, -.28, 0), .28)) phase(GROUND);
            return;
        }
        var target = getTarget();
        if (target == null || !target.isAlive() || !canAttack(target) || !openNest()
                || !Cragplume.exposed(target) || !clear(center(target)) || isPassenger()
                || target.getY() >= above.y - 1 || (phase == DIVE && target.getId() != lockedPrey)) {
            returnHome();
            return;
        }
        switch (phase) {
            case CLIMB -> {
                if (position().distanceToSqr(above) < .09) {
                    bearing = Math.atan2(target.getZ() - above.z, target.getX() - above.x);
                    phase(CIRCLE);
                } else if (phaseTicks > 35 || !steer(above, .36)) returnHome();
            }
            case CIRCLE -> {
                if (phaseTicks == ORBIT_TICKS - 12 && level() instanceof ServerLevel world) {
                    playSound(SoundEvents.ENDER_DRAGON_GROWL, 1.2f, isBaby() ? 1.2f : .85f);
                    world.sendParticles(ParticleTypes.FLAME, getX(), getEyeY(), getZ(), 10, .55, .22, .55, .025);
                }
                double angle = bearing + phaseTicks * .08;
                Vec3 waypoint = above.add(3 * Math.cos(angle), .45 * Math.sin(2 * angle), 3 * Math.sin(angle));
                if (!steer(waypoint, .37)) {
                    returnHome();
                } else if (phaseTicks >= ORBIT_TICKS) {
                    // Commit to one victim and one point at the end of the orbit.
                    lockedPrey = target.getId();
                    strike = target.position().add(0, .35, 0);
                    phase(DIVE);
                    face(strike.subtract(position()));
                }
            }
            case DIVE -> {
                double impact = isBaby() ? 1.8 : 3.1;
                if (position().distanceToSqr(strike) <= impact * impact) {
                    if (target.position().distanceToSqr(strike) <= 1.5 * 1.5) bite(target);
                    returnHome();
                } else if (phaseTicks > 35 || !steer(strike, .83)) returnHome();
            }
        }
    }

    @Override public void travel(Vec3 input) {
        if (airborne() && isEffectiveAi()) {
            fallDistance = 0;
            move(MoverType.SELF, getDeltaMovement());
            fallDistance = 0;
        } else super.travel(input);
    }

    private Vec3 mouth() {
        if (isBaby()) return getEyePosition().add(aim.scale(2.18)).add(0, -.20, 0);
        // The extended adult jaw turns with the head. Its pitch is limited by the neck.
        Vec3 forward = aim.multiply(1, 0, 1).normalize();
        double height = 1.75 + .6 * Math.clamp(aim.y / .32, -1, 1);
        return position().add(forward.scale(4.5)).add(0, height, 0);
    }

    private void breathe() {
        if (isInWater() || !(level() instanceof ServerLevel world)) {
            endBreath();
            return;
        }
        // Lock the cone on the first hit. A sidestep during the open-jaw animation avoids the next pulse.
        float yaw = (float)Math.toDegrees(Math.atan2(-aim.x, aim.z));
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
        Vec3 end = getEyePosition().add(aim.scale(reach()));
        getLookControl().setLookAt(end.x, end.y, end.z, 90, 45);
        Vec3 mouth = mouth();
        if (!neckClear(mouth)) {
            endBreath();
            return;
        }
        if (breathTicks == BURN_TICKS || breathTicks == BURN_TICKS - 10) {
            var damage = new DamageSource(damageSources().inFire().typeHolder(), this);
            for (var victim : world.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(reach()), this::canAttack)) {
                var point = center(victim);
                var delta = point.subtract(getEyePosition());
                if (distanceToSqr(victim) <= reach() * reach() && delta.normalize().dot(aim) >= Math.cos(HALF_ANGLE)
                        && point.subtract(mouth).dot(aim) >= 0 && neckClear(point)
                        && clearFrom(mouth, point) && !victim.fireImmune()) {
                    victim.hurt(damage, (denWatcher() ? 7 : 5) - (isBaby() ? 2 : 0));
                }
            }
        }
        if (breathTicks % 3 == 0) {
            // The jaw extends past the hitbox. The first flames meet at the mouth,
            // then fan out towards the same angles used for the server-side attack.
            world.sendParticles(ParticleTypes.FLAME, mouth.x, mouth.y, mouth.z, 3, .06, .06, .06, .01);
            for (int i = -1; i <= 1; i++) {
                Vec3 edge = getEyePosition().add(aim.yRot((float)(i * HALF_ANGLE * .8)).scale(reach()));
                for (int segment=1; segment<=4; segment++) {
                    var point = mouth.lerp(edge, segment * .25);
                    if (!clearFrom(mouth, point)) break;
                    world.sendParticles(ParticleTypes.FLAME, point.x, point.y, point.z, 2, .11, .14, .11, .01);
                }
            }
        }
        if (--breathTicks == 0) endBreath();
    }

    @Override public int getAmbientSoundInterval() { return 240; }
    @Override protected SoundEvent getAmbientSound() {
        return getTarget() == null && !airborne() && !breathing() ? SoundEvents.RAVAGER_AMBIENT : null;
    }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.RAVAGER_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.RAVAGER_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        age.save(tag);
        tag.putLong("DrakeNest", nest().asLong());
        tag.putBoolean("DeepDen", denWatcher());
        tag.putBoolean("Returning", returning);
        tag.putInt("BiteCooldown", biteWait);
        tag.putInt("LeapCooldown", leapWait);
        tag.putInt("FlameCooldown", flameWait);
        tag.putBoolean("DrakeAirborne", airborne());
        tag.putBoolean("DrakeLanding", entityData.get(FLIGHT) == LAND);
        tag.putInt("FlightCooldown", flightWait);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        float health = getHealth();
        age.load(this, tag);
        bindNest(tag.contains("DrakeNest", Tag.TAG_LONG) ? BlockPos.of(tag.getLong("DrakeNest")) : blockPosition(),
                tag.getBoolean("DeepDen"));
        // Age and den depth both change the cap. Restore the saved points once after both transitions.
        setHealth(Math.min(health, getMaxHealth()));
        returning = tag.getBoolean("Returning");
        biteWait = Math.clamp(tag.getInt("BiteCooldown"), 0, 25);
        leapWait = Math.clamp(tag.getInt("LeapCooldown"), 0, 45);
        flameWait = Math.clamp(tag.getInt("FlameCooldown"), 0, 100);
        flightWait = Math.clamp(tag.getInt("FlightCooldown"), 0, FLIGHT_COOLDOWN);
        // There is no live aim target after reload. Keep the cooldown, never replay the attack.
        endBreath();
        if (!denWatcher() && tag.getBoolean("DrakeAirborne")) {
            returnHome();
            if (tag.getBoolean("DrakeLanding")) phase(LAND);
        }
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
