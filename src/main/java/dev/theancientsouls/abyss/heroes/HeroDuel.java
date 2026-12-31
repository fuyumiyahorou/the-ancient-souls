package dev.theancientsouls.abyss.heroes;

import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Physical swings, footwork and moving spell fronts; no persistent projectile or summoned entity. */
final class HeroDuel {
    private Vec3 origin,axis,mark;
    private int prep,active,rest=20;
    private boolean second,rage;
    private float life;
    private final HashSet<UUID> hit=new HashSet<>();

    boolean blocking(ExpeditionHero boss,Player player) {
        return prep>0 && !second && axis.dot(player.position().subtract(boss.position()).normalize())>.5;
    }

    void cancel(ExpeditionHero boss) {
        if (active==0 && prep==0) return;
        finish(boss,20);
    }

    private void finish(ExpeditionHero boss,int cooldown) {
        active=prep=0;
        rest=cooldown;
        hit.clear();
        second=!second;
        boss.stance(0);
    }

    void begin(ExpeditionHero boss,Player player,boolean followup) {
        second=followup;
        origin=boss.position();
        mark=player.position();
        axis=mark.subtract(origin).multiply(1,0,1).normalize();
        if (axis.lengthSqr()<.5) axis=Vec3.directionFromRotation(0,boss.getYRot());
        rage=boss.injured();
        life=boss.getHealth();
        hit.clear();
        prep=second?28:34;
        boss.stance(second?2:1);
        boss.playSound(boss.hero()==Hero.PRIEST?SoundEvents.BELL_BLOCK:SoundEvents.TRIDENT_RETURN,1.25f,second?.7f:1.2f);
    }

    private boolean rush(Hero h) { return (h==Hero.KNIGHT || h==Hero.BREAKER) && !second; }
    private boolean wheel(Hero h) { return h==Hero.PRIEST && !second || h==Hero.KEEPER && second; }
    boolean tick(ExpeditionHero boss,Player p) {
        var level=(ServerLevel)boss.level();
        var kind=boss.hero();
        if (prep==0 && active==0) {
            if (rest>0) {
                --rest;
                if (rest==9 && boss.distanceToSqr(p)<7 && boss.hasLineOfSight(p)) boss.doHurtTarget(p);
                return false;
            }
            int reach=switch(kind) {
                case GENERAL -> second?28:6;
                case BREAKER,KNIGHT -> second?7:15;
                case KING -> second?24:9;
                default -> 28;
            };
            if (boss.distanceToSqr(p)>reach*reach || !boss.hasLineOfSight(p)) return false;
            begin(boss,p,second);
        }
        if (prep>0) {
            if (kind==Hero.PRIEST && second && life-boss.getHealth()>=8) {
                boss.playSound(SoundEvents.GLASS_BREAK,1,.65f);
                finish(boss,48);
                return true;
            }
            if (prep%6==1) warning(boss,level);
            if (--prep==0) {
                boss.stance(second?4:3);
                active=1;
                boss.playSound(wheel(kind)?SoundEvents.BELL_RESONATE:SoundEvents.TRIDENT_RIPTIDE_2.value(),1.35f,.72f);
            }
            return true;
        }

        if (rush(kind)) {
            var step=axis.scale(rage?.95:.81);
            if (!boss.onFloor(boss.position().add(step)) || !level.noCollision(boss,boss.getBoundingBox().move(step))) {
                finish(boss,52);
                return true;
            }
            boss.move(MoverType.SELF,step);
        }
        if (wheel(kind) && active%2==1) wave(level,boss);
        if (active==1 || wheel(kind) || rush(kind) || active==13 || active==25) {
            if ((active==13 || active==25) && !rush(kind) && !wheel(kind)) hit.clear();
            for (var player:level.players()) impact(boss,player,active);
        }
        int duration=wheel(kind)?35:rush(kind)?16:
                kind==Hero.STAR && !second || kind==Hero.KING && second || kind==Hero.KNIGHT && second?26:8;
        if (++active>duration) finish(boss,rage?19:30);
        return true;
    }

    private static boolean line(double front,double side,double length,double width) {
        return front>=0 && front<=length && Math.abs(side)<=width;
    }

    boolean pattern(ExpeditionHero boss,Vec3 feet,int frame) {
        var d=feet.subtract(origin);
        double ahead=d.dot(axis),side=d.x*axis.z-d.z*axis.x,r=d.horizontalDistance();
        double offset=feet.subtract(mark).horizontalDistance();
        double width=rage?.4:0;
        if (Math.abs(d.y)>4) return false;
        return switch (boss.hero()) {
            case GENERAL -> second ? line(ahead,side,30,1.75+width) && d.y<.55 : ahead>0 && r<=6+width;
            case PRIEST -> second ? offset<3.5+width : Math.abs(r-frame*.8)<=1 && d.y<.55;
            case BREAKER -> second ? r<=6.5+width && ahead>-.4 : line(ahead,side,16,1.65+width);
            case KING -> second ? line(ahead,side-(frame-13)/3d,30,1.85+width)
                    : r>2.8-width && r<=9 && ahead>=-.8;
            case KNIGHT -> second ? r<=6+width && (frame==13?ahead<0:ahead>=0) : line(ahead,side,16,1.4);
            case STAR -> second ? line(ahead,side,30,1.45) || line(ahead,Math.abs(side)-ahead*.38,30,1.35)
                    : offset<=2.65+width;
            case MASK -> second ? r<30 && Math.abs(side)>1.5-width : line(ahead,side,30,2.8+width);
            case KEEPER -> second ? Math.abs(r-(28-frame*.78))<=1.2 && d.y<.55
                    : Math.abs(feet.x-mark.x)<1.65+width || Math.abs(feet.z-mark.z)<1.65+width;
        };
    }

    boolean impact(ExpeditionHero boss,Player p,int frame) {
        if (!boss.canAttack(p) || !boss.hasLineOfSight(p) || hit.contains(p.getUUID())) return false;
        var hero=boss.hero();
        if (rush(hero)) {
            if (!boss.getBoundingBox().inflate(.45).intersects(p.getBoundingBox())) return false;
        } else if (!pattern(boss,p.position(),frame)) return false;
        if (hero==Hero.MASK && !second && p.getLookAngle().dot(boss.getEyePosition().subtract(p.getEyePosition()).normalize())<.55) return false;
        float base=(float)boss.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float power=(hero==Hero.STAR && !second || hero==Hero.KNIGHT && second)?.64f:1;
        hit.add(p.getUUID());
        if (!p.hurt(boss.damageSources().mobAttack(boss),base*power*(rage?1.18f:1))) return false;
        switch(hero) {
            case GENERAL,KNIGHT -> {
                var away=p.position().subtract(origin).multiply(1,0,1).normalize();
                if (boss.onFloor(p.position().add(away.scale(3)))) p.knockback(.46,-away.x,-away.z);
            }
            case PRIEST -> p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,55,0));
            case BREAKER -> p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN,50,0));
            case KING -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,30,0));
            case STAR -> p.addEffect(new MobEffectInstance(MobEffects.GLOWING,100,0));
            case MASK -> p.addEffect(new MobEffectInstance(MobEffects.DARKNESS,55,0));
            case KEEPER -> p.addEffect(new MobEffectInstance(MobEffects.HUNGER,55,0));
        }
        return true;
    }

    private void warning(ExpeditionHero boss,ServerLevel level) {
        var kind=boss.hero();
        var source=boss.getEyePosition();
        var target=switch(kind) {
            case STAR,KEEPER,PRIEST -> mark.add(0,1,0);
            default -> source.add(axis.scale(12));
        };
        var glow=second?ParticleTypes.SOUL_FIRE_FLAME:ParticleTypes.ENCHANTED_HIT;
        level.sendParticles(glow,source.x,source.y,source.z,8,.4,.3,.4,.04);
        for(int i=1;i<=14;i++) {
            var pt=source.lerp(target,i/14d);
            level.sendParticles(glow,pt.x,pt.y,pt.z,1,.06,.06,.06,.015);
        }
    }

    private void wave(ServerLevel level,ExpeditionHero boss) {
        double r=second?28-active*.78:active*.8;
        for (int i=0;i<36;i++) {
            double a=i*Math.PI/18;
            level.sendParticles(second?ParticleTypes.SOUL:ParticleTypes.END_ROD,
                    origin.x+Math.cos(a)*r,origin.y+.24,origin.z+Math.sin(a)*r,1,.1,.1,.1,.012);
        }
    }
}
