package dev.theancientsouls.ecology;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class RockBeast extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final Supplier<EntityType<RockBeast>> TYPE = TYPES.register("rock_beast", id ->
        EntityType.Builder.<RockBeast>of(RockBeast::new, MobCategory.MONSTER)
            .sized(.98F, 1.3F).eyeHeight(.83F).clientTrackingRange(8).build(id.toString()));
    private static final EntityDataAccessor<Boolean> CRACKED =
        SynchedEntityData.defineId(RockBeast.class, EntityDataSerializers.BOOLEAN);

    public static void register(IEventBus bus) {
        RockDen.register(bus);
        ITEMS.registerSimpleItem("rock_shell");
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 32).add(Attributes.MOVEMENT_SPEED, .23)
            .add(Attributes.FOLLOW_RANGE, 20).add(Attributes.ATTACK_DAMAGE, 5)
            .add(Attributes.ATTACK_KNOCKBACK, 1).add(Attributes.KNOCKBACK_RESISTANCE, .55).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, level, reason, pos, random) ->
                checkMonsterSpawnRules(type, level, reason, pos, random) && cave(level, pos)
                    && !SpawnRefuge.protects(level.getLevel(), pos)
                    && level.getBlockState(pos.below()).is(BlockTags.BASE_STONE_OVERWORLD) && alone(level, pos),
            RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    static boolean cave(ServerLevelAccessor level, BlockPos pos) {
        return level.getLevel().dimension() == Level.OVERWORLD && pos.getY() < level.getSeaLevel()
            && !level.canSeeSky(pos);
    }

    static boolean alone(ServerLevelAccessor level, BlockPos pos) {
        return level.getEntitiesOfClass(RockBeast.class, new AABB(pos).inflate(24), RockBeast::isAlive).isEmpty();
    }

    private RockBeast(EntityType<? extends RockBeast> type, Level level) {
        super(type, level);
        xpReward = 10;
        // Set before FinalizeSpawnEvent so the random elite roll and equipment policy see the species.
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }

    private BlockPos den;

    // GuardDen predates the chief reward. Only a den's successful wake assigns it.
    public boolean denChief() { return den != null; }

    void leadDen(BlockPos floor) {
        guard(floor);
        // Vanilla persists both the base attribute and current health. Never replay on load.
        var health = getAttribute(Attributes.MAX_HEALTH);
        health.setBaseValue(health.getBaseValue() + 8);
        setHealth(getMaxHealth());
        if (!hasCustomName()) setCustomName(Component.translatable("entity." + MOD_ID + ".rock_den_chief"));
    }

    private void guard(BlockPos floor) {
        den = floor.immutable();
        restrictTo(den, RockDen.TERRITORY);
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && (!(target instanceof Player) || !SpawnRefuge.protects(this, target.blockPosition()))
                && (den == null || isWithinRestriction() && isWithinRestriction(target.blockPosition()));
    }

    @Override public boolean doHurtTarget(Entity victim) {
        if (victim instanceof Player player && SpawnRefuge.protects(this, player.blockPosition())) return false;
        return super.doHurtTarget(victim);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        var target = getTarget();
        if (target != null && (target instanceof Player && SpawnRefuge.protects(this, target.blockPosition())
                || den != null && (!isWithinRestriction() || !isWithinRestriction(target.blockPosition())))) {
            setTarget(null);
            getNavigation().stop();
        }
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MoveTowardsRestrictionGoal(this, 1.0));
        goalSelector.addGoal(1, new LeapAtTargetGoal(this, .32F));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, false));
        goalSelector.addGoal(3, new WaterAvoidingRandomStrollGoal(this, .8));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CRACKED, false);
    }

    boolean cracked() { return entityData.get(CRACKED); }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean pick = source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player player
            && dev.theancientsouls.combat.Combat.weapon(player).canPerformAction(ItemAbilities.PICKAXE_DIG);
        if (pick) amount *= 1.75F;
        else if (!cracked() && !source.is(DamageTypeTags.BYPASSES_ARMOR)) amount *= .65F;
        boolean hit = super.hurt(source, amount);
        if (hit && pick && !cracked() && !level().isClientSide()) {
            entityData.set(CRACKED, true);
            playSound(SoundEvents.DEEPSLATE_BREAK, 1, .8F);
            ShellFeedback.crack(this,net.minecraft.world.level.block.Blocks.DEEPSLATE);
        }
        return hit;
    }

    @Override public int getAmbientSoundInterval() { return 280; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && onGround() && !cracked())
            playSound(SoundEvents.DEEPSLATE_STEP, .3F, .65F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.DEEPSLATE_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.DEEPSLATE_BREAK; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("ShellCracked", cracked());
        if (den != null) tag.putLong("GuardDen", den.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(CRACKED, tag.getBoolean("ShellCracked"));
        if (tag.contains("GuardDen", net.minecraft.nbt.Tag.TAG_LONG)) guard(BlockPos.of(tag.getLong("GuardDen")));
        else if (den != null) {
            den = null;
            clearRestriction();
        }
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}

