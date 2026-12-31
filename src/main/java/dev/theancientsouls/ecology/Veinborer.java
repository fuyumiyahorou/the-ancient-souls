package dev.theancientsouls.ecology;

import dev.theancientsouls.combat.Combat;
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
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A small, fast mineral feeder. Anchoring changes the insect alone, never the stone. */
public final class Veinborer extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Veinborer>> TYPE = TYPES.register("veinborer", id ->
            EntityType.Builder.<Veinborer>of(Veinborer::new, MobCategory.MONSTER)
                    .sized(.56F, .34F).eyeHeight(.18F).clientTrackingRange(6).build(id.toString()));
    private static final EntityDataAccessor<Boolean> BRACED =
            SynchedEntityData.defineId(Veinborer.class, EntityDataSerializers.BOOLEAN);
    private static final int HOLD = 28;
    private static final int REST = 60;
    private int defenseTicks;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 10).add(Attributes.MOVEMENT_SPEED, .31)
                .add(Attributes.FOLLOW_RANGE, 12).add(Attributes.ATTACK_DAMAGE, 2.5).build()));
    }

    private Veinborer(EntityType<? extends Veinborer> type, Level level) {
        super(type, level);
        xpReward = 3;
    }

    static boolean alone(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(Veinborer.class, new AABB(pos).inflate(12), Veinborer::isAlive).isEmpty();
    }

    // Ecology has already checked the harvest origin, game rules, difficulty and encounter roll.
    // Probe only the exposed cell and its four open sides. A sealed seam cannot spawn behind a wall.
    static int disturb(ServerLevel level, BlockPos pos, Player miner) {
        if (Ecology.protectedHarvest(level, pos, miner) || !level.isLoaded(pos)
                || !level.isEmptyBlock(pos) || !alone(level, pos)) return 0;
        int spawned = 0;
        for (BlockPos at : BlockPos.withinManhattan(pos, 1, 0, 1)) {
            if (at.distManhattan(pos) > 1 || SpawnRefuge.protects(level, at) || !level.isLoaded(at) || !level.getWorldBorder().isWithinBounds(at)
                    || !level.isEmptyBlock(at)) continue;
            var floor = at.below();
            var state = level.getBlockState(floor);
            if (!state.isFaceSturdy(level, floor, Direction.UP) || !state.isValidSpawn(level, floor, TYPE.get())) continue;
            var box = TYPE.get().getSpawnAABB(at.getX() + .5, at.getY(), at.getZ() + .5);
            if (miner.getBoundingBox().intersects(box) || !level.noCollision(box)
                    || !level.getEntities((Entity) null, box, e -> e.isAlive() && e.isPickable()).isEmpty()) continue;
            var insect = TYPE.get().create(level, null, at, MobSpawnType.TRIGGERED, false, false);
            if (insect == null || insect.isSpawnCancelled() || !insect.canAttack(miner)) break;
            insect.setTarget(miner);
            if (level.addFreshEntity(insect) && ++spawned == 2) break;
        }
        return spawned;
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.1, false));
        goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, .85));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BRACED, false);
    }

    boolean braced() { return entityData.get(BRACED); }

    private void defense(int ticks) {
        defenseTicks = ticks;
        if (braced() != (ticks > REST)) entityData.set(BRACED, ticks > REST);
    }

    private boolean onStone() {
        var floor = blockPosition().below();
        // Cancelling knockback leaves no vertical movement on the next tick. Vanilla clears
        // onGround for that tick even when our feet are still flush with a solid rock face.
        if (Math.abs(getY() - (floor.getY() + 1)) > 1.0E-5 || isInWaterOrBubble() || !level().isLoaded(floor))
            return false;
        var state = level().getBlockState(floor);
        return (state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER) || Ecology.isOre(state))
                && state.isFaceSturdy(level(), floor, Direction.UP);
    }

    // isImmobile suspends serverAiStep, so the recovery timer must run outside the goal selector.
    @Override public void aiStep() {
        if (!level().isClientSide() && defenseTicks > 0) defense(braced() && !onStone() ? REST : defenseTicks - 1);
        super.aiStep();
    }

    @Override protected boolean isImmobile() { return braced() || super.isImmobile(); }
    @Override public boolean doHurtTarget(Entity target) { return !braced() && super.doHurtTarget(target); }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float fallDistance) { return false; }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean pick = source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player player
                && Combat.weapon(player).canPerformAction(ItemAbilities.PICKAXE_DIG);
        boolean anchored = braced() && onStone();
        boolean blockable = !source.is(DamageTypeTags.BYPASSES_ARMOR);
        if (anchored && blockable) amount *= pick ? 1.5F : .3F;
        boolean hit = super.hurt(source, amount);
        if (hit && isAlive() && !level().isClientSide()) {
            if (pick) {
                if (anchored) playSound(SoundEvents.CALCITE_BREAK, .65F, 1.4F);
                defense(REST);
            } else if (blockable && source.getEntity() != null && (defenseTicks == 0 || anchored) && onStone()) {
                if (!anchored) {
                    defense(REST + HOLD);
                    getNavigation().stop();
                }
                setDeltaMovement(Vec3.ZERO);
            }
        }
        return hit;
    }

    @Override public int getAmbientSoundInterval() { return 260; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && !braced() && onGround())
            playSound(SoundEvents.SILVERFISH_AMBIENT, .2F, .88F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.TUFF_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.CALCITE_BREAK; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("BraceCycle", defenseTicks);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        defense(Math.clamp(tag.getInt("BraceCycle"), 0, REST + HOLD));
    }
}
