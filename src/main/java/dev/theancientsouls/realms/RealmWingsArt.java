package dev.theancientsouls.realms;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** A personal challenge. Marks, movement and safe destinations never come from another player. */
enum RealmWingsArt {
    BALLAST, CURRENT, SONAR,
    COALS, QUENCH, FLARE,
    LIFT, REFLECTION, TETHER;

    private static final RealmWingsArt[] ORDER=values();
    static RealmWingsArt of(int kind,int wing) {
        if (kind<1 || kind>3 || wing<0 || wing>2) throw new IllegalArgumentException("Invalid side hall");
        return ORDER[(kind-1)*3+wing];
    }

    SoundEvent sound() {
        return switch (this) {
            case BALLAST, CURRENT, SONAR -> SoundEvents.CONDUIT_ACTIVATE;
            case COALS, QUENCH, FLARE -> SoundEvents.FIRECHARGE_USE;
            default -> SoundEvents.AMETHYST_BLOCK_CHIME;
        };
    }

    private static void position(CompoundTag mark,Vec3 pos) {
        mark.putDouble("X",pos.x);
        mark.putDouble("Y",pos.y);
        mark.putDouble("Z",pos.z);
    }

    private static double distance(Vec3 pos,double x,double z) {
        return Math.hypot(pos.x-x,pos.z-z);
    }

    void lock(CompoundTag mark,Vec3 pos,Vec3 center,int variant) {
        if (this==REFLECTION) {
            // Reflect towards the opposite wall, but keep the longest run below
            // eight blocks even when the warning starts in a far corner.
            var delta=pos.subtract(center).multiply(1,0,1);
            pos=delta.lengthSqr()<1 ? center.add(variant==0 ? 2.5 : -2.5,0,0)
                    : center.subtract(delta.normalize().scale(2.5));
        }
        position(mark,pos);
    }

    void sample(CompoundTag mark,Vec3 pos,int left) {
        double dx=pos.x-mark.getDouble("X"), dz=pos.z-mark.getDouble("Z");
        if (this==COALS) {
            // Do not let a teleport satisfy the entire movement budget in one sample.
            double travel=Math.min(1.5,Math.hypot(dx,dz));
            mark.putDouble("Travel",mark.getDouble("Travel")+travel);
            position(mark,pos);
        } else if (this==SONAR) {
            if (left==14) position(mark,pos);
            if (left<14 && dx*dx+dz*dz+Math.pow(pos.y-mark.getDouble("Y"),2)>.36)
                mark.putBoolean("Ripple",true);
        }
    }

    boolean safe(CompoundTag mark,ServerPlayer player,Vec3 origin,int variant) {
        var pos=player.position();
        return switch (this) {
            case BALLAST -> player.isShiftKeyDown() && pos.y-origin.y<.35;
            case CURRENT -> Math.abs(variant==0 ? pos.x-mark.getDouble("X") : pos.z-mark.getDouble("Z")) >= 1.5;
            case SONAR -> !mark.getBoolean("Ripple");
            case COALS -> mark.getDouble("Travel")>=3;
            case QUENCH -> distance(pos,origin.x,origin.z)<=2.35;
            case FLARE -> facing(player,origin)<0 || player.isBlocking();
            case LIFT -> player.getXRot()<=-45;
            case REFLECTION -> distance(pos,mark.getDouble("X"),mark.getDouble("Z"))<=1.7;
            case TETHER -> facing(player,origin)>=.5 && player.isShiftKeyDown();
        };
    }

    private static double facing(ServerPlayer player,Vec3 anchor) {
        var direction=anchor.subtract(player.position()).multiply(1,0,1);
        if (direction.lengthSqr()<.1) return 1;
        return direction.normalize().dot(player.getLookAngle().multiply(1,0,1).normalize());
    }

    void show(ServerLevel level,ServerPlayer viewer,CompoundTag mark,Vec3 origin,Vec3 center,int variant,int left) {
        if (this==LIFT || this==BALLAST || this==TETHER) RealmArts.verticalCue(level,viewer,this==LIFT);
        if (this==SONAR && left<=14) {
            // Hold the final movement tolerance still, even if the player crosses it.
            for (int i=0;i<8;i++) {
                double angle=i*Math.PI/4;
                level.sendParticles(viewer,mark.getBoolean("Ripple")?ParticleTypes.FLAME:ParticleTypes.HAPPY_VILLAGER,
                        false,mark.getDouble("X")+.6*Math.cos(angle),mark.getDouble("Y")+.1,
                        mark.getDouble("Z")+.6*Math.sin(angle),1,.02,.02,.02,0);
            }
        }
        if (this==CURRENT) {
            for (int i=-4;i<=4;i++) level.sendParticles(viewer,ParticleTypes.SPLASH,false,
                    variant==0 ? mark.getDouble("X") : center.x+i,center.y+.18,
                    variant==0 ? center.z+i : mark.getDouble("Z"),5,.12,.3,.12,.04);
        } else if (this==REFLECTION || this==QUENCH) {
            double x=this==REFLECTION ? mark.getDouble("X") : origin.x;
            double z=this==REFLECTION ? mark.getDouble("Z") : origin.z;
            double r=this==REFLECTION ? 1.7 : 2.35;
            for (int i=0;i<12;i++) {
                double px=x+r*Math.cos(i*Math.PI/6), pz=z+r*Math.sin(i*Math.PI/6);
                if (Math.abs(px-center.x)<=4.5 && Math.abs(pz-center.z)<=4.5)
                    level.sendParticles(viewer,ParticleTypes.HAPPY_VILLAGER,false,px,center.y+.15,pz,2,.04,.06,.04,0);
            }
            level.sendParticles(viewer,ParticleTypes.END_ROD,false,x,center.y+.5,z,8,.15,.4,.15,.005);
        } else if (this==FLARE || this==TETHER) {
            level.sendParticles(viewer,this==FLARE ? ParticleTypes.FLAME : ParticleTypes.PORTAL,false,
                    origin.x,origin.y+.9,origin.z,24,.3,.6,.3,.04);
        } else {
            var particle=switch (this) {
                case COALS -> mark.getDouble("Travel")<3 ? ParticleTypes.SMALL_FLAME : ParticleTypes.HAPPY_VILLAGER;
                case LIFT -> ParticleTypes.END_ROD;
                default -> ParticleTypes.SPLASH;
            };
            level.sendParticles(viewer,particle,false,viewer.getX(),viewer.getY()+.35,viewer.getZ(),14,.38,.25,.38,.035);
        }
    }

    void effect(ServerLevel level,Mob mob,ServerPlayer player,Vec3 origin,BlockPos center) {
        switch (this) {
            case BALLAST, CURRENT, SONAR -> {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,36),mob);
                if (this!=SONAR) push(level,player,origin,center,.34);
            }
            case COALS, QUENCH, FLARE -> {
                if (!player.fireImmune() && !player.isInWaterOrRain() && !player.hasEffect(MobEffects.FIRE_RESISTANCE))
                    player.igniteForSeconds(2);
            }
            case LIFT -> player.addEffect(new MobEffectInstance(MobEffects.LEVITATION,14),mob);
            case REFLECTION, TETHER -> {
                player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,45),mob);
                push(level,player,origin,center,-.38);
            }
        }
    }

    private static void push(ServerLevel level,ServerPlayer player,Vec3 origin,BlockPos center,double strength) {
        var step=player.position().subtract(origin).multiply(1,0,1).normalize().scale(strength);
        // A knockback must not throw a player through a door or into a pit.
        for (int i=1;i<=5;i++) {
            var delta=step.scale(i);
            var pos=BlockPos.containing(player.position().add(delta));
            if (Math.abs(pos.getX()-center.getX())>4 || Math.abs(pos.getZ()-center.getZ())>4
                    || !level.hasChunkAt(pos) || !level.getBlockState(pos.below()).isSolid()
                    || !level.noCollision(player,player.getBoundingBox().move(delta))) return;
        }
        player.push(step.x,0,step.z);
        player.hurtMarked=true;
    }
}
