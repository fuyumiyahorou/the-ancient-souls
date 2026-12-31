package dev.theancientsouls.ecology;

import dev.theancientsouls.combat.Combat;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A basalt shore hunter. Its shell can be cracked with a pick only after it leaves a heat source. */
public final class Cinderback extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Cinderback>> TYPE = TYPES.register("cinderback", id ->
        EntityType.Builder.<Cinderback>of(Cinderback::new, MobCategory.MONSTER)
            .sized(.88F, .72F).eyeHeight(.48F).fireImmune().clientTrackingRange(8).build(id.toString()));
    private static final EntityDataAccessor<Boolean> HOT =
        SynchedEntityData.defineId(Cinderback.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SHELL =
        SynchedEntityData.defineId(Cinderback.class, EntityDataSerializers.BOOLEAN);
    private static final int TERRITORY = 12;
    private static final int REHEAT = 60;
    private BlockPos home;
    private int reheatTicks = REHEAT;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 22).add(Attributes.MOVEMENT_SPEED, .26)
            .add(Attributes.FOLLOW_RANGE, 10).add(Attributes.ATTACK_DAMAGE, 4)
            .add(Attributes.KNOCKBACK_RESISTANCE, .35).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                naturalSite(world, pos) && roomForGroup(world, pos), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    static boolean basaltFloor(BlockState state) {
        return state.is(Blocks.BASALT) || state.is(Blocks.POLISHED_BASALT)
            || state.is(Blocks.SMOOTH_BASALT) || state.is(Blocks.BLACKSTONE);
    }

    static boolean naturalSite(ServerLevelAccessor world, BlockPos pos) {
        var level = world.getLevel();
        return level.dimension() == Level.NETHER && level.getDifficulty() != Difficulty.PEACEFUL
            && level.getWorldBorder().isWithinBounds(pos) && level.isLoaded(pos)
            && basaltFloor(level.getBlockState(pos.below())) && level.getBlockState(pos).isAir()
            && level.getBlockState(pos.above()).isAir();
    }

    static boolean roomForGroup(ServerLevelAccessor world, BlockPos pos) {
        return world.getEntitiesOfClass(Cinderback.class, new AABB(pos).inflate(20), Cinderback::isAlive).size() < 2;
    }

    private Cinderback(EntityType<? extends Cinderback> type, Level level) {
        super(type, level);
        xpReward = 7;
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 2; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float fallDistance) { return false; }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(HOT, false);
        builder.define(SHELL, true);
    }

    boolean hot() { return entityData.get(HOT); }
    boolean shelled() { return entityData.get(SHELL); }

    private void settle(BlockPos pos) {
        home = pos.immutable();
        restrictTo(home, TERRITORY);
    }

    static boolean heatNear(Level level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) + Math.abs(dz) > 3) continue;
            for (int dy = -1; dy <= 1; dy++) {
                var pos = center.offset(dx, dy, dz);
                if (!level.isLoaded(pos)) continue;
                if (level.getBlockState(pos).is(Blocks.MAGMA_BLOCK)
                        || level.getFluidState(pos).is(FluidTags.LAVA)) return true;
            }
        }
        return false;
    }

    void refreshHeat() {
        boolean near = heatNear(level(), blockPosition());
        entityData.set(HOT, near);
        if (!near) reheatTicks = REHEAT;
        else if (!shelled() && --reheatTicks <= 0) {
            entityData.set(SHELL, true);
            reheatTicks = REHEAT;
            playSound(SoundEvents.BASALT_PLACE, .7F, .8F);
        }
    }

    @Override public void aiStep() {
        if (!level().isClientSide()) {
            if (home == null) settle(blockPosition());
            if (tickCount % 10 == 0) refreshHeat();
        }
        super.aiStep();
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && (home == null || isWithinRestriction()
            && isWithinRestriction(target.blockPosition()));
    }

    @Override public void setTarget(@Nullable LivingEntity target) {
        super.setTarget(target);
        if (target == null) getNavigation().stop();
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (getTarget() != null && !canAttack(getTarget())) setTarget(null);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MoveTowardsRestrictionGoal(this, 1));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, false));
        goalSelector.addGoal(3, new RandomStrollGoal(this, .75, 65) {
            @Override protected Vec3 getPosition() {
                boolean seekHeat = !hot();
                for (int i = 0; i < 10; i++) {
                    var pos = blockPosition().offset(random.nextInt(13) - 6, 0, random.nextInt(13) - 6);
                    if (!level().isLoaded(pos) || !isWithinRestriction(pos)
                            || !basaltFloor(level().getBlockState(pos.below()))
                            || !level().getBlockState(pos).isAir() || !level().getBlockState(pos.above()).isAir()) continue;
                    if (heatNear(level(), pos) == seekHeat) return pos.getBottomCenter();
                }
                return null;
            }
        });
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 4, true, false, null));
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean pick = source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player player
            && Combat.weapon(player).canPerformAction(ItemAbilities.PICKAXE_DIG);
        boolean protectedHit = !source.is(DamageTypeTags.BYPASSES_ARMOR) && shelled();
        if (protectedHit) amount *= hot() ? .45F : pick ? 1.5F : .7F;
        boolean hit = super.hurt(source, amount);
        if (hit && isAlive() && !level().isClientSide() && pick && !hot() && shelled()) {
            entityData.set(SHELL, false);
            reheatTicks = REHEAT;
            playSound(SoundEvents.BASALT_BREAK, .8F, 1.1F);
            ShellFeedback.crack(this,net.minecraft.world.level.block.Blocks.BASALT);
        }
        return hit;
    }

    @Override public int getAmbientSoundInterval() { return 260; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && hot() && shelled())
            playSound(SoundEvents.LAVA_POP, .22F, .8F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.BASALT_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.BASALT_BREAK; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("HeatShell", shelled());
        tag.putInt("ShellReheat", reheatTicks);
        if (home != null) tag.putLong("HeatTerritory", home.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(SHELL, !tag.contains("HeatShell") || tag.getBoolean("HeatShell"));
        reheatTicks = Math.clamp(tag.getInt("ShellReheat"), 1, REHEAT);
        if (tag.contains("HeatTerritory", net.minecraft.nbt.Tag.TAG_LONG))
            settle(BlockPos.of(tag.getLong("HeatTerritory")));
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
