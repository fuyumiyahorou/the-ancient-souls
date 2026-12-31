package dev.theancientsouls.delve;

import dev.theancientsouls.realms.RealmArts;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Each lord has a distinct registry identity. Encounter ownership and reward claims belong to DelveBattle. */
public final class DelveBoss extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<DelveBoss>> STONE = type("stone_gaoler", 1, 1.8F, 2.60F, 2.15F);
    public static final Supplier<EntityType<DelveBoss>> FURNACE = type("furnace_priest", 2, 1.4F, 2.70F, 2.14F);
    public static final Supplier<EntityType<DelveBoss>> STAR = type("star_weaver", 3, 2.1F, 1.80F, 1.08F);
    public static final Supplier<EntityType<DelveBoss>> TIDE = type("tide_regent", 4, 2.1F, 1.85F, 1.35F);
    public static final Supplier<EntityType<DelveBoss>> FORGE = type("forge_colossus", 5, 2F, 2.90F, 2.32F);
    public static final Supplier<EntityType<DelveBoss>> VEIL = type("veil_ray", 6, 2.25F, 1.15F, .55F);
    private static final EntityDataAccessor<Integer> WINDUP =
            SynchedEntityData.defineId(DelveBoss.class, EntityDataSerializers.INT);
    private final int rank;
    private BlockPos home;
    private int rayRecovery;
    private final ServerBossEvent bar;
    private final Set<ServerPlayer> tracking = new HashSet<>();

    private static Supplier<EntityType<DelveBoss>> type(String path, int rank, float width, float height, float eye) {
        return TYPES.register(path, id -> {
            var type = EntityType.Builder.<DelveBoss>of((t, level) -> new DelveBoss(t, level, rank), MobCategory.MONSTER)
                    .sized(width, height).eyeHeight(eye).clientTrackingRange(8);
            if (rank == 2 || rank == 5) type.fireImmune();
            return type.build(id.toString());
        });
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> {
            for (int rank=1; rank<=6; rank++) {
                event.put(type(rank), createMonsterAttributes()
                        .add(Attributes.MAX_HEALTH, 64 + 32 * rank)
                        .add(Attributes.FOLLOW_RANGE, 22)
                        .add(Attributes.MOVEMENT_SPEED, .20 + .02 * rank)
                        .add(Attributes.ATTACK_DAMAGE, 4 + rank)
                        .add(Attributes.KNOCKBACK_RESISTANCE, .75).build());
            }
        });
    }

    public static EntityType<DelveBoss> type(int rank) {
        return switch (rank) {
            case 1 -> STONE.get();
            case 2 -> FURNACE.get();
            case 3 -> STAR.get();
            case 4 -> TIDE.get();
            case 5 -> FORGE.get();
            case 6 -> VEIL.get();
            default -> throw new IllegalArgumentException("Unknown delve rank " + rank);
        };
    }

    public static DelveBoss create(ServerLevel level, int rank) {
        return type(rank).create(level);
    }

    private DelveBoss(EntityType<? extends DelveBoss> type, Level level, int rank) {
        super(type,level);
        this.rank = rank;
        setPersistenceRequired();
        identify();
        bar = level.isClientSide ? null : new ServerBossEvent(getDisplayName(), switch (rank) {
            case 1 -> BossEvent.BossBarColor.YELLOW;
            case 2 -> BossEvent.BossBarColor.RED;
            case 4 -> BossEvent.BossBarColor.BLUE;
            case 5 -> BossEvent.BossBarColor.RED;
            case 6 -> BossEvent.BossBarColor.PINK;
            default -> BossEvent.BossBarColor.PURPLE;
        }, BossEvent.BossBarOverlay.PROGRESS);
    }

    private void identify() {
        if (rank == 6) setNoGravity(true);
        getPersistentData().putBoolean(MOD_ID + ":delve_boss",true);
        getPersistentData().putBoolean(MOD_ID + ":elite_checked",true);
    }

    public int rank() { return rank; }
    public BlockPos home() { return home != null ? home : blockPosition(); }
    public void setHome(BlockPos pos) { home = pos.immutable(); }
    public boolean secondPhase() { return getHealth() <= getMaxHealth() * .5F; }
    public int windup() { return entityData.get(WINDUP); }
    public void setWindup(int ticks) { entityData.set(WINDUP, Math.clamp(ticks,0,1200)); }

    /** The four existing cast beats tighten and brighten at the eyes before impact. */
    public void chargeEyes(ServerLevel level,ParticleOptions spark) {
        var point=getEyePosition().add(getLookAngle().scale(getBbWidth()*.48));
        double spread=windup()*.008;
        level.sendParticles(spark,point.x,point.y,point.z,windup()<=4?12:6,spread,.08,spread,.008);
    }

    public void interrupt() {
        if (rank >= 4) RealmArts.interrupt(this);
        else BossArts.interrupt(this);
        if (rank == 6) setDeltaMovement(Vec3.ZERO);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(WINDUP,0);
    }

    public boolean inside(Vec3 point) {
        var center = home();
        return point.x >= center.getX()-6 && point.x < center.getX()+7
                && point.z >= center.getZ()-6 && point.z < center.getZ()+7
                && point.y >= center.getY() && point.y < center.getY()+5;
    }

    public boolean validTarget(LivingEntity other) {
        return !isNoAi() && isAlive() && level().getDifficulty() != Difficulty.PEACEFUL
                && other instanceof Player player && player.level() == level() && player.isAlive()
                && !player.isSpectator() && !player.isCreative() && inside(player.position())
                && (!(player instanceof ServerPlayer server) || DelveBattle.inArena(server, home()));
    }

    @Override public boolean canAttack(LivingEntity entity) { return validTarget(entity) && super.canAttack(entity); }
    @Override public void setTarget(LivingEntity target) { super.setTarget(validTarget(target) ? target : null); }
    @Override public boolean doHurtTarget(Entity target) {
        return windup() == 0 && target instanceof LivingEntity entity && validTarget(entity) && super.doHurtTarget(target);
    }

    @Override protected void registerGoals() {
        // DelveBattle chooses an eligible participant. Never acquire bystanders with a vanilla target goal.
        goalSelector.addGoal(1,new MeleeAttackGoal(this,1,true) {
            @Override public boolean canUse() {
                return rank != 6 && windup() == 0 && validTarget(getTarget()) && super.canUse();
            }
            @Override public boolean canContinueToUse() {
                return windup() == 0 && validTarget(getTarget()) && super.canContinueToUse();
            }
        });
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (getTarget() != null && !validTarget(getTarget())) setTarget(null);
        if (rank >= 4) RealmArts.tick(this);
        else BossArts.tick(this);
        if (rank == 6) glide();
        if (windup() > 0 || getTarget() == null) {
            getNavigation().stop();
            setSpeed(0);
            setZza(0);
        }
    }

    /** Hold a low flight path over the arena. Vanilla ground pathing stops once the ray lifts off. */
    private void glide() {
        if (rayRecovery > 0) rayRecovery--;
        var target = getTarget();
        double altitude = home().getY() + .8 + .11 * Mth.sin(tickCount * .12F);
        Vec3 heading = Vec3.ZERO;
        if (target != null) {
            getLookControl().setLookAt(target,30,20);
            var delta = target.position().subtract(position()).multiply(1,0,1);
            if (delta.lengthSqr() > .01) {
                setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));
                setYBodyRot(getYRot());
            }
            if (windup() == 0) {
                altitude = Math.min(home().getY()+3, Math.max(altitude,target.getY()+.35));
                double speed = Math.min(.24,getAttributeValue(Attributes.MOVEMENT_SPEED));
                heading = delta.normalize().scale(Math.clamp((delta.length()-1.55)*.22,0,speed));
                if (rayRecovery == 0 && isWithinMeleeAttackRange(target) && hasLineOfSight(target)) {
                    swing(InteractionHand.MAIN_HAND);
                    doHurtTarget(target);
                    rayRecovery = 20;
                }
            }
        }
        Vec3 drift = getDeltaMovement().lerp(heading,windup() == 0 ? .33 : .85);
        setDeltaMovement(drift.x,Math.clamp((altitude-getY())*.25,-.16,.16),drift.z);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (level().getDifficulty() == Difficulty.PEACEFUL || isNoAi()
                || source.getEntity() instanceof LivingEntity living && !validTarget(living)) return false;
        return super.hurt(source,amount);
    }

    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level source, Level destination) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }

    // Clamp displacement before collision resolution. In particular a knockback must not cross a gate.
    @Override public void move(MoverType type, Vec3 motion) {
        boolean floor = false;
        if (home != null && !level().isClientSide && inside(position())) {
            double radius = getBbWidth() * .5;
            double x = Math.clamp(getX()+motion.x,home.getX()-6+radius,home.getX()+7-radius);
            double z = Math.clamp(getZ()+motion.z,home.getZ()-6+radius,home.getZ()+7-radius);
            double y = Math.clamp(getY()+motion.y,home.getY(),home.getY()+5-getBbHeight());
            floor = getY()+motion.y < home.getY();
            motion = new Vec3(x-getX(),y-getY(),z-getZ());
        }
        super.move(type,motion);
        // Clipping a downward vector before vanilla collision detection hides contact with the floor.
        if (floor && getY() == home.getY()) {
            setOnGround(true);
            if (getDeltaMovement().y < 0) setDeltaMovement(getDeltaMovement().multiply(1,0,1));
        }
    }

    @Override public void tick() {
        if (!level().isClientSide) {
            if (level().getDifficulty() == Difficulty.PEACEFUL) {
                discard();
                return;
            }
            if (home == null) setHome(blockPosition());
            if (!inside(position())) {
                getNavigation().stop();
                setDeltaMovement(Vec3.ZERO);
                setPos(home.getBottomCenter());
            }
        }
        super.tick();
        if (bar != null) updateBar();
    }

    ServerBossEvent bar() { return bar; }

    void updateBar() {
        bar.setProgress(Math.clamp(getHealth() / getMaxHealth(),0F,1F));
        if (tickCount % 5 != 0 && isAlive()) return;
        bar.setName(getDisplayName());
        for (var viewer : tracking) {
            if (validTarget(viewer)) bar.addPlayer(viewer);
            else bar.removePlayer(viewer);
        }
    }

    @Override public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        tracking.add(player);
        if (validTarget(player)) bar.addPlayer(player);
    }

    @Override public void stopSeenByPlayer(ServerPlayer player) {
        tracking.remove(player);
        bar.removePlayer(player);
        super.stopSeenByPlayer(player);
    }

    @Override public void onRemovedFromLevel() {
        if (bar != null) bar.removeAllPlayers();
        tracking.clear();
        super.onRemovedFromLevel();
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) {
        if (rank == 4) return SoundEvents.TURTLE_HURT;
        if (rank == 5) return SoundEvents.IRON_GOLEM_HURT;
        if (rank == 6) return SoundEvents.PHANTOM_HURT;
        return rank == 1 ? SoundEvents.TUFF_HIT : rank == 2 ? SoundEvents.BLAZE_HURT : SoundEvents.AMETHYST_BLOCK_HIT;
    }

    @Override protected SoundEvent getDeathSound() {
        if (rank == 4) return SoundEvents.TURTLE_DEATH;
        if (rank == 5) return SoundEvents.ANVIL_LAND;
        if (rank == 6) return SoundEvents.PHANTOM_DEATH;
        return rank == 1 ? SoundEvents.TUFF_BREAK : rank == 2 ? SoundEvents.BLAZE_DEATH : SoundEvents.AMETHYST_BLOCK_BREAK;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putLong("DelveHome",home().asLong());
        tag.putInt("DelveWindup",windup());
        if (rank == 6) tag.putInt("RayRecovery",rayRecovery);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("DelveHome",Tag.TAG_LONG)) setHome(BlockPos.of(tag.getLong("DelveHome")));
        setWindup(tag.getInt("DelveWindup"));
        if (rank == 6) rayRecovery = Math.clamp(tag.getInt("RayRecovery"),0,20);
        setPersistenceRequired();
        identify();
        if (bar != null) updateBar();
    }
}
