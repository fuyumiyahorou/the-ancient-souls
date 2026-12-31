package dev.theancientsouls.infernal.wild;

import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The resident, its complete swept hitbox and its attacks stay in the lair's own chunk. */
public final class WildGuardian extends Monster {
    private static final EntityDataAccessor<Integer> BEAT=SynchedEntityData.defineId(
            WildGuardian.class,EntityDataSerializers.INT);
    // Leave one solid block of margin even for the largest collision sweep.
    private static final double LIMIT=5.1;
    public final Kind kind;
    private BlockPos home;
    private Vec3 aim=Vec3.ZERO;
    private boolean struck;
    private int returning;

    WildGuardian(EntityType<? extends WildGuardian> type,Level level,Kind kind) {
        super(type,level);
        this.kind=kind;
        xpReward=18;
        setNoGravity(kind!=Kind.BASIN);
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }

    void bind(BlockPos home) {
        if (!WildFeature.centered(home)) throw new IllegalArgumentException("Lair outside its central column");
        this.home=home.immutable();
        restrictTo(home,6);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BEAT,0);
    }

    public int beat() { return entityData.get(BEAT); }
    void pose(int tick) { entityData.set(BEAT,tick); }

    public boolean inside(Vec3 point) {
        if (home==null) return false;
        var d=point.subtract(home.getBottomCenter());
        return d.y>=-.75 && d.y<=5 && d.horizontalDistanceSqr()<=6.5*6.5;
    }

    @Override public boolean canAttack(LivingEntity target) {
        return target instanceof Player player && player.level()==level() && player.isAlive() && !player.isRemoved()
                && !player.isCreative() && !player.isSpectator() && !player.isAlliedTo(this)
                && inside(position()) && inside(player.position()) && super.canAttack(player);
    }

    @Override public void setTarget(LivingEntity target) {
        if (target!=getTarget()) {
            pose(0);
            aim=Vec3.ZERO;
            struck=false;
        }
        super.setTarget(canAttack(target)?target:null);
    }

    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float fallDistance) { return false; }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) {
        return kind==Kind.BONE?SoundEvents.SKELETON_HURT:SoundEvents.IRON_GOLEM_HURT;
    }
    @Override protected SoundEvent getDeathSound() {
        return kind==Kind.BONE?SoundEvents.SKELETON_DEATH:SoundEvents.RAVAGER_DEATH;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home!=null) tag.putLong("LairHome",home.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        home=null;
        if (tag.contains("LairHome",Tag.TAG_LONG)) {
            var at=BlockPos.of(tag.getLong("LairHome"));
            if (WildFeature.centered(at) && !level().isOutsideBuildHeight(at)) bind(at);
        }
        setTarget(null);
        pose(0);
        setDeltaMovement(Vec3.ZERO);
        setNoGravity(kind!=Kind.BASIN);
        setPersistenceRequired();
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel server) {
            if (home==null || level().dimension()!=Level.NETHER || !sameChunk()) {
                discard();
                return;
            }
            if (!inside(position())) {
                setTarget(null);
                setDeltaMovement(Vec3.ZERO);
                setPos(home.getBottomCenter());
            }
            if (isAlive() && !isNoAi()) {
                if (getTarget()==null && tickCount%6==0 && server.getDifficulty()!=Difficulty.PEACEFUL) {
                    Player nearest=null;
                    double range=Double.MAX_VALUE;
                    for (var p:server.players()) {
                        if (!canAttack(p) || distanceToSqr(p)>=range || !hasLineOfSight(p)) continue;
                        nearest=p;
                        range=distanceToSqr(p);
                    }
                    if (nearest!=null) setTarget(nearest);
                }
                advance();
            }
        }
        super.tick();
    }

    private boolean sameChunk() {
        return home.getX()>>4==blockPosition().getX()>>4 && home.getZ()>>4==blockPosition().getZ()>>4;
    }

    @Override public void move(MoverType type,Vec3 motion) {
        if (home!=null && !level().isClientSide && sameChunk()) {
            var delta=position().add(motion).subtract(home.getBottomCenter());
            double radial=delta.horizontalDistance();
            double scale=radial>LIMIT?LIMIT/radial:1;
            motion=home.getBottomCenter().add(delta.x*scale,Math.clamp(delta.y,-.5,4.5),delta.z*scale)
                    .subtract(position());
        }
        super.move(type,motion);
    }

    @Override public void travel(Vec3 input) {
        if (kind!=Kind.BASIN && !level().isClientSide && isAlive()) move(MoverType.SELF,getDeltaMovement());
        else super.travel(input);
    }

    private void approach(Vec3 point,double speed) {
        var delta=point.subtract(position());
        if (kind==Kind.BASIN) delta=delta.multiply(1,0,1);
        if (delta.lengthSqr()>speed*speed) delta=delta.normalize().scale(speed);
        setDeltaMovement(delta.x,kind==Kind.BASIN?getDeltaMovement().y:delta.y,delta.z);
    }

    private void face(Vec3 point) {
        var delta=point.subtract(position());
        if (delta.horizontalDistanceSqr()<.001) return;
        float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    void advance() {
        if (!(getTarget() instanceof Player target) || !canAttack(target)
                || level().getDifficulty()==Difficulty.PEACEFUL || !hasLineOfSight(target)) {
            if (getTarget()!=null) setTarget(null);
            var rest=home.getBottomCenter().add(0,kind==Kind.BONE?1.2:kind==Kind.LAVA?.25:0,0);
            if (position().distanceToSqr(rest)>.4) {
                face(rest);
                approach(rest,.23);
                if (++returning>=100 && sameChunk()) {
                    returning=0;
                    var destination=getBoundingBox().move(rest.subtract(position()));
                    if (level().noCollision(this,destination) && !level().containsAnyLiquid(destination)) {
                        setPos(rest);
                        setDeltaMovement(Vec3.ZERO);
                    }
                }
            } else {
                returning=0;
                approach(rest,.13);
            }
            return;
        }
        returning=0;
        int t=beat()+1;
        switch (kind) {
            case BONE -> dive(target,t);
            case LAVA -> breathe(target,t);
            case BASIN -> quake(target,t);
        }
    }

    private boolean hit(Player target,float scale) {
        return canAttack(target) && hasLineOfSight(target)
                && target.hurt(damageSources().mobAttack(this),(float)getAttributeValue(Attributes.ATTACK_DAMAGE)*scale);
    }

    private void dive(Player target,int t) {
        if (t<38) {
            face(target.position());
            double angle=t*.095;
            approach(home.getBottomCenter().add(3.3*Math.sin(angle),3.65,3.3*Math.cos(angle)),.34);
        } else if (t<58) {
            if (t==38) {
                aim=target.position().add(0,.18,0);
                struck=false;
                playSound(SoundEvents.SKELETON_AMBIENT,.95f,.64f);
            }
            face(aim);
            approach(aim,.57);
            if (!struck && distanceToSqr(target)<3.6) {
                struck=true;
                hit(target,1.35f);
            }
        } else approach(position().multiply(1,0,1).add(0,home.getY()+.12,0),.20);
        pose(t>=84?0:t);
    }

    private void breathe(Player target,int t) {
        if (t<=28) {
            face(target.position());
            approach(distanceToSqr(target)>16?target.position().add(0,.45,0):position(),.19);
            if (t==28) {
                aim=target.position().subtract(position()).multiply(1,0,1).normalize();
                playSound(SoundEvents.BLAZE_SHOOT,1,.68f);
            }
        } else {
            approach(position(),0);
            if (t<=50) {
                var delta=target.position().subtract(position());
                if (t%3==0 && level() instanceof ServerLevel server) {
                    var flame=position().add(aim.scale(1.55)).add(0,1,0);
                    server.sendParticles(ParticleTypes.FLAME,flame.x,flame.y,flame.z,0,aim.x,0,aim.z,.23);
                }
                if (t%11==8 && delta.horizontalDistanceSqr()<5.5*5.5 && Math.abs(delta.y)<2.4
                        && delta.multiply(1,0,1).normalize().dot(aim)>.84 && hit(target,.72f))
                    target.igniteForSeconds(3);
            }
        }
        pose(t>=70?0:t);
    }

    private void quake(Player target,int t) {
        if (t<34) {
            face(target.position());
            approach(distanceToSqr(target)>3?target.position():position(),.155);
        } else {
            approach(position(),0);
            if (t==47) {
                playSound(SoundEvents.ANVIL_LAND,.85f,.55f);
                if (distanceToSqr(target)<4*4 && Math.abs(target.getY()-getY())<.8
                        && hit(target,1f)) {
                    target.knockback(.9,getX()-target.getX(),getZ()-target.getZ());
                    target.hurtMarked=true;
                }
            }
        }
        pose(t>=68?0:t);
    }
}
