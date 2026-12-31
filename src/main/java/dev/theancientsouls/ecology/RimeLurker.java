package dev.theancientsouls.ecology;

import dev.theancientsouls.expedition.WorldPressure;
import java.util.function.Supplier;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A mountain skink with overlapping ice scales. A broadside hit pries the flank open. */
public final class RimeLurker extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<RimeLurker>> TYPE = TYPES.register("rime_lurker", id ->
            EntityType.Builder.<RimeLurker>of(RimeLurker::new, MobCategory.MONSTER)
                    .sized(1.1F, .81F).eyeHeight(.49F).clientTrackingRange(8).build(id.toString()));
    private static final EntityDataAccessor<Byte> STANCE =
            SynchedEntityData.defineId(RimeLurker.class, EntityDataSerializers.BYTE);
    private int slide, heat, fracture, recovery;
    private Vec3 direction = Vec3.ZERO;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 26).add(Attributes.MOVEMENT_SPEED, .24)
                .add(Attributes.FOLLOW_RANGE, 20).add(Attributes.ATTACK_DAMAGE, 4.5)
                .add(Attributes.KNOCKBACK_RESISTANCE, .2).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                reason == MobSpawnType.NATURAL && world instanceof ServerLevel server
                && checkMonsterSpawnRules(type, world, reason, pos, random)
                && habitat(server, pos, WorldPressure.stage(server)), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    // The biome modifier limits the list to snowy ranges. Keep this local to the loaded spawn site.
    static boolean habitat(ServerLevel level, BlockPos pos, int stage) {
        if (stage < 1 || level.dimension() != Level.OVERWORLD || !level.isLoaded(pos)
                || !level.canSeeSky(pos) || level.isCloseToVillage(pos, 2)) return false;
        var ground = level.getBlockState(pos.below());
        if (!ground.is(BlockTags.BASE_STONE_OVERWORLD) && !ground.is(Blocks.SNOW_BLOCK)
                && !ground.is(BlockTags.ICE) && !level.getBlockState(pos).is(Blocks.SNOW)) return false;
        return level.getEntitiesOfClass(RimeLurker.class, new AABB(pos).inflate(24), RimeLurker::isAlive).isEmpty();
    }

    private RimeLurker(EntityType<? extends RimeLurker> type, Level level) {
        super(type, level);
        xpReward = 7;
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float fallDistance) { return false; }
    @Override public boolean canFreeze() { return false; }
    @Override public int getAmbientSoundInterval() { return 280; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && !sliding() && !retreating() && onGround() && getDeltaMovement().horizontalDistanceSqr() > .001)
            playSound(SoundEvents.CALCITE_STEP, .22F, 1.3F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.GLASS_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.GLASS_BREAK; }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.08, false));
        goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, .8));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(STANCE, (byte)0);
    }

    private void publish() {
        byte flags = (byte)((slide > 0 ? 1 : 0) | (heat > 0 ? 2 : 0) | (fracture > 0 ? 4 : 0));
        if (entityData.get(STANCE) != flags) entityData.set(STANCE, flags);
    }

    public boolean sliding() { return (entityData.get(STANCE) & 1) != 0; }
    public boolean retreating() { return (entityData.get(STANCE) & 2) != 0; }
    public boolean fractured() { return (entityData.get(STANCE) & 4) != 0; }

    public void breakPursuit() {
        if (slide>0) {
            slide=0;
            setDeltaMovement(0,getDeltaMovement().y,0);
            publish();
        }
    }

    private boolean slick() {
        var floor = level().getBlockState(blockPosition().below());
        return floor.is(Blocks.SNOW_BLOCK) || floor.is(BlockTags.ICE) || level().getBlockState(blockPosition()).is(Blocks.SNOW);
    }

    private Vec3 heatSource() {
        var center = blockPosition();
        for (var at : BlockPos.withinManhattan(center, 3, 1, 3)) {
            if (at.distManhattan(center) > 3) break;
            if (!level().isLoaded(at)) continue;
            var state = level().getBlockState(at);
            if (CampfireBlock.isLitCampfire(state) || state.is(BlockTags.FIRE) || state.getFluidState().is(FluidTags.LAVA))
                return at.getCenter();
        }
        return isOnFire() ? (getTarget() != null ? getTarget().position() : position().add(getLookAngle())) : null;
    }

    private boolean safe(Vec3 heading) {
        var at = BlockPos.containing(position().add(heading));
        if (!level().isLoaded(at) || !level().getWorldBorder().isWithinBounds(at)) return false;
        var below = at.below();
        return level().getBlockState(below).isFaceSturdy(level(), below, Direction.UP)
                && level().getFluidState(at).isEmpty();
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        advance();
    }

    void advance() {
        if (recovery > 0) recovery--;
        if (fracture > 0) fracture--;
        if (heat > 0) heat--;
        if (tickCount % 10 == 0 || isOnFire() && heat == 0) {
            var source = heatSource();
            if (source != null) {
                heat = 32;
                slide = 0;
                recovery = 60;
                direction = position().subtract(source).multiply(1,0,1).normalize();
                if (direction.lengthSqr() < .5) direction = Vec3.directionFromRotation(0, yBodyRot).reverse();
            }
        }
        var target = getTarget();
        if (heat == 0 && recovery == 0 && slide == 0 && target instanceof Player player && canAttack(player)
                && onGround() && distanceToSqr(player) >= 9 && distanceToSqr(player) <= 64 && slick()
                && hasLineOfSight(player)) {
            direction = player.position().subtract(position()).multiply(1,0,1).normalize();
            if (direction.lengthSqr() > .5) {
                slide = 12;
                recovery = 88;
                playSound(SoundEvents.SNOW_BREAK, .37F, 1.3F);
            }
        }
        if (slide > 0 || heat > 0) {
            getNavigation().stop();
            setSpeed(0);
            setZza(0);
            if (slide > 0 && (horizontalCollision || !slick() || !safe(direction))) {
                slide = 0;
                setDeltaMovement(0, getDeltaMovement().y, 0);
            } else if (slide > 0 && target instanceof Player player && player.isAlive() && canAttack(player)
                    && distanceToSqr(player) < 2.25 && hasLineOfSight(player)) {
                super.doHurtTarget(player);
                slide = 0;
                setDeltaMovement(0, getDeltaMovement().y, 0);
            } else {
                float yaw = (float)Math.toDegrees(Math.atan2(-direction.x, direction.z));
                setYRot(yaw);
                setYBodyRot(yaw);
                var drift = safe(direction) ? direction.scale(slide > 0 ? .57 : .19) : Vec3.ZERO;
                setDeltaMovement(drift.x, getDeltaMovement().y, drift.z);
                if (slide > 0) slide--;
            }
        }
        publish();
    }

    @Override public boolean doHurtTarget(Entity target) {
        return heat == 0 && slide == 0 && recovery <= 72 && super.doHurtTarget(target);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean flank = false;
        if (source.getEntity() != null && !source.is(DamageTypeTags.BYPASSES_ARMOR) && !fractured() && !retreating()) {
            Vec3 incoming = source.getEntity().position().subtract(position()).multiply(1,0,1).normalize();
            double dot = incoming.dot(Vec3.directionFromRotation(0, yBodyRot));
            flank = incoming.lengthSqr() > .5 && Math.abs(dot) < .5;
            if (!flank) amount *= .55F;
        }
        boolean landed = super.hurt(source, amount);
        if (landed && flank && isAlive() && !level().isClientSide()) {
            fracture = 100;
            slide = 0;
            recovery = Math.max(40, recovery);
            publish();
            playSound(SoundEvents.GLASS_BREAK, .65F, 1.25F);
            ShellFeedback.crack(this,net.minecraft.world.level.block.Blocks.PACKED_ICE);
        }
        return landed;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("RimeSlide", slide);
        tag.putInt("RimeHeat", heat);
        tag.putInt("RimeFracture", fracture);
        tag.putInt("RimeRecovery", recovery);
        tag.putDouble("RimeHeading", Math.atan2(-direction.x, direction.z));
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        heat = Math.clamp(tag.getInt("RimeHeat"), 0, 32);
        slide = heat > 0 ? 0 : Math.clamp(tag.getInt("RimeSlide"), 0, 12);
        fracture = Math.clamp(tag.getInt("RimeFracture"), 0, 100);
        recovery = Math.clamp(tag.getInt("RimeRecovery"), 0, 88);
        double angle = tag.getDouble("RimeHeading");
        direction = Double.isFinite(angle) ? new Vec3(-Math.sin(angle), 0, Math.cos(angle)) : Vec3.ZERO;
        publish();
    }
}
