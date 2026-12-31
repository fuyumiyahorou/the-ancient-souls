package dev.theancientsouls.infernal.command;

import dev.theancientsouls.expedition.ThreatLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** An encounter-bound vehicle, never a second boss or a tameable wild dragon. */
@EventBusSubscriber(modid=MOD_ID)
public final class MarshalWyrm extends Monster {
    private int cycle, orphanTicks;
    private boolean struck;
    private Vec3 dive;
    private DamageSource last;
    private long lastTime;

    MarshalWyrm(EntityType<? extends MarshalWyrm> type, Level level) {
        super(type,level);
        setNoGravity(true);
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        xpReward=0;
    }

    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from, Level to) { return false; }
    @Override protected boolean canAddPassenger(Entity e) { return e instanceof BoneMarshal && !isVehicle(); }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public LivingEntity getControllingPassenger() { return null; }
    @Override public Vec3 getPassengerRidingPosition(Entity passenger) { return position().add(0,36.5/16,0); }
    @Override public net.minecraft.world.phys.AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(5.1,3.8,5.1);
    }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.ENDER_DRAGON_DEATH; }

    private BoneMarshal rider() {
        return getFirstPassenger() instanceof BoneMarshal marshal && marshal.isAlive() && !marshal.onFoot()
                && marshal.getVehicle()==this ? marshal : null;
    }

    @SubscribeEvent
    public static void shareDamage(LivingDamageEvent.Post hit) {
        if (hit.getEntity() instanceof MarshalWyrm wyrm) {
            var owner=wyrm.rider();
            if (owner!=null && hit.getSource().getEntity() instanceof Player && hit.getNewDamage()>0) {
                owner.engaged();
                ThreatLedger.proxyHit(owner,hit);
            }
        }
    }

    boolean preciseHit(DamageSource source,float amount) { return damage(source,amount,true); }

    @Override public boolean hurt(DamageSource source,float amount) { return damage(source,amount,false); }

    private boolean damage(DamageSource source, float amount, boolean riderHit) {
        if (!(level() instanceof ServerLevel server) || !isAlive() || rider()==null
                || source.getEntity() instanceof Monster || server.getDifficulty()==Difficulty.PEACEFUL
                || !(amount>0) || !Float.isFinite(amount)) return false;
        // Both hitboxes can be reported for one blast. Its single source is shared by the whole explosion.
        long now=server.getGameTime();
        if (last==source && lastTime==now) return false;
        last=source;
        lastTime=now;
        boolean precise=riderHit || source.is(DamageTypeTags.IS_EXPLOSION);
        return super.hurt(source,amount*(precise ? 1.25f : 1f));
    }

    @Override public void die(DamageSource source) {
        var marshal=rider();
        super.die(source);
        if (marshal!=null && dead && level() instanceof ServerLevel) marshal.dismount(this,source);
    }

    @Override public void travel(Vec3 input) {
        if (!level().isClientSide && isAlive()) move(MoverType.SELF,getDeltaMovement());
        else super.travel(input);
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel && isAlive()) {
            var marshal=rider();
            if (marshal==null) {
                setDeltaMovement(Vec3.ZERO);
                if (++orphanTicks>=20) { discard(); return; }
            } else {
                orphanTicks=0;
                fly(marshal);
            }
        }
        super.tick();
    }

    private void fly(BoneMarshal marshal) {
        var home=marshal.home().getBottomCenter();
        if (!marshal.onPlatform(position())) {
            teleportTo(home.x,home.y+1,home.z);
            cycle=0;
        }
        var target=marshal.getTarget();
        if (isNoAi() || marshal.isNoAi() || target==null || !marshal.canAttack(target)) {
            cycle=0;
            approach(home.add(0,.12,0),.24);
            return;
        }
        cycle=(cycle+1)%170;
        if (cycle<82) {
            double angle=cycle*.064;
            approach(home.add(Math.sin(angle)*8,8,Math.cos(angle)*8),.54);
            if ((cycle==42 || cycle==71) && hasLineOfSight(target)) shoot(target);
        } else {
            if (cycle==82 || dive==null) {
                struck=false;
                dive=home.add(Mth.clamp(target.getX()-home.x,-12,12),.16,
                        Mth.clamp(target.getZ()-home.z,-12,12));
            }
            if (cycle<110) {
                approach(dive,.93);
                if (!struck && distanceToSqr(target)<14 && hasLineOfSight(target)) {
                    struck=true;
                    swing(InteractionHand.MAIN_HAND);
                    if (doHurtTarget(target)) target.knockback(.85,getX()-target.getX(),getZ()-target.getZ());
                }
            } else {
                // Three seconds grounded. Only turn and bite, leaving room to close the gap.
                approach(dive,.22);
                if (cycle==141 && distanceToSqr(target)<13 && hasLineOfSight(target)) {
                    swing(InteractionHand.MAIN_HAND);
                    doHurtTarget(target);
                }
            }
        }
        float yaw=(float)(Mth.atan2(target.getZ()-getZ(),target.getX()-getX())*180/Math.PI)-90;
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
    }

    private void approach(Vec3 goal,double speed) {
        Vec3 offset=goal.subtract(position());
        setDeltaMovement(offset.lengthSqr()<=speed*speed ? offset : offset.normalize().scale(speed));
    }

    private void shoot(LivingEntity target) {
        var arrow=new Arrow(level(),this,Items.ARROW.getDefaultInstance(),null);
        var aim=target.getEyePosition().subtract(arrow.position());
        arrow.pickup=AbstractArrow.Pickup.DISALLOWED;
        arrow.setBaseDamage(3.75);
        arrow.shoot(aim.x,aim.y+.04*aim.horizontalDistance(),aim.z,1.8f,2);
        level().addFreshEntity(arrow);
        playSound(SoundEvents.SKELETON_SHOOT,1,.7f);
    }

    void reset(BlockPos home) {
        cycle=0;
        setDeltaMovement(Vec3.ZERO);
        teleportTo(home.getX()+.5,home.getY()+.15,home.getZ()+.5);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setNoGravity(true);
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }
}
