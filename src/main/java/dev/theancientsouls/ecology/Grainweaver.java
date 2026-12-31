package dev.theancientsouls.ecology;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class Grainweaver extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Grainweaver>> TYPE = TYPES.register("grainweaver", id ->
        EntityType.Builder.<Grainweaver>of(Grainweaver::new, MobCategory.MONSTER)
            .sized(.72F, .46F).eyeHeight(.24F).clientTrackingRange(6).build(id.toString()));
    private static final EntityDataAccessor<Boolean> HIDDEN =
        SynchedEntityData.defineId(Grainweaver.class, EntityDataSerializers.BOOLEAN);
    private static final int COOLDOWN = 80;
    private static final int BITE_WINDOW = 12;
    private int cooldown;
    private boolean silkReady;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 12).add(Attributes.MOVEMENT_SPEED, .28)
            .add(Attributes.FOLLOW_RANGE, 10).add(Attributes.ATTACK_DAMAGE, 3).build()));
        // Vanilla ON_GROUND rejects the 15/16-high farmland surface. Use a stricter field predicate here.
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.NO_RESTRICTIONS,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, level, reason, pos, random) ->
                naturalSite(level.getLevel(), pos) && alone(level, pos), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    static boolean naturalSite(ServerLevel level, BlockPos pos) {
        long time = Math.floorMod(level.getDayTime(), 24000L);
        return time >= 13000 && time < 23000 && level.dimension() == Level.OVERWORLD
            && level.getDifficulty() != Difficulty.PEACEFUL && level.getWorldBorder().isWithinBounds(pos)
            && ripe(level, pos) && level.getMaxLocalRawBrightness(pos) < 8;
    }

    private static boolean ripe(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var state = chunk.getBlockState(pos);
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)
            && state.getFluidState().isEmpty() && chunk.getBlockState(pos.below()).is(Blocks.FARMLAND);
    }

    static boolean alone(ServerLevelAccessor level, BlockPos pos) {
        return level.getEntitiesOfClass(Grainweaver.class, new AABB(pos).inflate(16), Grainweaver::isAlive).isEmpty();
    }

    private Grainweaver(EntityType<? extends Grainweaver> type, Level level) {
        super(type, level);
        xpReward = 4;
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }

    @Override public boolean canTrample(BlockState state, BlockPos pos, float fallDistance) { return false; }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.0, false));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 5, true, false,
            player -> !hidden() || distanceToSqr(player) <= 25));
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(HIDDEN, false);
    }

    boolean hidden() { return entityData.get(HIDDEN); }

    private boolean hasCover(ServerLevel level) {
        // The feet rest slightly below crop height when standing on farmland.
        var pos = BlockPos.containing(getX(), getY() + .08, getZ());
        if (level.getMaxLocalRawBrightness(pos) >= 8) return false;
        for (var at : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
            if (ripe(level, at)) return true;
        }
        return false;
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (cooldown > 0 && --cooldown <= COOLDOWN - BITE_WINDOW) silkReady = false;
        if (tickCount % 5 == 0 && cooldown == 0) {
            entityData.set(HIDDEN, onGround() && hasCover((ServerLevel)level()));
        }
        if (hidden() && getTarget() != null) pounce(getTarget());
    }

    boolean pounce(LivingEntity target) {
        if (cooldown != 0 || !onGround() || !(level() instanceof ServerLevel level)) return false;
        Vec3 gap = target.position().subtract(position());
        double distance = gap.horizontalDistanceSqr();
        if (distance < 4 || distance > 25 || Math.abs(gap.y) > 1 || !getSensing().hasLineOfSight(target)
                || !hasCover(level)) return false;
        double speed = .60 / Math.sqrt(distance);
        setDeltaMovement(gap.x * speed, .28, gap.z * speed);
        entityData.set(HIDDEN, false);
        cooldown = COOLDOWN;
        playSound(SoundEvents.SPIDER_STEP, .4F, 1.45F);
        silkReady = true;
        return true;
    }

    @Override public boolean doHurtTarget(Entity victim) {
        boolean hit = super.doHurtTarget(victim);
        if (hit && silkReady && victim instanceof LivingEntity target && target.isAlive()) {
            silkReady = false;
            target.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 40, 0), this);
        }
        return hit;
    }

    @Override public int getAmbientSoundInterval() { return 300; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && tickCount > 5 && getTarget() == null && !hidden() && cooldown == 0)
            playSound(SoundEvents.SPIDER_AMBIENT, .2F, 1.3F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.SPIDER_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.SPIDER_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("PounceCooldown", cooldown);
        tag.putBoolean("SilkReady", silkReady);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        cooldown = Math.clamp(tag.getInt("PounceCooldown"), 0, COOLDOWN);
        silkReady = cooldown > COOLDOWN - BITE_WINDOW && tag.getBoolean("SilkReady");
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
