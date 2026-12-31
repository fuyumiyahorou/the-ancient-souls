package dev.theancientsouls.abyss.fragment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.abyss.fragment.SoulFragment.*;

/** All motion, contacts and outstanding shots belong to one boss; nothing survives its removal. */
final class Resonance {
    private static final int FIRST=22, SECOND=46, RANGE=42;
    private static final double SPEED=.60;
    private static final int[] SEQUENCE={SWEEP,VOLLEY,SWEEP,PULSE};
    private final Set<UUID> first=new HashSet<>(),second=new HashSet<>();
    private final List<Bolt> shots=new ArrayList<>();
    private int sequence;
    private Vec3 direction=Vec3.ZERO;

    void clear() {
        first.clear();
        second.clear();
        shots.clear();
        sequence=0;
    }

    int shots() { return shots.size(); }

    void step(SoulFragment boss,ServerLevel level,List<? extends Player> party) {
        if (party.isEmpty() || !boss.isAlive()) {
            clear();
            boss.pose(1,0,0);
            return;
        }
        Player nearest=party.stream().min(Comparator.comparingDouble(p->p.distanceToSqr(boss))).orElseThrow();
        int action=boss.action(),age=boss.age()+1,phase=boss.phase();
        int threshold=boss.getHealth()<=boss.getMaxHealth()/3?3:boss.getHealth()<=boss.getMaxHealth()*2/3?2:1;
        // Preserve attacks already in flight. A tier change starts a complete pulse with a fresh downbeat.
        if (action==0 || age>length(action,phase)) {
            first.clear();
            second.clear();
            action=SEQUENCE[sequence++%SEQUENCE.length];
            if (phase<threshold) {
                phase=threshold;
                action=PULSE;
                sequence=0;
            } else if (action==SWEEP && nearest.distanceToSqr(boss)>8*8) action=VOLLEY;
            age=1;
        }
        boss.pose(phase,action,age);
        if (action!=SWEEP || age<=11) {
            var delta=nearest.position().subtract(boss.position()).multiply(1,0,1);
            if (delta.lengthSqr()>.001) direction=delta.normalize();
            float yaw=(float)(Mth.atan2(-direction.x,direction.z)*Mth.RAD_TO_DEG);
            boss.setYRot(yaw);
            boss.setYHeadRot(yaw);
            boss.setYBodyRot(yaw);
        }
        if (action==SWEEP && (age==18 || phase>=2 && age==34)) sweep(boss,level,party);
        if (action==PULSE) {
            wave(boss,level,party,age-FIRST,first);
            if (phase==3) wave(boss,level,party,age-SECOND,second);
            if (phase>=2 && age==59) volley(boss,party);
        }
        if (action==VOLLEY && (age==17 || phase>=2 && age==32 || phase==3 && age==47)) volley(boss,party);
        shots.removeIf(shot->shot.advance(boss,level,party));
    }

    private static int length(int action,int phase) {
        return switch(action) {
            case SWEEP -> phase==1?47:phase==2?57:48;
            case VOLLEY -> phase==1?50:phase==2?58:64;
            case PULSE -> (phase==3?SECOND:FIRST)+70;
            default -> 0;
        };
    }

    private void sweep(SoulFragment boss,ServerLevel level,List<? extends Player> party) {
        boss.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,1.8f,.55f);
        var origin=boss.position().add(0,1.3,0);
        for (var p:party) {
            var rel=p.position().subtract(boss.position());
            if (Math.abs(rel.y)>3 || rel.horizontalDistanceSqr()>7*7
                    || rel.dot(direction)<.16*rel.horizontalDistance()) continue;
            if (clearPath(boss,level,origin,p.getBoundingBox().getCenter())) strike(boss,p,1,.9);
        }
    }

    private static void wave(SoulFragment boss,ServerLevel level,List<? extends Player> party,int t,Set<UUID> hit) {
        if (t<0 || t>70) return;
        if (t==0) boss.playSound(SoundEvents.WARDEN_SONIC_BOOM,2,.67f);
        var origin=boss.position().add(0,.33,0);
        double radius=t*SPEED;
        for (var p:party) {
            double dist=p.position().subtract(boss.position()).horizontalDistance();
            if (dist<radius-SPEED-.3 || dist>radius+.3 || hit.contains(p.getUUID())
                    || p.getY()>boss.getY()+.58 || p.getBoundingBox().maxY<origin.y) continue;
            if (!clearPath(boss,level,origin,new Vec3(p.getX(),origin.y,p.getZ()))) continue;
            hit.add(p.getUUID());
            strike(boss,p,1.17f,.55);
        }
    }

    /** Render only a moving impact front from the synced attack clock, with no target markers. */
    static void visibleWave(SoulFragment boss) {
        ring(boss,boss.age()-FIRST);
        if (boss.phase()==3) ring(boss,boss.age()-SECOND);
    }

    private static void ring(SoulFragment boss,int t) {
        if (t<0 || t>70) return;
        double radius=t*SPEED;
        int count=Mth.clamp((int)(10*radius),12,140);
        for (int i=0;i<count;i++) {
            double angle=(i+(t%2)*.5)*Math.PI*2/count;
            boss.level().addParticle(ParticleTypes.ELECTRIC_SPARK,boss.getX()+radius*Math.cos(angle),boss.getY()+.33,
                    boss.getZ()+radius*Math.sin(angle),0,.045,0);
        }
    }

    private void volley(SoulFragment boss,List<? extends Player> party) {
        boss.playSound(SoundEvents.AMETHYST_BLOCK_BREAK,1.7f,.5f);
        var from=boss.position().add(0,4.2,0);
        // Alternate the shots between groups in large parties. Each bolt stops at the first body or wall.
        int offset=boss.age()/15*3;
        for (int i=0;i<Math.min(3,party.size());i++) {
            var player=party.get((offset+i)%party.size());
            var aim=player.getBoundingBox().getCenter().subtract(from).normalize();
            shots.add(new Bolt(from,aim.scale(.79)));
        }
    }

    private static boolean clearPath(SoulFragment boss,ServerLevel level,Vec3 from,Vec3 to) {
        var a=BlockPos.containing(from);
        var b=BlockPos.containing(to);
        return level.hasChunksAt(BlockPos.min(a,b),BlockPos.max(a,b)) &&
                level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,boss))
                        .getType()==HitResult.Type.MISS;
    }

    private static void strike(SoulFragment boss,Player p,float factor,double shove) {
        if (!p.isAlive() || p.isRemoved() || !boss.isAlive()) return;
        float amount=(float)boss.getAttributeValue(Attributes.ATTACK_DAMAGE)*factor;
        if (p.hurt(boss.damageSources().mobAttack(boss),amount))
            p.knockback(shove,boss.getX()-p.getX(),boss.getZ()-p.getZ());
    }

    private static final class Bolt {
        private Vec3 pos;
        private final Vec3 velocity;
        private int age;

        Bolt(Vec3 pos,Vec3 velocity) {
            this.pos=pos;
            this.velocity=velocity;
        }

        boolean advance(SoulFragment boss,ServerLevel level,List<? extends Player> party) {
            var end=pos.add(velocity);
            if (++age>56 || end.distanceToSqr(boss.position())>RANGE*RANGE || !clearPath(boss,level,pos,end)) return true;
            Player victim=null;
            double distance=Double.MAX_VALUE;
            for (var p:party) {
                var box=p.getBoundingBox().inflate(.18);
                var point=box.contains(pos)?pos:box.clip(pos,end).orElse(null);
                if (point!=null && pos.distanceToSqr(point)<distance) {
                    victim=p;
                    distance=pos.distanceToSqr(point);
                }
            }
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,end.x,end.y,end.z,2,.06,.06,.06,.012);
            if (victim!=null) {
                strike(boss,victim,.82f,.25);
                return true;
            }
            pos=end;
            return false;
        }
    }
}
