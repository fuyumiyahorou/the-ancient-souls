package dev.theancientsouls.ecology;

import java.util.Set;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.SmoothSwimmingMoveControl;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.AmphibiousPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class Siltjaw extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Siltjaw>> TYPE = TYPES.register("siltjaw", id ->
        EntityType.Builder.<Siltjaw>of(Siltjaw::new, MobCategory.MONSTER)
            .sized(1.18F, .63F).eyeHeight(.52F).clientTrackingRange(8).build(id.toString()));
    private static final int COOLDOWN = 80;
    private int cooldown;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 26).add(Attributes.MOVEMENT_SPEED, .24)
            .add(Attributes.FOLLOW_RANGE, 7).add(Attributes.ATTACK_DAMAGE, 5)
            .add(Attributes.STEP_HEIGHT, 1).add(Attributes.KNOCKBACK_RESISTANCE, .2).build()));
        // Vanilla IN_WATER requires a second block of water underneath the mob.
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.NO_RESTRICTIONS,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                naturalSite(world.getLevel(), pos) && alone(world, pos), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    private static boolean mudOrSand(BlockState state) {
        return state.is(BlockTags.SAND) || state.is(Blocks.MUD) || state.is(Blocks.CLAY)
            || state.is(Blocks.COARSE_DIRT);
    }

    static boolean naturalSite(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var center = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (center == null || !center.getBlockState(pos).is(Blocks.WATER)
                || !center.getFluidState(pos).isSource() || !mudOrSand(center.getBlockState(pos.below()))
                || !center.getBlockState(pos.above()).isAir() || !level.canSeeSky(pos.above())) return false;
        // Require an open stretch of water up to a nearby exposed bank. Do not probe unloaded chunks.
        for (var dir : Direction.Plane.HORIZONTAL) {
            for (int step = 1; step <= 3; step++) {
                var bank = pos.relative(dir, step);
                var chunk = level.getChunkSource().getChunkNow(bank.getX() >> 4, bank.getZ() >> 4);
                if (chunk == null) break;
                var state = chunk.getBlockState(bank);
                if (state.is(Blocks.WATER)) continue;
                if (step > 1 && (mudOrSand(state) || state.is(BlockTags.DIRT))
                        && chunk.getBlockState(bank.above()).isAir()) return true;
                break;
            }
        }
        return false;
    }

    static boolean alone(ServerLevelAccessor level, BlockPos pos) {
        return level.getEntitiesOfClass(Siltjaw.class, new AABB(pos).inflate(24), Siltjaw::isAlive).isEmpty();
    }

    private Siltjaw(EntityType<? extends Siltjaw> type, Level level) {
        super(type, level);
        xpReward = 8;
        setPathfindingMalus(PathType.WATER, 0);
        moveControl = new SmoothSwimmingMoveControl(this, 35, 24, .4F, .58F, false);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean isPushedByFluid(FluidType type) { return false; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }
    @Override public boolean checkSpawnObstruction(LevelReader world) { return world.isUnobstructed(this); }
    @Override public float getWalkTargetValue(BlockPos pos, LevelReader level) {
        return level.getFluidState(pos).is(FluidTags.WATER) ? 1 : 0;
    }

    @Override protected PathNavigation createNavigation(Level world) {
        return new AmphibiousPathNavigation(this, world) {
            @Override protected Path createPath(Set<BlockPos> targets, int margin, boolean above, int accuracy, float range) {
                int r = (int)(range + margin);
                int x = mob.getBlockX(), z = mob.getBlockZ();
                for (int cx = (x-r)>>4; cx <= (x+r)>>4; ++cx) {
                    for (int cz = (z-r)>>4; cz <= (z+r)>>4; ++cz) {
                        if (!level.getChunkSource().hasChunk(cx, cz)) return null;
                    }
                }
                return super.createPath(targets, margin, above, accuracy, range);
            }
        };
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.05, false));
        goalSelector.addGoal(2, new RandomStrollGoal(this, .72, 80) {
            @Override protected Vec3 getPosition() {
                if (!(level() instanceof ServerLevel world)) return null;
                for (int i = 0; i < 8; ++i) {
                    var pos = blockPosition().offset(random.nextInt(9) - 4, random.nextInt(3) - 1, random.nextInt(9) - 4);
                    if (naturalSite(world, pos)) return pos.getBottomCenter();
                }
                return null;
            }
        });
        targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, 4, true, false, null));
    }

    // Check the current feet, not a rain/wetness flag or an isInWater value from the previous tick.
    private static boolean wading(LivingEntity entity) {
        if (entity.isPassenger()) return false;
        var pos = entity.blockPosition();
        var level = entity.level();
        if (!level.isLoaded(pos)) return false;
        var water = level.getFluidState(pos);
        return water.is(FluidTags.WATER) && entity.getY() < pos.getY() + water.getHeight(level, pos);
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && wading(target);
    }

    @Override public boolean doHurtTarget(Entity victim) {
        return victim instanceof LivingEntity target && canAttack(target) && super.doHurtTarget(victim);
    }

    @Override public void setTarget(@Nullable LivingEntity target) {
        // TargetGoal can clear the target before customServerAiStep. Brake on either path.
        boolean dropping = target == null && getTarget() != null;
        super.setTarget(target);
        if (dropping && getTarget() == null) {
            getNavigation().stop();
            setDeltaMovement(getDeltaMovement().multiply(.1, 1, .1));
        }
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (cooldown > 0) cooldown--;
        var target = getTarget();
        if (target == null) return;
        if (!canAttack(target) || !getSensing().hasLineOfSight(target)) {
            setTarget(null);
            return;
        }
        surge(target);
    }

    boolean surge(LivingEntity target) {
        if (cooldown > 0 || !wading(this) || !canAttack(target)) return false;
        Vec3 gap = target.position().subtract(position());
        double d2 = gap.horizontalDistanceSqr();
        if (d2 < 4 || d2 > 25 || Math.abs(gap.y) > 1 || !getSensing().hasLineOfSight(target)) return false;
        double speed = .60 / Math.sqrt(d2);
        setDeltaMovement(gap.x * speed, 0, gap.z * speed);
        cooldown = COOLDOWN;
        playSound(SoundEvents.PLAYER_SPLASH, .4F, .85F);
        return true;
    }

    @Override public void travel(Vec3 input) {
        if (!isControlledByLocalInstance() || !isInWater()) {
            super.travel(input);
            return;
        }
        // A surface ambusher. Dampen vertical motion and float with the eyes just above the water.
        moveRelative(getSpeed(), input);
        double lift = Mth.clamp((getFluidTypeHeight(net.neoforged.neoforge.common.NeoForgeMod.WATER_TYPE.value())
                - .43) * .17, -.055, .055);
        move(MoverType.SELF, getDeltaMovement());
        setDeltaMovement(getDeltaMovement().multiply(.88, .55, .88).add(0, lift, 0));
    }

    @Override public int getAmbientSoundInterval() { return 320; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && onGround() && !isInWater() && !wading(this) && cooldown == 0)
            playSound(SoundEvents.TURTLE_AMBIENT_LAND, .24F, .72F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.TURTLE_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.TURTLE_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("SurgeCooldown", cooldown);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        cooldown = Math.clamp(tag.getInt("SurgeCooldown"), 0, COOLDOWN);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
