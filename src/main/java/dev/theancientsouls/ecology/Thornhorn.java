package dev.theancientsouls.ecology;

import java.util.EnumSet;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A small, non-breeding herd. Each defender has one straight rush, then breaks contact. */
public final class Thornhorn extends PathfinderMob {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Thornhorn>> TYPE = TYPES.register("thornhorn", id ->
        EntityType.Builder.<Thornhorn>of(Thornhorn::new, MobCategory.CREATURE)
            .sized(1.05F, 1.4F).eyeHeight(1.2F).clientTrackingRange(9).build(id.toString()));
    private static final TagKey<EntityType<?>> PREDATORS = TagKey.create(Registries.ENTITY_TYPE,
        ResourceLocation.fromNamespaceAndPath(MOD_ID, "thornhorn_predators"));
    private static final EntityDataAccessor<Byte> STANCE = SynchedEntityData.defineId(Thornhorn.class, EntityDataSerializers.BYTE);
    private static final byte REST = 0, LOWER = 1, RAM = 2;
    private static final int COOLDOWN = 75;
    private float lowered, previousLowered, extension, previousExtension;
    private int cooldown, defenseTicks, delay, retreatTicks, rushTicks;
    private Vec3 incident = Vec3.ZERO, heading = Vec3.ZERO;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMobAttributes()
            .add(Attributes.MAX_HEALTH, 24).add(Attributes.MOVEMENT_SPEED, .255)
            .add(Attributes.STEP_HEIGHT, 1).add(Attributes.FOLLOW_RANGE, 16)
            .add(Attributes.ATTACK_DAMAGE, 5).add(Attributes.ATTACK_KNOCKBACK, .95)
            .add(Attributes.KNOCKBACK_RESISTANCE, .25).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) -> naturalSite(world, pos),
            RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    private Thornhorn(EntityType<? extends Thornhorn> type, Level level) {
        super(type, level);
        xpReward = 4;
    }

    static boolean naturalSite(ServerLevelAccessor world, BlockPos pos) {
        if (world.getLevel().dimension() != Level.OVERWORLD || !world.getWorldBorder().isWithinBounds(pos)) return false;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        ChunkAccess chunk;
        if (world instanceof WorldGenRegion region) {
            if (x != region.getCenter().x || z != region.getCenter().z) return false;
            chunk = region.getChunk(x, z);
        } else if (world instanceof ServerLevel live) {
            chunk = live.getChunkSource().getChunkNow(x, z);
        } else return false;
        if (chunk == null || chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                pos.getX() & 15, pos.getZ() & 15) + 1 != pos.getY()) return false;
        var ground = chunk.getBlockState(pos.below());
        if (!(ground.is(BlockTags.DIRT) || ground.is(BlockTags.BASE_STONE_OVERWORLD)
                || ground.is(Blocks.GRAVEL) || ground.is(BlockTags.TERRACOTTA) || ground.is(Blocks.RED_SAND))) return false;
        if (!chunk.getFluidState(pos).isEmpty() || !chunk.getFluidState(pos.above()).isEmpty()
                || !chunk.getBlockState(pos).getCollisionShape(world, pos).isEmpty()
                || !chunk.getBlockState(pos.above()).getCollisionShape(world, pos.above()).isEmpty()) return false;
        // During terrain generation the pending herd only exists in the central protochunk.
        if (chunk instanceof ProtoChunk proto) {
            String id = EntityType.getKey(TYPE.get()).toString();
            return proto.getEntities().stream().filter(nbt -> id.equals(nbt.getString("id"))).limit(4).count() < 4;
        }
        return world.getEntitiesOfClass(Thornhorn.class, new AABB(pos).inflate(16, 6, 16), Thornhorn::isAlive).size() < 4;
    }

    @Override public int getMaxSpawnClusterSize() { return 4; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean canPickUpLoot() { return false; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(STANCE, REST);
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide() && cooldown > 0) cooldown--;
        previousLowered = lowered;
        lowered = Mth.approach(lowered, entityData.get(STANCE) == REST ? 0 : 1, .16F);
        previousExtension = extension;
        extension = Mth.approach(extension, ramming() ? 1 : 0, .35F);
    }

    public float ramProgress(float partialTick) { return Mth.lerp(partialTick, previousLowered, lowered); }
    float ramExtension(float partialTick) { return Mth.lerp(partialTick, previousExtension, extension); }
    public boolean ramming() { return entityData.get(STANCE) == RAM; }

    boolean predator(LivingEntity other) {
        return other.getType().is(PREDATORS)
            && (!(other instanceof Wolf wolf) || !wolf.isTame() || wolf.getTarget() == this);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new Goal() {
            { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }
            @Override public boolean canUse() { return defenseTicks > 0 || retreatTicks > 0; }
            @Override public boolean requiresUpdateEveryTick() { return true; }
            @Override public void tick() { defend(); }
            @Override public void stop() { disengage(); }
        });
        goalSelector.addGoal(2, new AvoidEntityGoal<Mob>(this, Mob.class, 10, 1.1, 1.38, this::predator) {
            private int nextCheck;
            @Override public boolean canUse() {
                if (tickCount < nextCheck) return false;
                nextCheck = tickCount + 15 + random.nextInt(10);
                return super.canUse();
            }
        });
        goalSelector.addGoal(3, new Regroup());
        goalSelector.addGoal(4, new WaterAvoidingRandomStrollGoal(this, .78));
        goalSelector.addGoal(5, new RandomLookAroundGoal(this));
    }

    /** Follow an older local neighbour only when the herd has spread out. */
    private final class Regroup extends Goal {
        private Thornhorn leader;
        private int nextCheck;
        Regroup() { setFlags(EnumSet.of(Flag.MOVE)); }
        @Override public boolean canUse() {
            if (tickCount < nextCheck) return false;
            nextCheck = tickCount + 55 + random.nextInt(40);
            leader = null;
            for (var peer : level().getEntitiesOfClass(Thornhorn.class, getBoundingBox().inflate(14, 5, 14),
                    other -> other.getId() < getId() && other.isAlive() && other.getTarget() == null)) {
                if (leader == null || distanceToSqr(peer) < distanceToSqr(leader)) leader = peer;
            }
            return leader != null && distanceToSqr(leader) > 36 && hasLineOfSight(leader);
        }
        @Override public void start() { getNavigation().moveTo(leader, .95); }
        @Override public boolean canContinueToUse() {
            return leader.isAlive() && leader.getTarget() == null && distanceToSqr(leader) > 9
                && distanceToSqr(leader) < 225 && !getNavigation().isDone();
        }
        @Override public void stop() { leader = null; getNavigation().stop(); }
    }

    private boolean threat(LivingEntity attacker) {
        return !(attacker instanceof Thornhorn) && attacker.level() == level() && canAttack(attacker)
            && !(attacker instanceof Player player && (player.isCreative() || player.isSpectator()))
            && !isAlliedTo(attacker) && distanceToSqr(attacker) < 14 * 14;
    }

    private boolean alert(LivingEntity attacker, int stagger) {
        if (!isAlive() || isNoAi() || defenseTicks > 0 || cooldown > 0 || !threat(attacker)
                || !hasLineOfSight(attacker)) return false;
        setTarget(attacker);
        if (getTarget() != attacker) return false;
        incident = position();
        getNavigation().stop();
        defenseTicks = 90;
        delay = stagger;
        return true;
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide() && source.getEntity() instanceof LivingEntity attacker
                && alert(attacker, 0)) {
            int responders = 0;
            for (var peer : level().getEntitiesOfClass(Thornhorn.class, getBoundingBox().inflate(9, 4, 9),
                    other -> other != this && other.isAlive())) {
                if (peer.alert(attacker, 8 + responders * 9) && ++responders == 2) break;
            }
        }
        return hurt;
    }

    void defend() {
        if (retreatTicks > 0) {
            if (--retreatTicks == 0) getNavigation().stop();
            return;
        }
        var target = getTarget();
        if (target == null || --defenseTicks <= 0 || !threat(target) || !hasLineOfSight(target)
                || incident.distanceToSqr(target.position()) > 16 * 16 || isInWater()) {
            disengage();
            return;
        }
        if (getHealth() <= getMaxHealth() * .25F) {
            breakAway(target);
            return;
        }
        if (ramming()) {
            rush(target);
            return;
        }
        getLookControl().setLookAt(target, 35, 20);
        if (delay > 0) {
            delay--;
            return;
        }
        Vec3 gap = target.position().subtract(position());
        if (gap.horizontalDistanceSqr() > 81 || Math.abs(gap.y) > 1.6 || !onGround()) {
            entityData.set(STANCE, REST);
            if (defenseTicks % 10 == 0) getNavigation().moveTo(target, 1.12);
            return;
        }
        getNavigation().stop();
        if (entityData.get(STANCE) != LOWER) {
            entityData.set(STANCE, LOWER);
            delay = 8;
            playSound(SoundEvents.GOAT_PREPARE_RAM, .3F, 1.05F);
            return;
        }
        heading = new Vec3(gap.x, 0, gap.z).normalize();
        rushTicks = 18;
        entityData.set(STANCE, RAM);
        rush(target);
    }

    private void rush(LivingEntity target) {
        float yaw = (float)Math.toDegrees(Math.atan2(-heading.x, heading.z));
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        if (getBoundingBox().inflate(.42, .15, .42).intersects(target.getBoundingBox())
                && target.position().subtract(position()).dot(heading) >= 0) {
            doHurtTarget(target);
            breakAway(target);
            return;
        }
        Vec3 step = heading.scale(.54);
        var foot = BlockPos.containing(position().add(heading.scale(.9)));
        if (rushTicks-- <= 0 || horizontalCollision || !level().hasChunkAt(foot)
                || !level().getFluidState(foot).isEmpty() || !level().noCollision(this, getBoundingBox().move(step))
                || !support(foot.below()) && !support(foot.below(2))) {
            breakAway(target);
            return;
        }
        setDeltaMovement(step.x, getDeltaMovement().y, step.z);
    }

    private boolean support(BlockPos pos) {
        return level().getBlockState(pos).isFaceSturdy(level(), pos, Direction.UP);
    }

    private void breakAway(LivingEntity threat) {
        disengage();
        retreatTicks = 36;
        var back = position().subtract(threat.position()).multiply(1, 0, 1).normalize();
        var exit = position().add(back.scale(5));
        var feet = BlockPos.containing(exit);
        if (level().hasChunkAt(feet) && support(feet.below())
                && getNavigation().moveTo(exit.x, exit.y, exit.z, 1.26)) return;
        var away = DefaultRandomPos.getPosAway(this, 7, 2, threat.position());
        if (away != null && away.distanceToSqr(threat.position()) > distanceToSqr(threat))
            getNavigation().moveTo(away.x, away.y, away.z, 1.26);
    }

    private void disengage() {
        if (defenseTicks > 0 || getTarget() != null) cooldown = COOLDOWN;
        defenseTicks = retreatTicks = delay = rushTicks = 0;
        if (getTarget() != null) setTarget(null);
        getNavigation().stop();
        if (ramming()) setDeltaMovement(getDeltaMovement().multiply(.1, 1, .1));
        entityData.set(STANCE, REST);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("RamCooldown", defenseTicks > 0 ? COOLDOWN : cooldown);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        disengage();
        cooldown = Math.clamp(tag.getInt("RamCooldown"), 0, COOLDOWN);
    }

    @Override protected SoundEvent getAmbientSound() { return SoundEvents.GOAT_AMBIENT; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.GOAT_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.GOAT_DEATH; }
}
