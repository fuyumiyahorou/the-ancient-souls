package dev.theancientsouls.ecology.land;

import dev.theancientsouls.ecology.land.LandPredators.Kind;
import dev.theancientsouls.ecology.SpawnRefuge;
import dev.theancientsouls.ecology.ThreatAlerts;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.land.LandPredators.Kind.*;

/** Telegraph attacks in a fixed direction. All impacts require fresh sight. */
public final class LandPredator extends Monster {
    private static final EntityDataAccessor<Byte> POSTURE=SynchedEntityData.defineId(
            LandPredator.class,EntityDataSerializers.BYTE);
    // Keep the original low five bits and prime bit wire compatible. 31 is outside every attack.
    private static final int PRIME=32, RELENTLESS=64, COMBO=128, RECOVERY=31;
    public final Kind kind;
    private int rest,pathDelay;
    private BlockPos footstep;
    private UUID walkerId;
    private int searchAge,listenDelay;
    private Vec3 direction=Vec3.ZERO;

    LandPredator(EntityType<? extends LandPredator> type,Level level,Kind kind) {
        super(type,level);
        this.kind=kind;
        xpReward=5;
        if (kind!=PLANT) goalSelector.addGoal(0,new FloatGoal(this));
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(POSTURE,(byte)0);
    }

    @Override protected Component getTypeName() {
        if (relentless()) return Component.translatable(getType().getDescriptionId()+".relentless");
        return prime()?Component.translatable(getType().getDescriptionId()+".prime"):super.getTypeName();
    }

    public boolean prime() { return (entityData.get(POSTURE)&PRIME)!=0; }
    public boolean relentless() { return (entityData.get(POSTURE)&RELENTLESS)!=0; }
    public boolean combo() { return (entityData.get(POSTURE)&COMBO)!=0; }
    public boolean recovering() { return (entityData.get(POSTURE)&31)==RECOVERY; }
    public int pose() { return recovering()?0:entityData.get(POSTURE)&31; }
    void pose(int age) { entityData.set(POSTURE,(byte)((entityData.get(POSTURE)&~31)|age)); }

    public void becomeRelentless() {
        if (!kind.hasRelentless()) return;
        mature();
        entityData.set(POSTURE,(byte)(entityData.get(POSTURE)|RELENTLESS));
    }

    void mature() {
        if (prime()) return;
        entityData.set(POSTURE,(byte)(entityData.get(POSTURE)|PRIME));
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(kind.health+8);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(kind.power+1);
        setHealth(getMaxHealth());
        xpReward=9;
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) {
        return switch (kind) {
            case HOUND -> SoundEvents.WOLF_HURT;
            case SCORPION -> SoundEvents.SPIDER_HURT;
            case PLANT -> SoundEvents.GRASS_HIT;
            case BOAR -> SoundEvents.PIG_HURT;
            case BEETLE -> SoundEvents.SILVERFISH_HURT;
            case LIZARD -> SoundEvents.FOX_HURT;
        };
    }
    @Override protected SoundEvent getDeathSound() {
        return switch (kind) {
            case HOUND -> SoundEvents.WOLF_DEATH;
            case SCORPION -> SoundEvents.SPIDER_DEATH;
            case PLANT -> SoundEvents.GRASS_BREAK;
            case BOAR -> SoundEvents.PIG_DEATH;
            case BEETLE -> SoundEvents.SILVERFISH_DEATH;
            case LIZARD -> SoundEvents.FOX_DEATH;
        };
    }

    @Override public boolean isPushable() { return kind!=PLANT && super.isPushable(); }
    @Override public boolean canRide(Entity vehicle) { return kind!=PLANT && super.canRide(vehicle); }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float fallDistance) { return false; }
    @Override public int getMaxSpawnClusterSize() { return 1; }
    // PathfinderMob.checkSpawnRules rejects Monster's negative walk score in daylight.
    // LandPredators.ground separately checks open terrain and artificial block light.
    @Override public float getWalkTargetValue(BlockPos pos,LevelReader level) { return 0; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("LandPrime",prime());
        tag.putBoolean("LandRelentless",relentless());
        tag.putInt("LandRest",rest);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        // Health and base damage are already restored by vanilla. Reload never rerolls an encounter.
        boolean prime=tag.getBoolean("LandPrime");
        int form=prime?PRIME:0;
        if (prime && kind.hasRelentless() && tag.getBoolean("LandRelentless")) form|=RELENTLESS;
        xpReward=prime?9:5;
        rest=Math.clamp(tag.getInt("LandRest"),0,90);
        entityData.set(POSTURE,(byte)(form|(rest>0?RECOVERY:0)));
        direction=Vec3.ZERO;
        footstep=null;
        walkerId=null;
    }

    @Override public boolean canAttack(LivingEntity other) {
        return other instanceof Player player && player.level()==level() && player.isAlive()
                && !player.isRemoved() && !player.isCreative() && !player.isSpectator()
                && level().getDifficulty()!=Difficulty.PEACEFUL && super.canAttack(player)
                && !SpawnRefuge.protects(this,player.blockPosition());
    }

    double reach() {
        return switch (kind) {
            case HOUND -> 1.55;
            case SCORPION -> 1.42;
            case PLANT -> prime()?3:2.45;
            case BOAR -> 1.68;
            case BEETLE -> 1.52;
            case LIZARD -> prime()?7:6;
        };
    }

    double range(boolean night,boolean sneaking) {
        if (kind==PLANT) return sneaking?1.25:reach();
        if (sneaking) return kind==HOUND?10:5;
        int base=!night && kind==SCORPION && getSpawnType()==MobSpawnType.NATURAL?31:kind.range;
        return base+(night?4:0)+(prime()?2:0);
    }

    private boolean visible(Player player,double radius) {
        if (!canAttack(player) || distanceToSqr(player)>radius*radius) return false;
        if (level() instanceof ServerLevel server) {
            var chunks=server.getChunkSource();
            for (int x=Math.min(getBlockX(),player.getBlockX())>>4;x<=Math.max(getBlockX(),player.getBlockX())>>4;x++)
                for (int z=Math.min(getBlockZ(),player.getBlockZ())>>4;z<=Math.max(getBlockZ(),player.getBlockZ())>>4;z++)
                    if (chunks.getChunkNow(x,z)==null) return false;
        }
        return hasLineOfSight(player);
    }

    private void acquire(ServerLevel server,boolean night) {

        boolean listen=kind==HOUND && !night && listenDelay==0 && (tickCount+getId())%24==0
                && getSpawnType()==MobSpawnType.NATURAL && server.dimension()==Level.OVERWORLD
                && server.getDifficulty()!=Difficulty.PEACEFUL && server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                && !SpawnRefuge.protects(server,blockPosition())
                && LandPredators.habitat(server.getBiome(blockPosition()),false,false)==LandPredators.Habitat.WOOD;
        acquire(server.players(),night,listen);
    }

    void acquire(Iterable<? extends Player> players,boolean night,boolean listen) {
        Player nearest=null,heard=null;
        double soundRange=28*28;
        double best=Double.MAX_VALUE;
        for (var player:players) {
            double distance=distanceToSqr(player);
            if (distance>=best) continue;
            if (!visible(player,range(night,player.isShiftKeyDown()))) {
                if (listen && distance<soundRange && audible(player)) {
                    soundRange=distance;
                    heard=player;
                }
                continue;
            }
            nearest=player;
            best=distanceToSqr(player);
        }
        if (nearest!=null) {
            setTarget(nearest);
            if (!night && kind!=PLANT && getTarget()==nearest && getSpawnType()==MobSpawnType.NATURAL
                    && best>25) ThreatAlerts.spotted(this,nearest);
        }
        else if (heard!=null) warn(heard);
    }

    public boolean investigating(Player listener) {
        return footstep!=null && listener.level()==level() && listener.getUUID().equals(walkerId);
    }

    boolean audible(Player player) {
        return listenDelay==0 && player.onGround() && !player.isShiftKeyDown() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isInWater() && Math.abs(getY()-player.getY())<=5
                && player.getKnownMovement().horizontalDistanceSqr()>=.0025 && canAttack(player)
                && !SpawnRefuge.protects(level(),player.blockPosition());
    }

    // Remember a single location, never the hidden player. Sight always takes priority.
    private void warn(Player walker) {
        footstep=walker.blockPosition().immutable();
        searchAge=0;
        listenDelay=240;
        walkerId=walker.getUUID();
        ThreatAlerts.footsteps(this,walker);
    }

    void investigate(ServerLevel server,boolean night) {
        if (listenDelay>0) listenDelay--;
        if (footstep==null) return;
        if (night || server.getDifficulty()==Difficulty.PEACEFUL
                || !server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || SpawnRefuge.protects(server,blockPosition()) || SpawnRefuge.protects(server,footstep)
                || !server.hasChunkAt(footstep) || ++searchAge>120) {
            footstep=null;
            getNavigation().stop();
            return;
        }
        if (searchAge<20) {
            getLookControl().setLookAt(footstep.getX()+.5,footstep.getY()+.5,footstep.getZ()+.5);
        } else if (searchAge==20) {
            // PathNavigation.createPath(BlockPos, ...) builds a follow-range + 8 region.
            int radius=(int)Math.ceil(getAttributeValue(Attributes.FOLLOW_RANGE))+8;
            if (radius>64 || !server.hasChunksAt(getBlockX()-radius,getBlockZ()-radius,
                    getBlockX()+radius,getBlockZ()+radius)) {
                footstep=null;
                return;
            }
            var path=getNavigation().createPath(footstep,1);
            if (path==null || !path.canReach() || !getNavigation().moveTo(path,.92)) footstep=null;
        } else if (getNavigation().isDone()) footstep=null;
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        boolean night=LandPredators.night(level().getDayTime());
        if (getTarget()==null && (tickCount+getId())%8==0 && level() instanceof ServerLevel server)
            acquire(server,night);
        if (kind==HOUND && level() instanceof ServerLevel server) investigate(server,night);
        advance(night);
    }

    @Override public void setTarget(LivingEntity other) {
        if (other!=getTarget()) {
            footstep=null;
            walkerId=null;
            entityData.set(POSTURE,(byte)((entityData.get(POSTURE)&(PRIME|RELENTLESS))|(rest>0?RECOVERY:0)));
            pathDelay=0;
            direction=Vec3.ZERO;
            getNavigation().stop();
        }
        super.setTarget(other==null || canAttack(other)?other:null);
    }

    void advance(boolean night) {
        if (rest>0 && --rest==0) pose(0);
        if (pathDelay>0) pathDelay--;
        if (!(getTarget() instanceof Player target) || !visible(target,range(night,false))) {
            if (getTarget()!=null) setTarget(null);
            return;
        }
        int age=pose();
        if (age==0) {
            var toward=target.position().subtract(position()).multiply(1,0,1).normalize();
            getLookControl().setLookAt(target,30,25);
            double start=switch(kind) {
                case HOUND -> 3.6;
                case BOAR -> 6.4;
                default -> reach();
            };
            if (rest>0 || distanceToSqr(target)>start*start) {
                if (kind==PLANT) return;
                if (combo()) { finishAttack(night); return; }
                if (rest>0 && kind.hasRelentless()) {
                    getNavigation().stop();
                    return;
                }
                if (kind==SCORPION && rest>35) {
                    getNavigation().stop();
                    if (onGround()) moveAlong(toward,-.13);
                    return;
                }
                if (pathDelay==0) {
                    getNavigation().moveTo(target,night?1.14:1);
                    pathDelay=12;
                }
                return;
            }
            direction=toward;
            float yaw=(float)Math.toDegrees(Math.atan2(-toward.x,toward.z));
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);
            getNavigation().stop();
            playSound(switch (kind) {
                case HOUND -> SoundEvents.WOLF_GROWL;
                case SCORPION -> SoundEvents.SPIDER_STEP;
                case PLANT -> SoundEvents.GRASS_BREAK;
                case BOAR -> SoundEvents.PIG_AMBIENT;
                case BEETLE -> SoundEvents.SILVERFISH_AMBIENT;
                case LIZARD -> SoundEvents.FOX_SCREECH;
            },combo()?1f:.62f,combo()?1.45f:prime()?.8f:1);
        }
        pose(++age);
        if (age<kind.windup) return;
        if (kind==HOUND && age<kind.windup+6 && distanceToSqr(target)>reach()*reach()
                && !horizontalCollision && onGround()) {
            moveAlong(direction,prime()?.52:.43);
            return;
        }
        if (kind==BOAR && age<kind.windup+11 && distanceToSqr(target)>reach()*reach()
                && onGround() && !horizontalCollision) {
            moveAlong(direction,prime()?.60:.53);
            return;
        }
        if (kind==LIZARD) spray(target);
        else if (facing(target)>(kind==BOAR?.55:-.1) && visible(target,reach())
                && Math.abs(target.getY()-getY())<1.1 && super.doHurtTarget(target)) {
            if (kind==BOAR) {
                target.knockback(prime()?.8:.5,-direction.x,-direction.z);
                if (prime()) target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,45,0),this);
            }
            if (kind==BEETLE && prime()) {
                target.push(direction.x*.22,.34,direction.z*.22);
                target.hurtMarked=true;
            }
            if (kind==SCORPION) target.addEffect(new MobEffectInstance(MobEffects.POISON,prime()?78:42,0),this);
            if (kind==PLANT) target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,prime()?55:32,1),this);
            if (kind==HOUND && prime()) target.knockback(.32,-direction.x,-direction.z);
        }
        if (kind==BOAR) moveAlong(direction,0);
        if (relentless() && !combo() && target.isAlive()) {
            // Start again from a full telegraph; escaping its initiation range cancels the chain.
            entityData.set(POSTURE,(byte)(PRIME|RELENTLESS|COMBO));
        } else finishAttack(night);
    }

    private void finishAttack(boolean night) {
        int delay=switch(kind) {
            case HOUND -> 31;
            case SCORPION -> 50;
            case PLANT -> 57;
            case BOAR -> 42;
            case BEETLE -> 33;
            case LIZARD -> 50;
        };
        rest=delay-(night?5:0)-(prime()?4:0)+(combo()?20:0);
        entityData.set(POSTURE,(byte)((entityData.get(POSTURE)&(PRIME|RELENTLESS))|RECOVERY));
    }

    private double facing(Player target) {
        return direction.dot(target.position().subtract(position()).multiply(1,0,1).normalize());
    }

    // Short, fixed venom cone. Every victim needs a fresh unobstructed line of sight.
    private void spray(Player target) {
        if (!(level() instanceof ServerLevel server)) return;
        playSound(SoundEvents.LLAMA_SPIT,.7f,1.2f);
        for (int i=1;i<=reach();i++) {
            double spread=i*(prime()?.18:.07);
            var at=getEyePosition().add(direction.scale(i));
            if (!server.hasChunkAt(BlockPos.containing(at)) || !server.getBlockState(BlockPos.containing(at))
                    .getCollisionShape(server,BlockPos.containing(at)).isEmpty()) break;
            server.sendParticles(ParticleTypes.SNEEZE,at.x,at.y,at.z,3,spread,.12,spread,.01);
        }
        spitAt(target);
        if (prime()) for (var other:server.getEntitiesOfClass(Player.class,getBoundingBox().inflate(reach(),2,reach())))
            if (other!=target) spitAt(other);
        if (onGround()) {
            Vec3 side=new Vec3(direction.z,0,-direction.x);
            if (getRandom().nextBoolean()) side=side.scale(-1);
            if (!leap(server,side)) leap(server,side.scale(-1));
        }
    }

    private void spitAt(Player victim) {
        if (Math.abs(victim.getY()-getY())<1.6 && facing(victim)>=(prime()?.84:.97) && visible(victim,reach())
                && super.doHurtTarget(victim))
            victim.addEffect(new MobEffectInstance(MobEffects.POISON,prime()?60:35,0),this);
    }

    private boolean leap(ServerLevel server,Vec3 side) {
        var landing=BlockPos.containing(position().add(side.scale(1.5)));
        if (!server.hasChunkAt(landing) || !server.getWorldBorder().isWithinBounds(landing)
                || !server.getBlockState(landing.below()).isFaceSturdy(server,landing.below(),net.minecraft.core.Direction.UP)
                || !server.getFluidState(landing).isEmpty()
                || !server.noCollision(this,getBoundingBox().expandTowards(side.scale(1.5)).expandTowards(0,.6,0))) return false;
        setDeltaMovement(side.x*.31,.22,side.z*.31);
        hasImpulse=true;
        return true;
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (kind==BEETLE && source.getEntity()!=null && !source.is(DamageTypeTags.BYPASSES_ARMOR)
                && source.getSourcePosition()!=null) {
            var attack=source.getSourcePosition().subtract(position()).multiply(1,0,1);
            if (attack.lengthSqr()>1.0e-5) {
                Vec3 front=pose()>0?direction:Vec3.directionFromRotation(0,yBodyRot);
                amount*=front.dot(attack.normalize())>.5 ? (prime()?.32f:.5f) : 1.25f;
            }
        }
        return super.hurt(source,amount);
    }

    private void moveAlong(Vec3 heading,double speed) {
        setDeltaMovement(heading.x*speed,getDeltaMovement().y,heading.z*speed);
    }
}
