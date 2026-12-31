package dev.theancientsouls.ecology.water;

import dev.theancientsouls.ecology.SpawnRefuge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Sharks commit to a straight attack. Piranhas close together and separate after contact. */
public final class Predator extends Monster {
    private static final EntityDataAccessor<Boolean> LUNGE=SynchedEntityData.defineId(Predator.class,EntityDataSerializers.BOOLEAN);
    private final boolean shark;
    private boolean secondPass;
    private int windup,run,rest,scan,roam;
    private Vec3 heading=Vec3.ZERO;
    private Entity lock;

    Predator(EntityType<? extends Predator> type,Level level,boolean shark) {
        super(type,level);
        this.shark=shark;
        xpReward=shark?9:2;
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(LUNGE,false);
    }
    public boolean shark() { return shark; }
    public boolean lunging() { return entityData.get(LUNGE); }
    private void lunge(boolean active) { entityData.set(LUNGE,active); }
    @Override public int getMaxSpawnClusterSize() { return shark?1:5; }
    @Override public boolean isPushedByFluid(FluidType type) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos at,float distance) { return false; }
    @Override protected boolean canRide(Entity mount) { return false; }
    @Override public boolean checkSpawnObstruction(LevelReader world) { return world.isUnobstructed(this); }
    @Override public float getWalkTargetValue(BlockPos at,LevelReader world) { return 0; }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(shark?1.3:.3); }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.COD_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.COD_DEATH; }

    static boolean waterBox(ServerLevel level,AABB box) {
        if (!level.getWorldBorder().isWithinBounds(box)) return false;
        var pos=new BlockPos.MutableBlockPos();
        for (int x=Mth.floor(box.minX+.001);x<=Mth.floor(box.maxX-.001);x++)
            for (int z=Mth.floor(box.minZ+.001);z<=Mth.floor(box.maxZ-.001);z++) {
                var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
                if (chunk==null) return false;
                for (int y=Mth.floor(box.minY+.001);y<=Mth.floor(box.maxY-.001);y++) {
                    var state=chunk.getBlockState(pos.set(x,y,z));
                    if (!state.getFluidState().is(FluidTags.WATER) || !state.getCollisionShape(level,pos).isEmpty()) return false;
                }
            }
        return true;
    }

    private boolean deep() {
        return shark && level().getBiome(blockPosition()).is(BiomeTags.IS_DEEP_OCEAN);
    }

    static boolean afloat(Entity craft) {
        var level=craft.level();
        var at=BlockPos.containing(craft.getX(),craft.getY()-.12,craft.getZ());
        return level.isLoaded(at) && level.getFluidState(at).is(FluidTags.WATER);
    }

    private Entity victim(Player p) {
        return p.getVehicle() instanceof Boat boat ? boat : p;
    }

    @Override public boolean canAttack(LivingEntity entity) {
        if (!(entity instanceof Player p) || !WaterPredators.eligible(p) || p.level()!=level() || !isAlive()
                || shark && SpawnRefuge.protects(this,p.blockPosition())
                || level().getDifficulty()==Difficulty.PEACEFUL || isAlliedTo(p) || !super.canAttack(p)) return false;
        if (p.isPassenger()) {
            if (!shark || !(p.getVehicle() instanceof Boat boat) || !boat.isAlive() || !afloat(boat)) return false;
        } else {
            var feet=p.blockPosition();
            if (!level().isLoaded(feet)) return false;
            var fluid=level().getFluidState(feet);
            if (!fluid.is(FluidTags.WATER) || p.getY()>=feet.getY()+fluid.getHeight(level(),feet)) return false;
        }
        int limit=shark?(deep()?24:17):10;
        return distanceToSqr(p)<=limit*limit;
    }

    private boolean visible(Entity entity) {
        var start=getEyePosition();
        var end=entity.getBoundingBox().getCenter();
        for (int x=Math.min(getBlockX(),entity.getBlockX())>>4;x<=Math.max(getBlockX(),entity.getBlockX())>>4;x++)
            for (int z=Math.min(getBlockZ(),entity.getBlockZ())>>4;z<=Math.max(getBlockZ(),entity.getBlockZ())>>4;z++)
                if (!level().getChunkSource().hasChunk(x,z)) return false;
        return level().clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this))
                .getType()==HitResult.Type.MISS;
    }

    private void steer(Vec3 direction,double speed,double blend) {
        var motion=getDeltaMovement().lerp(direction.scale(speed),blend);
        if (motion.horizontalDistanceSqr()>.0001) {
            setYRot((float)(-Mth.atan2(motion.x,motion.z)*Mth.RAD_TO_DEG));
            yBodyRot=getYRot();
            yHeadRot=yBodyRot;
            setXRot((float)(-Mth.atan2(motion.y,motion.horizontalDistance())*Mth.RAD_TO_DEG));
        }
        setDeltaMovement(motion);
    }

    private void settle(int delay) {
        rest=delay;
        secondPass=false;
        lock=null;
        run=windup=0;
        lunge(false);
        setDeltaMovement(getDeltaMovement().scale(.18));
    }

    private void patrol(ServerLevel level) {
        if (--roam<=0) {
            roam=24+random.nextInt(32);
            heading=new Vec3(random.nextDouble()-.5,random.nextDouble()*.26-.13,random.nextDouble()-.5).normalize();
            if (!shark) {
                // One neighbour query per patrol leg. Small groups turn towards their leading fish.
                var pack=level.getEntitiesOfClass(Predator.class,getBoundingBox().inflate(8),
                        fish->!fish.shark && fish.isAlive() && fish.getId()<getId());
                var lead=pack.stream().min(java.util.Comparator.comparingInt(Entity::getId)).orElse(null);
                if (lead!=null) {
                    if (distanceToSqr(lead)>4) heading=lead.position().subtract(position()).normalize();
                    if (lead.getTarget() instanceof Player p && canAttack(p) && visible(p)) setTarget(p);
                }
            }
        }
        steer(heading,.105,.23);
    }

    private void signal(ServerLevel level) {
        var pos=blockPosition();
        for (int y=0;y<10 && level.getFluidState(pos).is(FluidTags.WATER);y++) pos=pos.above();
        double top=level.isEmptyBlock(pos)?pos.getY():getEyeY();
        level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP,getX(),getEyeY(),getZ(),6,.25,.2,.25,.03);
        level.sendParticles(ParticleTypes.SPLASH,getX(),top,getZ(),12,.35,.08,.35,.05);
        if (windup==24) playSound(SoundEvents.PLAYER_SPLASH,1.45f,.65f);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        var level=(ServerLevel)level();
        if (rest>0) rest--;
        if (!level.getFluidState(blockPosition()).is(FluidTags.WATER)) {
            if (getTarget()!=null) { setTarget(null); settle(30); }
            return;
        }
        if (getTarget()==null && --scan<=0) {
            scan=10+random.nextInt(6);
            setTarget(level.getNearestPlayer(getX(),getY(),getZ(),shark?24:10,
                    p->p instanceof Player player && canAttack(player) && visible(victim(player))));
        }
        if (getTarget() instanceof Player p) hunt(level,p);
        else {
            if (lock!=null) settle(30);
            patrol(level);
        }
    }

    void hunt(ServerLevel level,Player p) {
        var target=victim(p);
        if (!canAttack(p) || !visible(target) || lock!=null && lock!=target) {
            setTarget(null);
            settle(25);
            return;
        }
        var aim=target instanceof Boat ? target.position().add(0,-.58,0) : target.position().add(0,.18,0);
        var gap=aim.subtract(getBoundingBox().getCenter());
        if (rest>0) {
            if (rest>14) steer(gap.normalize(),-.09,.21);
            else steer(new Vec3(-gap.z,0,gap.x).normalize(),.13,.23);
            return;
        }
        if (lock==null) {
            if (gap.lengthSqr()>(shark?81:5)) {
                steer(gap.normalize(),shark?.31:.225,.38);
                return;
            }
            lock=target;
            windup=shark?24:5;
        }
        if (windup>0) {
            if (shark && windup%5==4) signal(level);
            if (secondPass && windup==14) heading=gap.normalize();
            steer(gap.normalize(),secondPass?(windup>14?-.13:0):.06,.5);
            if (--windup==0) {
                if (!secondPass) heading=gap.normalize();
                run=shark?14:7;
                lunge(true);
            }
            return;
        }
        if (getBoundingBox().inflate(.32,.28,.32).intersects(target.getBoundingBox())) {
            if (target instanceof Boat boat) {
                boolean struck=boat.hurt(damageSources().mobAttack(this),3.5f);
                playSound(SoundEvents.PLAYER_SPLASH,1.2f,.83f);
                // The first hit cannot sink a pristine boat. Vanilla repairs 1 damage per tick.
                // Back off and telegraph a second pass, locking course 14 ticks before launch.
                if (struck && boat.isAlive() && !secondPass) {
                    secondPass=true;
                    windup=24;
                    run=0;
                    lunge(false);
                    setDeltaMovement(Vec3.ZERO);
                    return;
                }
            } else super.doHurtTarget(p);
            settle(shark?(deep()?48:68):32);
        } else if (--run<=0) settle(shark?58:25);
        else steer(heading,shark?.78:.38,1);
    }

    @Override public void travel(Vec3 input) {
        if (!isControlledByLocalInstance() || !(level() instanceof ServerLevel level)
                || !level.getFluidState(blockPosition()).is(FluidTags.WATER)) {
            super.travel(input);
            return;
        }
        var delta=getDeltaMovement();
        if (!waterBox(level,getBoundingBox().move(delta))) {
            delta=delta.multiply(1,0,1);
            if (!waterBox(level,getBoundingBox().move(delta))) {
                setDeltaMovement(Vec3.ZERO);
                roam=0;
                if (lunging()) settle(25);
                return;
            }
        }
        move(MoverType.SELF,delta);
        setDeltaMovement(delta.scale(.88));
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Recovery",Math.max(rest,lock==null?0:25));
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        settle(Math.clamp(tag.getInt("Recovery"),0,68));
    }
}
