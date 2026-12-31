package dev.theancientsouls.ecology;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.world.RainBands;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class Cairnguard extends AbstractSkeleton {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Cairnguard>> TYPE = TYPES.register("cairnguard", id ->
        EntityType.Builder.<Cairnguard>of(Cairnguard::new, MobCategory.MONSTER)
            .sized(.6F, 1.99F).eyeHeight(1.74F).clientTrackingRange(8).build(id.toString()));
    private static final int POST_RADIUS = 8;
    private static final int RECOVERY = 7;
    private BlockPos post;
    private int recovery;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 32).add(Attributes.MOVEMENT_SPEED, .22)
            .add(Attributes.FOLLOW_RANGE, 20).add(Attributes.ATTACK_DAMAGE, 2)
            .add(Attributes.KNOCKBACK_RESISTANCE, .35).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, level, reason, pos, random) ->
                checkMonsterSpawnRules(type, level, reason, pos, random) && level.getLevel().dimension() == Level.OVERWORLD
                    && level.canSeeSky(pos) && snowClimate(level, pos) && alone(level, pos, 24),
            RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    // Use the local snow line, even on clear nights. The spawn list still limits eligible biomes.
    private static boolean snowClimate(ServerLevelAccessor level, BlockPos pos) {
        var biome = level.getBiome(pos).value();
        return RainBands.local(level.getLevel(), biome, pos, biome.getPrecipitationAt(pos)) == Biome.Precipitation.SNOW;
    }

    static boolean alone(ServerLevelAccessor level, BlockPos pos, int radius) {
        return level.getEntitiesOfClass(Cairnguard.class, new AABB(pos).inflate(radius), Cairnguard::isAlive).isEmpty();
    }

    /** Called by the tomb entrance on the server thread. Only commit its one-shot marker on success. */
    public static boolean guardTomb(ServerLevel level, BlockPos feet) {
        if (level.dimension() != Level.OVERWORLD || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)
                || !level.isInWorldBounds(feet.above()) || !level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())
                || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)
                || !alone(level, feet, POST_RADIUS)) return false;
        var guard = TYPE.get().create(level, null, feet, MobSpawnType.STRUCTURE, false, false);
        if (guard == null || guard.isSpawnCancelled() || !level.noCollision(guard) || !level.isUnobstructed(guard)) return false;
        guard.standWatch(feet);
        // The vaulted tomb's entry stair faces south.
        guard.setYRot(0);
        guard.setYBodyRot(0);
        guard.setYHeadRot(0);
        return level.addFreshEntity(guard);
    }

    private Cairnguard(EntityType<? extends Cairnguard> type, Level level) {
        super(type, level);
        xpReward = 10;
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    private void standWatch(BlockPos feet) {
        post = feet.immutable();
        restrictTo(post, POST_RADIUS);
        setPersistenceRequired();
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean canPickUpLoot() { return false; }

    @Override protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        var blade = GearPolicy.replacement(new ItemStack(Items.IRON_SWORD));
        var grip = new ItemStack(Items.BONE);
        var tie = new ItemStack(Items.LEATHER);
        setItemSlot(EquipmentSlot.MAINHAND, EquipmentTemplate.SWORD.assemble(List.of(blade, grip, Equipment.guard("iron"), tie)));
        setItemSlot(EquipmentSlot.OFFHAND, EquipmentTemplate.SHIELD.assemble(List.of(Fittings.core("shield"), grip, tie)));
        // Drops come solely from the species' loot table, including on looting kills.
        setDropChance(EquipmentSlot.MAINHAND, 0);
        setDropChance(EquipmentSlot.OFFHAND, 0);
    }

    @Override protected void populateDefaultEquipmentEnchantments(ServerLevelAccessor level, RandomSource random,
                                                                  DifficultyInstance difficulty) {
        // Vanilla random enchanting would bypass the component grids.
    }

    @Override public void reassessWeaponGoal() {
        // The species always uses its own melee goal, also when AbstractSkeleton reloads its hands.
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.05, true));
        goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, .75) {
            @Override public boolean canUse() { return post == null && super.canUse(); }
        });
        goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 8));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && (post == null || isWithinRestriction() && isWithinRestriction(target.blockPosition()));
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (recovery > 0) recovery--;
        var target = getTarget();
        if (target != null && !canAttack(target)) {
            setTarget(null);
            getNavigation().stop();
            target = null;
        }
        if (post != null && target == null && tickCount % 20 == 0 && !post.closerToCenterThan(position(), 1.5)) {
            getNavigation().moveTo(post.getX() + .5, post.getY(), post.getZ() + .5, 1);
        }
        var shield = getOffhandItem();
        if (recovery == 0 && target != null && distanceToSqr(target) <= 100 && getSensing().hasLineOfSight(target)
                && shield.canPerformAction(ItemAbilities.SHIELD_BLOCK) && !Equipment.broken(shield)) {
            // Give a circling player time to get past the shield instead of snapping to the target.
            getLookControl().setLookAt(target, 5, 20);
            if (!isUsingItem()) startUsingItem(InteractionHand.OFF_HAND);
        } else if (isUsingItem()) stopUsingItem();
    }

    @Override public boolean doHurtTarget(Entity victim) {
        stopUsingItem();
        recovery = RECOVERY;
        return super.doHurtTarget(victim);
    }

    @Override public boolean isDamageSourceBlocked(DamageSource source) {
        if (!super.isDamageSourceBlocked(source) || Equipment.broken(getUseItem())) return false;
        // Keep vanilla piercing and shield-bypass rules, but protect only the forward 120 degrees.
        Vec3 from = source.getSourcePosition();
        if (from == null) return false;
        Vec3 direction = new Vec3(from.x - getX(), 0, from.z - getZ()).normalize();
        return direction.dot(Vec3.directionFromRotation(0, getYHeadRot())) >= .5;
    }

    @Override protected void hurtCurrentlyUsedShield(float amount) {
        if (amount >= 3 && level() instanceof ServerLevel level) {
            Fittings.wear(getUseItem(), 1 + (int) amount, level, this);
            if (Equipment.broken(getUseItem())) stopUsingItem();
        }
    }

    @Override protected SoundEvent getStepSound() { return SoundEvents.SKELETON_STEP; }
    @Override protected SoundEvent getAmbientSound() { return SoundEvents.SKELETON_AMBIENT; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.SKELETON_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (post != null) tag.putLong("TombPost", post.asLong());
        tag.putInt("ShieldRecovery", recovery);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("TombPost", Tag.TAG_LONG)) standWatch(BlockPos.of(tag.getLong("TombPost")));
        recovery = Math.clamp(tag.getInt("ShieldRecovery"), 0, RECOVERY);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
