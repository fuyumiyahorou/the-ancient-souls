package dev.theancientsouls.curse.host;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

final class HostArts {
    int cooldown=35;
    private LivingEntity marked;
    private Vec3 origin,aim;
    private int leap;

    void cancel(CursedHost mob) {
        if (marked!=null) cooldown=35;
        marked=null;
        leap=0;
        mob.pose(0);
    }

    void contact(CursedHost mob,LivingEntity victim,float loss) {
        if (!(loss>0)) return;
        var effect=switch(mob.kind.faction) {
            case 0 -> MobEffects.WEAKNESS;
            case 1 -> MobEffects.MOVEMENT_SLOWDOWN;
            default -> MobEffects.DIG_SLOWDOWN;
        };
        victim.addEffect(new MobEffectInstance(effect,mob.kind.boss?80:40,0),mob);
        if (mob.kind.faction==0) mob.heal(Math.min(4,loss*.5f));
    }

    void step(CursedHost mob,LivingEntity foe) {
        if (!mob.kind.boss) return;
        if (cooldown>0) { cooldown--; return; }
        if (foe==null || !mob.canAttack(foe) || marked!=null && marked!=foe || !mob.hasLineOfSight(foe)) {
            cancel(mob);
            return;
        }
        int faction=mob.kind.faction;
        if (leap>0) {
            leap--;
            if (mob.distanceToSqr(foe)<4) {
                hit(mob,foe);
                foe.push(aim.x*.4,.2,aim.z*.4);
                leap=0;
            }
            if (leap==0 || mob.horizontalCollision) finish(mob);
            return;
        }
        if (marked==null) {
            if (mob.distanceToSqr(foe)>(faction==1?36:100)) return;
            marked=foe;
            origin=mob.position();
            aim=foe.position().subtract(origin).multiply(1,0,1).normalize();
            mob.pose(faction==1?26:20);
            mob.playSound(switch(faction) {
                case 0 -> SoundEvents.BAT_TAKEOFF;
                case 1 -> SoundEvents.IRON_GOLEM_ATTACK;
                default -> SoundEvents.WOLF_GROWL;
            },.8f,.75f);
        }
        mob.getNavigation().stop();
        mob.getLookControl().setLookAt(origin.x+aim.x*5,mob.getEyeY(),origin.z+aim.z*5);
        mob.pose(mob.windup()-1);
        if (mob.windup()>0) return;
        var level=(ServerLevel)mob.level();
        if (faction==0) {
            for (int i=0;i<20;i++) level.sendParticles(ParticleTypes.CRIMSON_SPORE,
                    origin.x+aim.x*i*.5,origin.y+1,origin.z+aim.z*i*.5,3,.1,.14,.1,.02);
            if (inLane(foe)) hit(mob,foe);
        } else if (faction==1) {
            mob.playSound(SoundEvents.ANVIL_LAND,.65f,.7f);
            level.sendParticles(ParticleTypes.CRIT,mob.getX(),mob.getY()+.1,mob.getZ(),40,2,.15,2,.12);
            for (var player:level.players()) if (mob.canAttack(player) && mob.hasLineOfSight(player)
                    && grounded(mob,player)) hit(mob,player);
        } else {
            Vec3 velocity=aim.scale(.93).add(0,.34,0);
            if (mob.inside(mob.position().add(velocity.scale(4)))) {
                mob.setDeltaMovement(velocity);
                mob.hasImpulse=true;
                leap=10;
                return;
            }
        }
        finish(mob);
    }

    boolean inLane(LivingEntity foe) {
        Vec3 delta=foe.position().subtract(origin);
        double distance=delta.dot(aim);
        return distance>=0 && distance<=10 && Math.abs(delta.y)<1.6
                && Math.abs(delta.x*aim.z-delta.z*aim.x)<.95;
    }

    static boolean grounded(CursedHost mob,LivingEntity target) {
        return target.onGround() && Math.abs(mob.getY()-target.getY())<=.8 && mob.distanceToSqr(target)<=25;
    }

    private void hit(CursedHost mob,LivingEntity victim) {
        float before=victim.getHealth();
        if (victim.hurt(mob.damageSources().mobAttack(mob),(float)mob.getAttributeValue(Attributes.ATTACK_DAMAGE)))
            contact(mob,victim,before-victim.getHealth());
    }

    private void finish(CursedHost mob) {
        cancel(mob);
        cooldown=mob.getHealth()<=mob.getMaxHealth()*.5f?64:100;
    }
}
