package dev.theancientsouls.ecology;

import dev.theancientsouls.combat.Combat;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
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

public final class GnarledTreant extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<GnarledTreant>> TYPE = TYPES.register("gnarled_treant", id ->
        EntityType.Builder.<GnarledTreant>of(GnarledTreant::new, MobCategory.MONSTER)
            .sized(.98F, 2.35F).eyeHeight(1.83F).clientTrackingRange(8).build(id.toString()));
    private static final int ROOT_COOLDOWN = 80;
    private int rootCooldown;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 28).add(Attributes.MOVEMENT_SPEED, .21)
            .add(Attributes.FOLLOW_RANGE, 16).add(Attributes.ATTACK_DAMAGE, 4.5)
            .add(Attributes.KNOCKBACK_RESISTANCE, .35).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, level, reason, pos, random) ->
                checkAnyLightMonsterSpawnRules(type, level, reason, pos, random)
                    && !SpawnRefuge.protects(level.getLevel(), pos)
                    && underCanopy(level, pos) && alone(level, pos),
            RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    static boolean underCanopy(ServerLevelAccessor level, BlockPos pos) {
        if (level.getLevel().dimension() != Level.OVERWORLD || !level.getBlockState(pos.below()).is(BlockTags.DIRT)) {
            return false;
        }
        for (int dy = 3; dy <= 10; dy++) {
            var at = pos.above(dy);
            var state = level.getBlockState(at);
            if (state.is(BlockTags.LEAVES)) return true;
            if (!state.getCollisionShape(level, at).isEmpty()) return false;
        }
        return false;
    }

    static boolean alone(ServerLevelAccessor level, BlockPos pos) {
        return level.getEntitiesOfClass(GnarledTreant.class, new AABB(pos).inflate(24), GnarledTreant::isAlive).isEmpty();
    }

    private GnarledTreant(EntityType<? extends GnarledTreant> type, Level level) {
        super(type, level);
        xpReward = 8;
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.1, false));
        goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, .75));
        goalSelector.addGoal(3, new LookAtPlayerGoal(this, Player.class, 8));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && (!(target instanceof Player) || !SpawnRefuge.protects(this, target.blockPosition()));
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (getTarget() instanceof Player player && SpawnRefuge.protects(this, player.blockPosition())) {
            setTarget(null);
            getNavigation().stop();
        }
        if (rootCooldown > 0) rootCooldown--;
    }

    @Override public boolean doHurtTarget(Entity victim) {
        if (victim instanceof Player player && SpawnRefuge.protects(this, player.blockPosition())) return false;
        boolean hit = super.doHurtTarget(victim);
        // The branch can snag a target only when the roots have purchase on soil.
        if (hit && victim instanceof LivingEntity target && target.isAlive() && rootCooldown == 0
                && onGround() && !isOnFire() && level().getBlockState(blockPosition().below()).is(BlockTags.DIRT)) {
            if (target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 25, 0), this))
                playSound(SoundEvents.HANGING_ROOTS_PLACE, .38F, .85F);
            rootCooldown = ROOT_COOLDOWN;
        }
        return hit;
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean axe = source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player player
            && Combat.weapon(player).canPerformAction(ItemAbilities.AXE_DIG);
        boolean vulnerable = axe || source.is(DamageTypeTags.IS_FIRE);
        boolean hit = super.hurt(source, vulnerable ? amount * 1.75F : amount);
        if (hit && vulnerable && !level().isClientSide()) rootCooldown = ROOT_COOLDOWN;
        return hit;
    }

    @Override public int getAmbientSoundInterval() { return 260; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && onGround() && !isOnFire())
            playSound(SoundEvents.HANGING_ROOTS_STEP, .28F, .7F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WOOD_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.WOOD_BREAK; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("RootCooldown", rootCooldown);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        rootCooldown = Math.clamp(tag.getInt("RootCooldown"), 0, ROOT_COOLDOWN);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
