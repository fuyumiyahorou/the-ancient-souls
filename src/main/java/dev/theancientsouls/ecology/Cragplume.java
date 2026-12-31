package dev.theancientsouls.ecology;

import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A cliff-nesting bird. Its dive ends at the edge of its small home range. */
public final class Cragplume extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Cragplume>> TYPE = TYPES.register("cragplume", id ->
        EntityType.Builder.<Cragplume>of(Cragplume::new, MobCategory.MONSTER)
            .sized(.85F, .9F).eyeHeight(.7F).clientTrackingRange(8).build(id.toString()));
    private static final int RANGE = 15;
    private static final int DIVE_COOLDOWN = 90;
    @Nullable private BlockPos nest;
    private int diveCooldown;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 20).add(Attributes.FLYING_SPEED, .24)
            .add(Attributes.MOVEMENT_SPEED, .24).add(Attributes.FOLLOW_RANGE, 14)
            .add(Attributes.ATTACK_DAMAGE, 4).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                cliff(world, pos) && alone(world, pos), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    static boolean cliff(ServerLevelAccessor world, BlockPos pos) {
        if (world.getLevel().dimension() != Level.OVERWORLD || world.getLevel().getDifficulty() == Difficulty.PEACEFUL
                || pos.getY() < 105 || !world.getWorldBorder().isWithinBounds(pos)
                || !world.getBlockState(pos).isAir() || !world.getBlockState(pos.above()).isAir()
                || !world.canSeeSky(pos) || !world.getBlockState(pos.below()).is(BlockTags.BASE_STONE_OVERWORLD)) return false;
        // A nearby four-block drop distinguishes an exposed ledge from a flat summit.
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos edge = pos.relative(side, 3);
            if (!world.getLevel().hasChunkAt(edge)) continue;
            if (world.getBlockState(edge.below(4)).isAir() && world.canSeeSky(edge)) return true;
        }
        return false;
    }

    static boolean alone(ServerLevelAccessor world, BlockPos pos) {
        return world.getEntitiesOfClass(Cragplume.class, new AABB(pos).inflate(30), Cragplume::isAlive).isEmpty();
    }

    private Cragplume(EntityType<? extends Cragplume> type, Level level) {
        super(type, level);
        xpReward = 7;
        setNoGravity(true);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean causeFallDamage(float distance, float multiplier, DamageSource source) { return false; }

    @Override protected void registerGoals() {
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    private BlockPos home() { return nest == null ? blockPosition() : nest; }

    static boolean exposed(LivingEntity target) {
        BlockPos eyes = BlockPos.containing(target.getEyePosition());
        // A newly placed roof must protect the player on the same tick, before skylight updates.
        var level = target.level();
        return level.hasChunkAt(eyes)
            && level.getHeight(Heightmap.Types.MOTION_BLOCKING, eyes.getX(), eyes.getZ()) <= eyes.getY();
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && home().closerToCenterThan(target.position(), RANGE)
            && exposed(target);
    }

    @Override public void setTarget(@Nullable LivingEntity target) {
        super.setTarget(target);
        if (target == null) getNavigation().stop();
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (nest == null) nest = blockPosition().immutable();
        if (diveCooldown > 0) diveCooldown--;
        LivingEntity target = getTarget();
        if (target != null && (!canAttack(target) || !getSensing().hasLineOfSight(target))) {
            setTarget(null);
            target = null;
        }
        Vec3 destination;
        double speed;
        if (target != null && diveCooldown == 0) {
            destination = target.getEyePosition().add(0, .25, 0);
            speed = .36;
            if (distanceToSqr(target) < 2.6 * 2.6) {
                playSound(SoundEvents.PHANTOM_SWOOP, .37F, 1.15F);
                doHurtTarget(target); // Vanilla shields still block the hit.
                diveCooldown = DIVE_COOLDOWN;
                setTarget(null);
            }
        } else {
            double angle = tickCount * .035 + getId() * 1.7;
            destination = Vec3.atCenterOf(nest).add(Math.cos(angle) * 4, 4.5 + Math.sin(angle * 2) * .65,
                Math.sin(angle) * 4);
            speed = .16;
        }
        Vec3 to = destination.subtract(position());
        if (to.lengthSqr() > .04) {
            Vec3 desired = to.normalize().scale(speed);
            setDeltaMovement(getDeltaMovement().scale(.72).add(desired.scale(.28)));
            setYRot((float) Math.toDegrees(Math.atan2(-desired.x, desired.z)));
            setYBodyRot(getYRot());
            setYHeadRot(getYRot());
        }
    }

    @Override public void travel(Vec3 input) {
        if (isEffectiveAi()) {
            move(MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().scale(.91));
        } else super.travel(input);
    }

    @Override public boolean doHurtTarget(Entity target) {
        return target instanceof LivingEntity living && canAttack(living) && super.doHurtTarget(target);
    }

    @Override protected SoundEvent getAmbientSound() { return SoundEvents.PHANTOM_AMBIENT; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.PHANTOM_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.PHANTOM_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (nest != null) tag.putLong("CliffNest", nest.asLong());
        tag.putInt("DiveCooldown", diveCooldown);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        nest = tag.contains("CliffNest", Tag.TAG_LONG) ? BlockPos.of(tag.getLong("CliffNest")) : blockPosition();
        diveCooldown = Math.clamp(tag.getInt("DiveCooldown"), 0, DIVE_COOLDOWN);
        setNoGravity(true);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
