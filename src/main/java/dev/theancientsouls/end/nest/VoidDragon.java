package dev.theancientsouls.end.nest;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.ThreatLedger;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Wild dragons idle at the roost. Their attacks have no projectile or block interaction outside the territory. */
public final class VoidDragon extends Monster {
    private static final EntityDataAccessor<Byte> POSTURE=SynchedEntityData.defineId(VoidDragon.class,EntityDataSerializers.BYTE);
    private final boolean ancient;
    private final Set<ServerPlayer> watchers=new HashSet<>();
    private final ServerBossEvent bar;
    private int cycle;
    private boolean struck;
    private Vec3 aim;

    VoidDragon(EntityType<? extends VoidDragon> type,Level level,boolean ancient) {
        super(type,level);
        this.ancient=ancient;
        bar=ancient && !level.isClientSide ? new ServerBossEvent(getDisplayName(),BossEvent.BossBarColor.PURPLE,
                BossEvent.BossBarOverlay.PROGRESS) : null;
        xpReward=ancient?65:18;
        mark();
    }

    private void mark() {
        setNoGravity(true);
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        if (ancient) getPersistentData().putBoolean(MOD_ID+":boss",true);
    }

    static AttributeSupplier attributes(boolean ancient) {
        return createMonsterAttributes().add(Attributes.MAX_HEALTH,ancient?260:82)
                .add(Attributes.ATTACK_DAMAGE,ancient?15:9).add(Attributes.ARMOR,ancient?14:7)
                .add(Attributes.MOVEMENT_SPEED,.3).add(Attributes.FOLLOW_RANGE,36)
                .add(Attributes.KNOCKBACK_RESISTANCE,.85).build();
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(POSTURE,(byte)0);
    }

    public boolean ancient() { return ancient; }
    public boolean flying() { return entityData.get(POSTURE)!=0; }
    public boolean breathing() { return entityData.get(POSTURE)==2; }
    BlockPos home() { return BlockPos.of(getPersistentData().getLong(NestClaims.HOME)); }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean causeFallDamage(float distance,float multiplier,DamageSource source) { return false; }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(6,4,6); }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.ENDER_DRAGON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.ENDER_DRAGON_DEATH; }

    boolean inside(Vec3 pos) {
        var relative=pos.subtract(home().getBottomCenter());
        int range=ancient?28:20;
        return relative.y>=-6 && relative.y<=17 && relative.horizontalDistanceSqr()<=range*range;
    }

    @Override public boolean canAttack(LivingEntity victim) {
        return victim instanceof Player p && p.isAlive() && !p.isSpectator() && !p.isCreative() && !isAlliedTo(p)
                && p.level()==level() && level().getDifficulty()!=Difficulty.PEACEFUL && inside(p.position())
                && super.canAttack(victim);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (level().isClientSide || !isAlive() || level().getDifficulty()==Difficulty.PEACEFUL
                || source.getEntity() instanceof VoidDragon) return false;
        boolean result=super.hurt(source,amount);
        if (result && isAlive() && source.getEntity() instanceof Player player) {
            BossRecovery.interrupt(this);
            if (canAttack(player)) setTarget(player);
        }
        return result;
    }

    @Override public void travel(Vec3 input) {
        if (level() instanceof ServerLevel && isAlive()) move(MoverType.SELF,getDeltaMovement());
        else super.travel(input);
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel server && isAlive()) {
            var base=home();
            if (level().dimension()!=Level.END || !VoidNests.outer(base)) { discard(); return; }
            if (!inside(position())) {
                teleportTo(base.getX()+.5,base.getY()+1,base.getZ()+.5);
                setDeltaMovement(Vec3.ZERO);
                setTarget(null);
                cycle=0;
            }
            if (!isNoAi()) update(server,base);
            if (bar!=null && tickCount%5==0) {
                bar.setProgress(Math.clamp(getHealth()/getMaxHealth(),0f,1f));
                for (var p:watchers) {
                    if (getTarget()!=null && canAttack(p)) bar.addPlayer(p);
                    else bar.removePlayer(p);
                }
            }
        }
        super.tick();
    }

    private void update(ServerLevel level,BlockPos base) {
        var origin=base.getBottomCenter();
        if (getTarget()!=null && !canAttack(getTarget())) setTarget(null);
        if (getTarget()==null && tickCount%10==0 && level.getDifficulty()!=Difficulty.PEACEFUL)
            setTarget(level.getNearestPlayer(base.getX()+.5,base.getY(),base.getZ()+.5,23,
                    e->e instanceof Player p && NestClaims.nearby(p.position(),base,ancient)
                            && canAttack(p) && hasLineOfSight(p)));
        var target=getTarget();
        if (target==null) {
            cycle=0;
            aim=null;
            entityData.set(POSTURE,(byte)(distanceToSqr(origin)>1?1:0));
            approach(origin.add(0,.15,0),.48);
            if (BossRecovery.rest(this)) ThreatLedger.resetEncounter(this);
            return;
        }
        BossRecovery.interrupt(this);
        cycle=(cycle+1)%160;
        var direction=target.position().subtract(position());
        float yaw=(float)(Mth.atan2(direction.z,direction.x)*180/Math.PI)-90;
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
        entityData.set(POSTURE,(byte)(cycle>=116?0:cycle>=40 && cycle<=64?2:1));
        if (cycle<40) {
            double speed=cycle*.067;
            double r=ancient?10:7;
            approach(origin.add(r*Math.sin(speed),ancient?9:7,r*Math.cos(speed)),.62);
        } else if (cycle<=64) {
            setDeltaMovement(Vec3.ZERO);
            if (cycle==40 || aim==null) {
                aim=target.getEyePosition();
                playSound(SoundEvents.ENDER_DRAGON_GROWL,.75f,ancient?.7f:1.15f);
            }
            if ((cycle&1)==0) breath(level,cycle==64);
        } else if (cycle<=115) {
            if (cycle==65 || aim==null) {
                var offset=target.position().subtract(origin).multiply(1,0,1);
                aim=origin.add(offset.normalize().scale(Math.min(offset.length(),ancient?12:8))).add(0,.2,0);
                struck=false;
            }
            approach(aim,ancient?.97:.81);
            if (!struck && distanceToSqr(target)<17 && hasLineOfSight(target)) {
                struck=true;
                bite(target);
            }
        } else {
            // A grounded recovery window lets melee fighters punish each missed dive.
            setDeltaMovement(Vec3.ZERO);
            if (cycle==137 && distanceToSqr(target)<17 && hasLineOfSight(target)) bite(target);
            if (ancient && cycle==150) {
                level.sendParticles(ParticleTypes.DRAGON_BREATH,getX(),getY()+.4,getZ(),56,3,.2,3,.02);
                for (var p:level.players()) if (canAttack(p) && distanceToSqr(p)<36 && hasLineOfSight(p))
                    p.knockback(1.1,getX()-p.getX(),getZ()-p.getZ());
            }
        }
    }

    private void bite(LivingEntity target) {
        swing(InteractionHand.MAIN_HAND);
        doHurtTarget(target);
    }

    private void approach(Vec3 destination,double speed) {
        var delta=destination.subtract(position());
        setDeltaMovement(delta.lengthSqr()<=speed*speed ? delta : delta.normalize().scale(speed));
    }

    private void breath(ServerLevel level,boolean release) {
        var mouth=getEyePosition();
        var ray=aim.subtract(mouth);
        var hit=level.clip(new net.minecraft.world.level.ClipContext(mouth,aim,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,this));
        if (hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS) ray=hit.getLocation().subtract(mouth);
        int steps=Math.max(1,(int)Math.ceil(ray.length()*.8));
        for (int i=1;i<=steps;i++) {
            var pos=mouth.add(ray.scale((double)i/steps));
            level.sendParticles(ParticleTypes.DRAGON_BREATH,pos.x,pos.y,pos.z,release?6:1,.12,.12,.12,.004);
        }
        if (!release || ray.lengthSqr()<.01) return;
        for (var player:level.players()) {
            if (!canAttack(player) || !hasLineOfSight(player)) continue;
            var delta=player.getEyePosition().subtract(mouth);
            double along=Mth.clamp(ray.dot(delta)/ray.lengthSqr(),0,1);
            if (delta.distanceToSqr(ray.scale(along))>(ancient?3.25:1.7)) continue;
            if (player.hurt(damageSources().mobAttack(this),(float)getAttributeValue(Attributes.ATTACK_DAMAGE)*.75f))
                player.addEffect(new MobEffectInstance(MobEffects.LEVITATION,ancient?45:24),this);
        }
    }

    @Override public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        if (bar!=null) watchers.add(player);
    }
    @Override public void stopSeenByPlayer(ServerPlayer player) {
        if (bar!=null) { watchers.remove(player); bar.removePlayer(player); }
        super.stopSeenByPlayer(player);
    }
    @Override public void onRemovedFromLevel() {
        if (bar!=null) bar.removeAllPlayers();
        watchers.clear();
        super.onRemovedFromLevel();
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        mark();
    }
}
