package dev.theancientsouls.myth.wild;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.ecology.MythAge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** None of these animals is a tameable, saddleable or an expedition boss. */
public class WildMyth extends PathfinderMob {
    static final class Predator extends WildMyth implements Enemy {
        Predator(EntityType<? extends WildMyth> type,Level world,int kind) { super(type,world,kind); }
        @Override protected boolean shouldDespawnInPeaceful() { return true; }
        @Override public boolean removeWhenFarAway(double distance) { return true; }
    }
    private static final EntityDataAccessor<Boolean> BABY=flag(),CHARGE=flag(),AIR=flag();
    private static EntityDataAccessor<Boolean> flag() {
        return SynchedEntityData.defineId(WildMyth.class,EntityDataSerializers.BOOLEAN);
    }
    private final int kind;
    private final MythAge age=new MythAge();
    private long giftAt;
    private int bite,gaze,flight,cooldown;
    private Vec3 aim=Vec3.ZERO;

    WildMyth(EntityType<? extends WildMyth> type,Level world,int kind) {
        super(type,world);
        this.kind=kind;
        xpReward=kind==0?0:kind==1?7:14;
    }
    public int kind() { return kind; }
    public boolean charging() { return entityData.get(CHARGE); }
    public boolean airborne() { return entityData.get(AIR); }
    @Override public boolean isBaby() { return entityData.get(BABY); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(BABY,false);
        data.define(CHARGE,false);
        data.define(AIR,false);
    }
    @Override public void setBaby(boolean baby) {
        if (!age.change(this,BABY,baby)) return;
        float fraction=getHealth()/getMaxHealth();
        int health=kind==0?34:kind==1?24:48;
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(baby?health/2:health);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(kind==0?1:kind==1?(baby?3:5):(baby?5:9));
        setHealth(getMaxHealth()*fraction);
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BABY.equals(key)) refreshDimensions();
    }
    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        var size=getType().getDimensions();
        return isBaby()?size.scale(.63f):size;
    }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(kind==2?3:1); }
    @Override public boolean canTrample(BlockState state,BlockPos at,float distance) { return false; }
    @Override protected boolean canAddPassenger(Entity e) { return false; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean causeFallDamage(float distance,float multiplier,DamageSource source) {
        return kind!=2 && super.causeFallDamage(distance,multiplier,source);
    }
    @Override public SpawnGroupData finalizeSpawn(ServerLevelAccessor level,DifficultyInstance difficulty,MobSpawnType reason,
                                                  @Nullable SpawnGroupData group) {
        var result=super.finalizeSpawn(level,difficulty,reason,group);
        if (reason==MobSpawnType.NATURAL || reason==MobSpawnType.CHUNK_GENERATION) setBaby(random.nextInt(5)==0);
        return result;
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0,new FloatGoal(this));
        if (!(this instanceof Enemy)) goalSelector.addGoal(1,new PanicGoal(this,1.5));
        goalSelector.addGoal(2,new WaterAvoidingRandomStrollGoal(this,.8) {
            @Override public boolean canUse() { return getTarget()==null && super.canUse(); }
            @Override public boolean canContinueToUse() { return getTarget()==null && super.canContinueToUse(); }
        });
        goalSelector.addGoal(3,new LookAtPlayerGoal(this,Player.class,9));
    }
    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && isAlive()) age.tick(this,()->onGround() && !airborne());
    }

    @Override protected InteractionResult mobInteract(Player p,InteractionHand hand) {
        var held=p.getItemInHand(hand);
        if (kind!=0 || isBaby() || !held.is(Items.GOLDEN_CARROT)) return super.mobInteract(p,hand);
        if (level() instanceof ServerLevel world) {
            long now=world.getServer().overworld().getGameTime();
            if (now<giftAt) {
                p.displayClientMessage(Component.translatable("wild."+MOD_ID+".resting",(giftAt-now+19)/20),true);
                return InteractionResult.CONSUME;
            }
            giftAt=now+6000;
            held.consume(1,p);
            MythDraught.purify(p);
            var pearl=new ItemStack(WildMyths.PEARL.get());
            if (!p.getInventory().add(pearl)) p.drop(pearl,false);
            world.sendParticles(ParticleTypes.END_ROD,getX(),getEyeY(),getZ(),12,.25,.27,.25,.04);
            playSound(SoundEvents.AMETHYST_BLOCK_CHIME,1,1.25f);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    private boolean prey(Player p) {
        return p.isAlive() && !p.isCreative() && !p.isSpectator() && canAttack(p)
                && distanceToSqr(p)<(kind==2?30*30:18*18);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (kind==0) return;
        if (bite>0) bite--;
        if (cooldown>0) cooldown--;
        if (!(getTarget() instanceof Player target) || !prey(target)) {
            setTarget(null);
            cancel();
            if (tickCount%10==0) setTarget(level().getNearestPlayer(getX(),getY(),getZ(),30,
                    e->e instanceof Player p && prey(p) && hasLineOfSight(p)));
        }
        if (!(getTarget() instanceof Player p)) return;
        getLookControl().setLookAt(p,30,30);
        if (kind==1) watch(p);
        else if (hunt(p)) return;
        if (charging()) {
            getNavigation().stop();
            return;
        }
        if (tickCount%12==0) getNavigation().moveTo(p,1.21);
        if (bite==0 && distanceToSqr(p)<(kind==2?7:4) && hasLineOfSight(p)) {
            swing(InteractionHand.MAIN_HAND);
            doHurtTarget(p);
            bite=23;
        }
    }

    private void cancel() {
        if (airborne()) {
            entityData.set(AIR,false);
            setNoGravity(false);
            setDeltaMovement(Vec3.ZERO);
            cooldown=65;
        }
        flight=gaze=0;
        entityData.set(CHARGE,false);
    }

    boolean eyeContact(Player p) {
        Vec3 toEye=getEyePosition().subtract(p.getEyePosition());
        return toEye.lengthSqr()<=14*14 && p.getViewVector(1).dot(toEye.normalize())>.94
                && !p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.CARVED_PUMPKIN)
                && !p.isBlocking() && hasLineOfSight(p);
    }

    void watch(Player p) {
        if (cooldown>0 || !eyeContact(p)) {
            cancel();
            return;
        }
        if (gaze++==0) {
            entityData.set(CHARGE,true);
            playSound(SoundEvents.CHICKEN_HURT,1,.6f);
        }
        if (gaze%4==0) ((ServerLevel)level()).sendParticles(ParticleTypes.WITCH,getX(),getEyeY(),getZ(),3,.18,.12,.18,.02);
        if (gaze>=28) {
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,isBaby()?25:45,4),this);
            p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN,60,1),this);
            cancel();
            cooldown=110;
        }
    }

    /** A vertical ascent, a visible stationary aim and a committed dive, never a teleport. */
    boolean hunt(Player p) {
        if (cooldown>0 || isInWaterOrBubble() || !hasLineOfSight(p)) {
            cancel();
            return false;
        }
        if (flight==0) {
            if (distanceToSqr(p)<9 || !level().noCollision(this,getBoundingBox().expandTowards(0,3,0))) return false;
            entityData.set(AIR,true);
            setNoGravity(true);
            getNavigation().stop();
        }
        flight++;
        Vec3 delta;
        if (flight<=19) {
            var toward=p.position().subtract(position()).multiply(1,0,1).normalize();
            delta=toward.scale(.19).add(0,.34,0);
        } else if (flight<=36) {
            if (flight==20) {
                aim=p.position().add(0,.8,0);
                entityData.set(CHARGE,true);
                playSound(SoundEvents.PHANTOM_SWOOP,1,.85f);
            }
            delta=Vec3.ZERO;
            if ((flight&3)==0) ((ServerLevel)level()).sendParticles(ParticleTypes.CLOUD,aim.x,aim.y,aim.z,7,.55,.1,.55,.01);
        } else {
            entityData.set(CHARGE,false);
            delta=aim.subtract(position());
            if (delta.lengthSqr()<3 || flight>=80) {
                if (delta.lengthSqr()<3 && distanceToSqr(p)<7 && hasLineOfSight(p)) {
                    doHurtTarget(p);
                    bite=24;
                }
                cancel();
                return true;
            }
            delta=delta.normalize().scale(isBaby()?.63:.95);
        }
        var next=BlockPos.containing(position().add(delta));
        if (!level().hasChunkAt(next) || level().isOutsideBuildHeight(next)
                || !level().noCollision(this,getBoundingBox().expandTowards(delta))) {
            cancel();
            return false;
        }
        setDeltaMovement(delta);
        return true;
    }
    @Override public void addAdditionalSaveData(CompoundTag data) {
        super.addAdditionalSaveData(data);
        age.save(data);
        data.putLong("NextGift",giftAt);
        data.putInt("Rest",cooldown);
    }
    @Override public void readAdditionalSaveData(CompoundTag data) {
        super.readAdditionalSaveData(data);
        age.load(this,data);
        giftAt=data.getLong("NextGift");
        cooldown=Math.clamp(data.getInt("Rest"),0,110);
        setNoGravity(false);
    }
}
