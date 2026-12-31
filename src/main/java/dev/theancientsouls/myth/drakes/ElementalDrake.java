package dev.theancientsouls.myth.drakes;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.ecology.MythAge;
import dev.theancientsouls.ecology.SpawnRefuge;
import dev.theancientsouls.expedition.ThreatLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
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
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** No wild entity type changes on maturation. Elder powers depend exclusively on the registered type. */
public final class ElementalDrake extends Monster {
    private static final EntityDataAccessor<Boolean> BABY=SynchedEntityData.defineId(ElementalDrake.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> PRIMED=SynchedEntityData.defineId(ElementalDrake.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> FLIGHT=SynchedEntityData.defineId(ElementalDrake.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDimensions YOUNG=EntityDimensions.scalable(2.35f,1.95f).withEyeHeight(1.52f);
    private final int element;
    private final boolean elder;
    private final MythAge age=new MythAge();
    private final ServerBossEvent bar;
    private BlockPos home;
    private int time,idle;
    private Vec3 strike=Vec3.ZERO;

    ElementalDrake(EntityType<? extends ElementalDrake> type,Level level,int element,boolean elder) {
        super(type,level);
        this.element=element;
        this.elder=elder;
        xpReward=elder?75:22;
        getPersistentData().putBoolean(Elites.ELITE,true);
        bar=elder && !level.isClientSide ? new ServerBossEvent(getDisplayName(),switch (element) {
            case 0 -> BossEvent.BossBarColor.RED;
            case 1 -> BossEvent.BossBarColor.BLUE;
            default -> BossEvent.BossBarColor.YELLOW;
        },BossEvent.BossBarOverlay.PROGRESS) : null;
    }
    static AttributeSupplier attributes(boolean elder) {
        return createMonsterAttributes().add(Attributes.MAX_HEALTH,elder?240:80)
                .add(Attributes.ARMOR,elder?11:6).add(Attributes.ATTACK_DAMAGE,elder?14:9)
                .add(Attributes.MOVEMENT_SPEED,.26).add(Attributes.FOLLOW_RANGE,32).add(Attributes.STEP_HEIGHT,1.25)
                .add(Attributes.KNOCKBACK_RESISTANCE,elder?.9:.55).build();
    }

    public int element() { return element; }
    public boolean elder() { return elder; }
    public boolean airborne() { return entityData.get(FLIGHT); }
    public boolean primed() { return entityData.get(PRIMED); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(BABY,false);
        data.define(PRIMED,false);
        data.define(FLIGHT,false);
    }

    @Override public boolean isBaby() { return entityData.get(BABY); }
    @Override public void setBaby(boolean baby) {
        if (elder || !age.change(this,BABY,baby)) return;
        float ratio=getHealth()/getMaxHealth();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(baby?40:80);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(baby?5:9);
        getAttribute(Attributes.ARMOR).setBaseValue(baby?4:6);
        setHealth(ratio*getMaxHealth());
        xpReward=baby?12:22;
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BABY.equals(key)) refreshDimensions();
    }
    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        return isBaby()?YOUNG:getType().getDimensions();
    }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(isBaby()?2:5); }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean causeFallDamage(float distance,float multiplier,net.minecraft.world.damagesource.DamageSource source) { return false; }

    public void bind(BlockPos center) {
        home=center.immutable();
        restrictTo(home,24);
        setPersistenceRequired();
    }

    @Override public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        if (bar!=null) bar.addPlayer(p);
    }
    @Override public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        if (bar!=null) bar.removePlayer(p);
    }
    @Override public void tick() {
        super.tick();
        if (!level().isClientSide && isAlive()) {
            if (!elder) age.tick(this,()->onGround() && !airborne());
            if (bar!=null) {
                bar.setVisible(getTarget()!=null);
                bar.setProgress(getHealth()/getMaxHealth());
            }
        }
    }

    @Override public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && (!(target instanceof Player) || !SpawnRefuge.protects(this, target.blockPosition()));
    }

    private boolean inDen(Player player) {
        return player.isAlive() && !player.isCreative() && !player.isSpectator()
                && home.closerToCenterThan(player.position(),elder?30:21) && canAttack(player);
    }

    private void air(boolean value) {
        if (airborne()!=value) {
            entityData.set(FLIGHT,value);
            setNoGravity(value);
            if (value) getNavigation().stop();
            else setDeltaMovement(Vec3.ZERO);
        }
    }
    private void reset(ServerLevel level) {
        air(false);
        getNavigation().stop();
        entityData.set(PRIMED,false);
        time=0;
        setTarget(null);
        if (!elder) ThreatLedger.resetEncounter(this);
        var offset=home.getBottomCenter().subtract(position());
        if (level.hasChunkAt(home) && level.noCollision(this,getBoundingBox().move(offset)))
            teleportTo(home.getX()+.5,home.getY(),home.getZ()+.5);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        var world=(ServerLevel)level();
        if (home==null) bind(blockPosition());
        if (!home.closerToCenterThan(position(),34)) {
            reset(world);
            if (elder && BossRecovery.rest(this)) ThreatLedger.resetEncounter(this);
            return;
        }
        if (!(getTarget() instanceof Player current) || !inDen(current)) {
            setTarget(null);
            if (tickCount%10==0) setTarget(world.getNearestPlayer(getX(),getY(),getZ(),32,
                    e->e instanceof Player p && inDen(p) && hasLineOfSight(p)));
        }
        if (!(getTarget() instanceof Player player)) {
            air(false);
            entityData.set(PRIMED,false);
            time=0;
            if (++idle==120) reset(world);
            if (elder && BossRecovery.rest(this)) ThreatLedger.resetEncounter(this);
            if (tickCount%30==0 && !home.closerToCenterThan(position(),3))
                getNavigation().moveTo(home.getX()+.5,home.getY(),home.getZ()+.5,1);
            return;
        }
        idle=0;
        if (elder) BossRecovery.interrupt(this);
        getLookControl().setLookAt(player,25,25);
        if (time<48) {
            if (time%10==0) getNavigation().moveTo(player,1.14);
            if (time%24==12 && distanceToSqr(player)<(isBaby()?8:19) && hasLineOfSight(player)) {
                swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                doHurtTarget(player);
            }
        } else if (time<=75) {
            getNavigation().stop();
            if (time==48) lock(player);
            if (time%3==0) warn(world,false);
            if (time==75) release(world,false);
        } else if (time>=93 && time<=130) {
            if (time==93) air(world.noCollision(this,getBoundingBox().move(0,1,0)));
            if (airborne()) {
                var direction=player.position().subtract(position()).multiply(1,0,1).normalize();
                var velocity=time<108?new Vec3(0,.31,0):direction.scale(.45).add(0,-.19,0);
                if (home.closerToCenterThan(position().add(velocity),24)
                        && world.noCollision(this,getBoundingBox().expandTowards(velocity))) setDeltaMovement(velocity);
                else air(false);
            }
        } else if (time==131) {
            air(false);
            if (elder) lock(player);
        } else if (elder && time>131 && time<=165) {
            if (time%3==0) warn(world,true);
            if (time==165) release(world,true);
        }
        if (++time>=(elder?188:144)) time=0;
    }

    private void lock(Player target) {
        strike=target.position().add(0,.35,0);
        entityData.set(PRIMED,true);
        playSound(SoundEvents.ENDER_DRAGON_GROWL,1.5f,elder?.7f:1.2f);
    }

    // Three readable safe zones: fire's inner eye, frost's diagonals and the gaps between storm pillars.
    static boolean affected(int element,Vec3 delta,boolean special) {
        double distance=delta.horizontalDistanceSqr();
        if (Math.abs(delta.y)>3 || distance>7*7) return false;
        if (!special) return distance<=2.4*2.4;
        return switch (element) {
            case 0 -> distance>=2*2 && distance<=6*6;
            case 1 -> Math.min(Math.abs(delta.x),Math.abs(delta.z))<=1.25;
            default -> distance<=2.25 || Math.pow(Math.abs(delta.x)-3,2)+Math.pow(Math.abs(delta.z)-3,2)<=2.25;
        };
    }
    private ParticleOptions spark() {
        return element==0?ParticleTypes.FLAME:element==1?ParticleTypes.SNOWFLAKE:ParticleTypes.ELECTRIC_SPARK;
    }
    private void warn(ServerLevel level,boolean special) {
        int radius=special?7:2;
        for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++) {
            if (!affected(element,new Vec3(x,0,z),special) || ((x+z+time)&1)!=0) continue;
            level.sendParticles(spark(),strike.x+x,strike.y,strike.z+z,1,.08,.12,.08,.02);
        }
    }
    private void release(ServerLevel level,boolean special) {
        entityData.set(PRIMED,false);
        var eyes=getEyePosition();
        if (level.clip(new ClipContext(eyes,strike,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this))
                .getType()!=HitResult.Type.MISS) return;
        for (int i=0;i<24;i++) {
            var at=eyes.lerp(strike,i/24d);
            level.sendParticles(spark(),at.x,at.y,at.z,2,.15,.1,.15,.05);
        }
        playSound(element==2?SoundEvents.TRIDENT_THUNDER.value():SoundEvents.ENDER_DRAGON_SHOOT,1,1);
        for (var p:level.getEntitiesOfClass(Player.class,new AABB(strike,strike).inflate(8),this::inDen)) {
            if (!affected(element,p.position().subtract(strike),special) || !hasLineOfSight(p)) continue;
            if (!p.hurt(damageSources().mobAttack(this),(special?16:elder?12:isBaby()?5:8))) continue;
            if (element==0) p.igniteForSeconds(3);
            else p.addEffect(new MobEffectInstance(element==1?MobEffects.MOVEMENT_SLOWDOWN:MobEffects.WEAKNESS,
                    special?80:40,element==1?1:0),this);
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home!=null) tag.putLong("Roost",home.asLong());
        if (!elder) age.save(tag);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Roost")) bind(BlockPos.of(tag.getLong("Roost")));
        if (!elder) age.load(this,tag);
        setNoGravity(false);
    }
}
