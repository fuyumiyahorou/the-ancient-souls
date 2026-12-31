package dev.theancientsouls.myth.east;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.myth.east.EasternMyths.Kind.*;

/** An aimed attack keeps its heading even if the nearest combatant changes during the motion. */
final class EasternArts {
    private Vec3 lock=Vec3.ZERO;
    private boolean hit;

    void clear() {
        lock=Vec3.ZERO;
        hit=false;
    }

    private static void go(EasternBeast mob,Vec3 goal,double speed) {
        var v=goal.subtract(mob.position());
        if (mob.kind==TIGER) v=v.multiply(1,0,1);
        if (v.lengthSqr()>speed*speed) v=v.normalize().scale(speed);
        mob.setDeltaMovement(v.x,mob.kind==TIGER?mob.getDeltaMovement().y:v.y,v.z);
    }

    private static void face(EasternBeast mob,Vec3 point) {
        var v=point.subtract(mob.position());
        if (v.horizontalDistanceSqr()<.001) return;
        float yaw=(float)Math.toDegrees(Math.atan2(-v.x,v.z));
        mob.setYRot(yaw);
        mob.setYHeadRot(yaw);
        mob.setYBodyRot(yaw);
    }

    private static boolean strike(EasternBeast mob,ServerPlayer p,float factor) {
        return mob.canAttack(p) && mob.hasLineOfSight(p)
                && p.hurt(mob.damageSources().mobAttack(mob),(float)mob.getAttributeValue(Attributes.ATTACK_DAMAGE)*factor);
    }

    void step(EasternBeast mob,ServerLevel level,ServerPlayer target) {
        var origin=mob.home.getBottomCenter();
        if (target==null) {
            clear();
            mob.pose(0,mob.reborn(),false);
            go(mob,origin,.17);
            return;
        }
        int t=mob.beat()+1;
        int length=switch(mob.kind) {
            case PHOENIX -> mob.reborn()?58:78;
            case XUANWU -> 87;
            case TIGER -> 65;
            case JIAO -> 74;
            case ZHU -> 89;
        };
        if (t<=24) {
            face(mob,target.position());
            lock=target.position();
            hit=false;
        }
        switch (mob.kind) {
            case PHOENIX -> {
                if (t<=24) {
                    double angle=t*.15;
                    go(mob,origin.add(Math.sin(angle)*2.9,2.68,Math.cos(angle)*2.9),.32);
                } else if (t<43) {
                    if (t==25) mob.playSound(SoundEvents.BLAZE_SHOOT,1,.82f);
                    face(mob,lock);
                    go(mob,lock.add(0,.18,0),mob.reborn()?.62:.48);
                    if (!hit && mob.distanceToSqr(target)<5 && strike(mob,target,mob.reborn()?1.35f:1)) {
                        target.igniteForSeconds(mob.reborn()?4:2);
                        hit=true;
                    }
                } else {
                    go(mob,origin.add(0,.38,0),.18);
                    if (mob.reborn() && t==49) for (var p:level.players()) {
                        if (mob.distanceToSqr(p)<25 && strike(mob,p,.7f)) p.igniteForSeconds(2);
                    }
                }
            }
            case XUANWU -> {
                go(mob,t<=24?target.position():origin,.12);
                if (t==24) mob.playSound(SoundEvents.IRON_GOLEM_HURT,1.2f,.54f);
                if (t==49) {
                    mob.playSound(SoundEvents.GENERIC_SPLASH,1.3f,.44f);
                    for (var p:level.players()) if (mob.distanceToSqr(p)<8*8 && strike(mob,p,1)) {
                        p.knockback(1.28,mob.getX()-p.getX(),mob.getZ()-p.getZ());
                        p.hurtMarked=true;
                    }
                }
            }
            case TIGER -> {
                if (t<20) go(mob,target.position(),.22);
                else if (t>=25 && t<37) {
                    if (t==25) mob.playSound(SoundEvents.RAVAGER_ROAR,.7f,1.5f);
                    go(mob,lock,.68);
                    if (!hit && mob.distanceToSqr(target)<5 && strike(mob,target,1.22f)) hit=true;
                } else {
                    go(mob,mob.position(),0);
                    if (t==46) {
                        face(mob,target.position());
                        if (mob.distanceToSqr(target)<7) strike(mob,target,.85f);
                    }
                }
            }
            case JIAO -> {
                if (t<25) go(mob,target.position(),.22);
                else if (t<47) {
                    go(mob,origin,.18);
                    if (t==25) mob.playSound(SoundEvents.DOLPHIN_SPLASH,1,.5f);
                    if (t%4==1) for (var p:level.players()) {
                        if (mob.canAttack(p) && mob.distanceToSqr(p)<100 && p.isInWater() && mob.hasLineOfSight(p)) {
                            var push=mob.position().subtract(p.position()).normalize().scale(p.isShiftKeyDown()?.08:.27);
                            p.push(push.x,push.y,push.z);
                            p.hurtMarked=true;
                        }
                    }
                } else {
                    go(mob,lock,.44);
                    if (!hit && mob.distanceToSqr(target)<7 && strike(mob,target,1.25f)) {
                        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,45,0),mob);
                        hit=true;
                    }
                }
            }
            case ZHU -> {
                go(mob,t<46?origin:lock,.18);
                if (t==24) mob.playSound(SoundEvents.WARDEN_AMBIENT,.88f,1.4f);
                if (t==43) for (var p:level.players()) {
                    var ray=mob.getEyePosition().subtract(p.getEyePosition());
                    if (ray.lengthSqr()<15*15 && p.getLookAngle().dot(ray.normalize())>.69 && strike(mob,p,.92f))
                        p.addEffect(new MobEffectInstance(MobEffects.DARKNESS,65,0),mob);
                }
                if (t==67 && mob.distanceToSqr(target)<12) strike(mob,target,1.1f);
            }
        }
        mob.pose(t>=length?0:t,mob.reborn(),false);
    }
}
