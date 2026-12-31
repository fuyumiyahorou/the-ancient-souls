package dev.theancientsouls.ecology;

import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A deep-water swimmer that lunges along a fixed heading. */
public final class Tidecoil extends Monster {
    private static final EntityDimensions JUVENILE = EntityDimensions.scalable(1.2F, .9F).withEyeHeight(.65F);
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Tidecoil>> TYPE = TYPES.register("tidecoil", id ->
            EntityType.Builder.<Tidecoil>of(Tidecoil::new, MobCategory.MONSTER)
                    .sized(2.35F, 1.95F).eyeHeight(1.48F).clientTrackingRange(8).build(id.toString()));
    private static final EntityDataAccessor<Byte> PHASE =
            SynchedEntityData.defineId(Tidecoil.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> BABY =
            SynchedEntityData.defineId(Tidecoil.class, EntityDataSerializers.BOOLEAN);
    private static final byte SWIM = 0, SURGE = 2;
    private static final int DASH = 12, REST = 90;
    private static final double SPEED = .74;
    private final MythAge age = new MythAge();
    private int remaining, cooldown, swimTicks, scanTicks, depthRetry;
    private Vec3 heading = Vec3.ZERO;
    private LivingEntity quarry;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 38).add(Attributes.ARMOR, 3)
                .add(Attributes.MOVEMENT_SPEED, .18).add(Attributes.ATTACK_DAMAGE, 6)
                .add(Attributes.FOLLOW_RANGE, 12).add(Attributes.KNOCKBACK_RESISTANCE, .2).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.IN_WATER,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                        !SpawnRefuge.protects(world.getLevel(), pos)
                                && naturalSite(world.getLevel(), pos) && alone(world, pos),
                RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    private Tidecoil(EntityType<? extends Tidecoil> type, Level level) {
        super(type, level);
        xpReward = 13;
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override @Nullable public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
            MobSpawnType reason, @Nullable SpawnGroupData group) {
        var data = super.finalizeSpawn(level, difficulty, reason, group);
        if ((reason == MobSpawnType.NATURAL || reason == MobSpawnType.CHUNK_GENERATION) && random.nextInt(4) == 0)
            setBaby(true);
        return data;
    }

    static boolean naturalSite(ServerLevel level, BlockPos pos) {
        return level.dimension() == Level.OVERWORLD && level.getDifficulty() != Difficulty.PEACEFUL
                && level.getWorldBorder().isWithinBounds(pos) && column(level, pos, level.getSeaLevel())
                && level.getBiome(pos).is(BiomeTags.IS_DEEP_OCEAN);
    }

    static boolean column(ServerLevel level, BlockPos pos, int surface) {
        int depth = surface - pos.getY();
        if (depth < 6 || depth > 32) return false;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var cell = pos.mutable();
        for (int y = pos.getY() - 2; y < surface; y++) {
            cell.setY(y);
            if (!chunk.getBlockState(cell).is(Blocks.WATER) || !chunk.getFluidState(cell).isSource()) return false;
        }
        var box = TYPE.get().getSpawnAABB(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        return chunk.getBlockState(cell.setY(surface)).isAir() && waterSpace(level, box);
    }

    static boolean alone(ServerLevelAccessor world, BlockPos pos) {
        return world.getEntitiesOfClass(Tidecoil.class, new AABB(pos).inflate(32), Tidecoil::isAlive).isEmpty();
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean checkSpawnObstruction(LevelReader world) { return world.isUnobstructed(this); }
    @Override public float getWalkTargetValue(BlockPos pos, LevelReader world) { return 0; }
    @Override public boolean isPushedByFluid(FluidType type) { return false; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }
    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        return isBaby() ? JUVENILE : getType().getDimensions();
    }
    @Override public AABB getBoundingBoxForCulling() {
        return isBaby() ? getBoundingBox().inflate(2.7, 1.1, 2.7) : getBoundingBox().inflate(10, 3, 10);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, SWIM);
        builder.define(BABY, false);
    }

    @Override public boolean isBaby() { return entityData.get(BABY); }

    @Override public void setBaby(boolean baby) {
        if (!age.change(this, BABY, baby)) return;
        float fraction = getHealth() / getMaxHealth();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(baby ? 22 : 38);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(baby ? 3.5 : 6);
        getAttribute(Attributes.ARMOR).setBaseValue(baby ? 1 : 3);
        xpReward = baby ? 7 : 13;
        setHealth(fraction * getMaxHealth());
        disengage();
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BABY.equals(key)) refreshDimensions();
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && isAlive()) age.tick(this, () -> !surging()
                && waterSpace(level(), getType().getDimensions().scale(getScale()).makeBoundingBox(position())));
    }

    public boolean surging() { return isAlive() && entityData.get(PHASE) == SURGE; }

    private boolean water(BlockPos pos) {
        var chunk = level().getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getFluidState(pos).is(FluidTags.WATER);
    }

    // Check the whole body and half a block of water above and below it. The
    // extra depth also keeps a rising head from breaking the surface mid-dash.
    private static boolean waterSpace(Level level, AABB box) {
        if (!level.getWorldBorder().isWithinBounds(box)) return false;
        int x0 = Mth.floor(box.minX + .001), x1 = Mth.floor(box.maxX - .001);
        int z0 = Mth.floor(box.minZ + .001), z1 = Mth.floor(box.maxZ - .001);
        int y0 = Mth.floor(box.minY - .5), y1 = Mth.floor(box.maxY + .499);
        var cell = new BlockPos.MutableBlockPos();
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
            var chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) return false;
            for (int x = Math.max(x0, cx << 4); x <= Math.min(x1, (cx << 4) + 15); x++)
                for (int z = Math.max(z0, cz << 4); z <= Math.min(z1, (cz << 4) + 15); z++)
                    for (int y = y0; y <= y1; y++) {
                        var fluid = chunk.getFluidState(cell.set(x, y, z));
                        if (!fluid.is(FluidTags.WATER) || !fluid.isSource()) return false;
                    }
        }
        return true;
    }

    // Read current cells, including the breathing space above the eyes. Surfacing
    // or boarding a boat breaks pursuit even before the next fluid-state tick.
    private boolean submerged(LivingEntity entity) {
        var feet = entity.blockPosition();
        var eyes = BlockPos.containing(entity.getEyePosition());
        return water(feet) && water(feet.below()) && water(eyes) && water(eyes.above());
    }

    @Override public boolean canAttack(LivingEntity target) {
        return isAlive() && target instanceof Player player && player.level() == level() && player.isAlive()
                && !player.isCreative() && !player.isSpectator() && !player.isPassenger()
                && !SpawnRefuge.protects(this, player.blockPosition())
                && distanceToSqr(player) <= 144 && !isAlliedTo(player) && super.canAttack(player)
                && submerged(player) && waterSpace(level(), getBoundingBox());
    }

    // Vanilla collision and ray queries can inspect neighboring cells at a boundary.
    private boolean loaded(AABB area) {
        var source = level().getChunkSource();
        for (int x = Mth.floor(area.minX) >> 4; x <= Mth.floor(area.maxX) >> 4; x++)
            for (int z = Mth.floor(area.minZ) >> 4; z <= Mth.floor(area.maxZ) >> 4; z++)
                if (source.getChunkNow(x, z) == null) return false;
        return true;
    }

    private boolean visible(LivingEntity target) {
        var start = getEyePosition();
        var end = target.getBoundingBox().getCenter();
        return loaded(new AABB(start, end).inflate(1)) && level().clip(new ClipContext(start, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    private void face(Vec3 direction) {
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
        getLookControl().setLookAt(getEyePosition().add(direction.scale(4)));
    }

    private void disengage() {
        setTarget(null);
        if (quarry != null) {
            cooldown = REST;
            heading = heading.reverse();
            swimTicks = 16;
        }
        quarry = null;
        remaining = 0;
        entityData.set(PHASE, SWIM);
        setDeltaMovement(Vec3.ZERO);
    }

    // The tail and wider shoulders do not deal damage. Keep the original dodge
    // width and put the adult's bite at the front of its collision box.
    private boolean inBiteRange(Entity victim) {
        Vec3 center = getBoundingBox().getCenter();
        if (!isBaby()) center = center.add(heading.scale(.375));
        return AABB.ofSize(center, 1.6, 1.3, 1.6).intersects(victim.getBoundingBox());
    }

    @Override public boolean doHurtTarget(Entity victim) {
        if (!surging() || victim != quarry || victim != getTarget() || !canAttack(quarry)
                || !inBiteRange(victim) || !visible(quarry)) return false;
        // One contact attempt per surge, even against a raised shield or invulnerability frames.
        disengage();
        swing(InteractionHand.MAIN_HAND);
        return super.doHurtTarget(victim);
    }

    private void drift() {
        if (--swimTicks <= 0) {
            double angle = random.nextDouble() * Math.PI * 2;
            heading = new Vec3(Math.cos(angle), random.nextDouble() * .5 - .25, Math.sin(angle)).normalize();
            swimTicks = 35 + random.nextInt(40);
        }
        face(heading);
        setDeltaMovement(getDeltaMovement().lerp(heading.scale(.09), .18));
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel world)) return;
        if (cooldown > 0) cooldown--;
        var target = getTarget();
        if ((quarry != null && quarry != target) || (target != null && (!canAttack(target) || !visible(target)))) {
            disengage();
            return;
        }
        if (!water(blockPosition())) return;
        if (cooldown > 0) {
            if (target != null) setTarget(null);
            drift();
            return;
        }
        if (target == null) {
            if (--scanTicks <= 0) {
                scanTicks = 10;
                double nearest = Double.MAX_VALUE;
                for (var player : world.getEntitiesOfClass(Player.class, getBoundingBox().inflate(12), this::canAttack)) {
                    double d = distanceToSqr(player);
                    if (d < nearest && visible(player)) {
                        target = player;
                        nearest = d;
                    }
                }
                if (target != null) setTarget(target);
            }
            drift();
            return;
        }
        if (quarry == null) {
            heading = target.getBoundingBox().getCenter().subtract(getBoundingBox().getCenter()).normalize();
            face(heading);
            if (distanceToSqr(target) > 64) {
                setDeltaMovement(heading.scale(getAttributeValue(Attributes.MOVEMENT_SPEED)));
                return;
            }
            quarry = target;
            remaining = DASH;
            entityData.set(PHASE, SURGE);
            playSound(SoundEvents.DOLPHIN_SPLASH, .4F, .68F);
        } else face(heading);
        if (inBiteRange(target)) {
            doHurtTarget(target);
        } else if (remaining-- <= 0) {
            disengage();
        } else {
            setDeltaMovement(heading.scale(SPEED));
        }
    }

    private void turnAway(Vec3 blocked) {
        disengage();
        heading = blocked.normalize().reverse();
        swimTicks = 26;
        scanTicks = 26;
    }

    // A receding waterline or an old save may leave part of a swimmer outside
    // the safe volume. Retreat through a clear corridor instead of teleporting.
    private void seekDepth() {
        if (tickCount < depthRetry) return;
        for (var direction : Direction.values()) {
            var delta = Vec3.atLowerCornerOf(direction.getNormal()).scale(1.5);
            var corridor = getBoundingBox().expandTowards(delta).deflate(.001);
            if (!waterSpace(level(), getBoundingBox().move(delta))
                    || !loaded(corridor.inflate(1)) || !level().noCollision(this, corridor)) continue;
            heading = delta.normalize();
            face(heading);
            move(MoverType.SELF, heading.scale(.09));
            return;
        }
        depthRetry = tickCount + 20;
    }

    @Override public void travel(Vec3 input) {
        if (!isControlledByLocalInstance()) {
            super.travel(input);
            return;
        }
        Vec3 step = getDeltaMovement();
        // External motion must not turn the short collision check into a region scan.
        if (!Double.isFinite(step.lengthSqr()) || step.lengthSqr() > 4) {
            disengage();
            return;
        }
        AABB swept = getBoundingBox().expandTowards(step).deflate(.001);
        if (!loaded(swept.inflate(1))) {
            turnAway(step);
            return;
        }
        if (!water(blockPosition())) {
            super.travel(input);
            return;
        }
        if (step.lengthSqr() < 1.0E-8) return;
        if (!waterSpace(level(), swept) || !level().noCollision(this, swept)) {
            turnAway(step);
            if (!waterSpace(level(), getBoundingBox())) seekDepth();
            return;
        }
        move(MoverType.SELF, step);
        setDeltaMovement(step.scale(.86));
    }

    @Override public int getAmbientSoundInterval() { return 320; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && isInWater() && !surging() && cooldown == 0)
            playSound(SoundEvents.ELDER_GUARDIAN_AMBIENT, .23F, isBaby() ? 1.35F : .85F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.ELDER_GUARDIAN_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.ELDER_GUARDIAN_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        age.save(tag);
        tag.putInt("TidecoilRest", quarry == null ? cooldown : REST);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        float health = getHealth();
        age.load(this, tag);
        setHealth(Math.min(health, getMaxHealth()));
        disengage();
        cooldown = Math.clamp(tag.getInt("TidecoilRest"), 0, REST);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
