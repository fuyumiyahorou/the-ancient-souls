package dev.theancientsouls.myth.west.beasts;

import dev.theancientsouls.myth.west.beasts.WesternBeasts.Kind;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** A locked attack and a distinct counter-move per species. No attack edits terrain or teleports players. */
final class WesternArts {
    private Vec3 center,axis,mark;
    private int cooldown=16,dash;
    private boolean second,furious;
    private float vitality;

    void save(CompoundTag tag) {
        tag.putInt("Recovery",Math.max(cooldown,20));
        tag.putBoolean("Counter",second);
    }
    void read(CompoundTag tag) {
        cooldown=Math.clamp(tag.getInt("Recovery"),20,100);
        second=tag.getBoolean("Counter");
        dash=0;
    }
    void reset(WesternBoss boss) {
        interrupt(boss);
        second=false;
    }
    void interrupt(WesternBoss boss) {
        dash=0;
        cooldown=20;
        boss.pose(0);
    }
    private void finish(WesternBoss boss) {
        boss.pose(0);
        second=!second;
        cooldown=furious?28:44;
        dash=0;
    }

    void prepare(WesternBoss boss,Player p,boolean counter) {
        second=counter;
        furious=boss.enraged();
        center=boss.position();
        mark=p.position();
        axis=mark.subtract(center).multiply(1,0,1).normalize();
        if (axis.lengthSqr()<.9) axis=Vec3.directionFromRotation(0,boss.getYRot());
        vitality=boss.getHealth();
        boss.pose(second?27:35);
        boss.playSound(boss.kind().sea()?SoundEvents.ELDER_GUARDIAN_CURSE:SoundEvents.RAVAGER_ROAR,1.35f,second?1.2f:.84f);
    }

    boolean tick(WesternBoss boss,Player p) {
        var level=(ServerLevel)boss.level();
        if (dash>0) {
            Vec3 step=axis.scale(furious?.93:.78);
            if (!boss.inDomain(boss.position().add(step)) || !level.noCollision(boss,boss.getBoundingBox().move(step))) {
                finish(boss);
                cooldown=60;
                return true;
            }
            boss.move(MoverType.SELF,step);
            for (var player:level.players()) if (boss.getBoundingBox().inflate(.32).intersects(player.getBoundingBox())
                    && strike(boss,player)) { finish(boss); return true; }
            if (--dash<=0) finish(boss);
            return true;
        }
        if (boss.windup()==0) {
            double range=second?switch (boss.kind()) {
                case CYCLOPS,MINOTAUR,CHIMERA->6;
                default->15;
            }:boss.kind().sea()?19:14;
            if (cooldown>0) {
                cooldown--;
                if (cooldown==13 && boss.distanceToSqr(p)<8 && boss.hasLineOfSight(p)) boss.doHurtTarget(p);
                return false;
            }
            if (boss.distanceToSqr(p)>range*range || !boss.hasLineOfSight(p)) return false;
            prepare(boss,p,second);
        }
        int left=boss.windup();
        if (left%6==2) warn(level,boss);
        boss.pose(left-1);
        if (left>1) return true;
        boss.playSound(boss.kind().sea()?SoundEvents.PLAYER_SPLASH:SoundEvents.RAVAGER_ATTACK,1.5f,.8f);
        if (boss.kind()==Kind.MINOTAUR && !second) {
            dash=15;
            return true;
        }
        for (var player:level.players()) strike(boss,player);
        if (boss.kind()==Kind.HYDRA && second && boss.getHealth()>=vitality) {
            boss.heal(furious?8:5);
            level.sendParticles(ParticleTypes.HEART,boss.getX(),boss.getEyeY(),boss.getZ(),5,.8,.25,.8,.02);
        }
        finish(boss);
        return true;
    }

    private boolean ray(double front,double side,double limit,double width) {
        return front>=-.35 && front<=limit && Math.abs(side)<width;
    }
    private boolean lanes(double front,double side,double spread,double limit) {
        return ray(front,side,limit,.95) || ray(front,Math.abs(side)-front*spread,limit,1.05);
    }

    boolean area(WesternBoss boss,Vec3 point) {
        var d=point.subtract(center);
        var near=point.subtract(mark);
        double front=d.dot(axis),side=d.x*axis.z-d.z*axis.x;
        double r=d.horizontalDistance(),a=near.horizontalDistance();
        double w=furious?.45:0;
        if (!boss.kind().sea() && Math.abs(d.y)>4 && Math.abs(near.y)>2) return false;
        return switch (boss.kind()) {
            case CHIMERA -> second ? r<=5+w && front<1.1 : front>=0 && front<=13 && Math.abs(side)<.7+front*.41+w;
            case HYDRA -> second ? r<=5.5+w : a<=1.8+w || Math.abs(near.dot(axis))<=1.5 &&
                    Math.abs(Math.abs(near.x*axis.z-near.z*axis.x)-4)<1.3+w;
            case LEVIATHAN -> second ? d.length()>=4-w && d.length()<=10+w :
                    ray(front,side,20,2+w) && Math.abs(near.y)<3.5;
            case CYCLOPS -> second ? r<=6+w && d.y<=.42 : a<=2.25+w;
            case MEDUSA -> second ? lanes(front,side,.52,15) : r<15.5;
            case MINOTAUR -> second ? r<=5+w && front>=-.8 : ray(front,side,14,1.32+w);
            case KRAKEN -> second ? near.length()<=3+w : d.length()<=19 && (Math.abs(front)<1.6+w || Math.abs(side)<1.6+w);
            case CERBERUS -> second ? r>=3.3-w && r<=13 && Math.abs(side)>1 : lanes(front,side,.65,15);
        };
    }

    boolean strike(WesternBoss boss,Player p) {
        if (!boss.canAttack(p) || !boss.hasLineOfSight(p) || !boss.inDomain(boss.position())) return false;
        if (boss.kind()==Kind.MINOTAUR && !second) {
            if (!boss.getBoundingBox().inflate(.32).intersects(p.getBoundingBox())) return false;
        } else if (!area(boss,p.position())) return false;
        if (boss.kind()==Kind.MEDUSA && !second
                && p.getLookAngle().dot(boss.getEyePosition().subtract(p.getEyePosition()).normalize())<.72) return false;
        float power=(float)boss.getAttributeValue(Attributes.ATTACK_DAMAGE);
        if (!p.hurt(boss.damageSources().mobAttack(boss),power*(furious?1.2f:1))) return false;
        switch (boss.kind()) {
            case CHIMERA -> { if (!second) p.igniteForSeconds(2); else poison(p); }
            case HYDRA -> poison(p);
            case MEDUSA -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,second?30:50,second?0:3));
            case CYCLOPS -> p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN,55,0));
            case MINOTAUR -> p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,55,0));
            case LEVIATHAN -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,35,0));
            case KRAKEN -> { if (second) p.addEffect(new MobEffectInstance(MobEffects.DARKNESS,70,0)); }
            case CERBERUS -> p.igniteForSeconds(second?2:3);
        }
        return true;
    }

    private static void poison(Player p) { p.addEffect(new MobEffectInstance(MobEffects.POISON,55,0)); }

    private void warn(ServerLevel level,WesternBoss boss) {
        var particle=switch (boss.kind()) {
            case CHIMERA,CERBERUS -> ParticleTypes.FLAME;
            case MINOTAUR,CYCLOPS -> ParticleTypes.CRIT;
            case HYDRA,MEDUSA -> ParticleTypes.WITCH;
            case KRAKEN,LEVIATHAN -> ParticleTypes.BUBBLE_COLUMN_UP;
        };
        if (boss.kind()==Kind.MEDUSA && !second) {
            for (int i=1;i<=14;i++) {
                var point=boss.getEyePosition().lerp(mark.add(0,1.5,0),i/14d);
                level.sendParticles(particle,point.x,point.y,point.z,3,.07,.07,.07,0);
            }
            return;
        }
        // Rotate through the attack footprint. Use the same predicate as damage.
        int phase=(boss.windup()/6)%4;
        int sent=0;
        for (int x=-18+phase;x<=18;x+=4) for (int z=-18+(phase&1);z<=18;z+=2) {
            var point=new Vec3(center.x+x,mark.y,center.z+z);
            if (area(boss,point) && boss.inDomain(point)) {
                level.sendParticles(particle,point.x,point.y+.3,point.z,1,.15,.04,.15,.01);
                if (++sent==48) return;
            }
        }
    }
}
