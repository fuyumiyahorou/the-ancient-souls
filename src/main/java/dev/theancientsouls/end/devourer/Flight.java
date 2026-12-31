package dev.theancientsouls.end.devourer;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Transient decisions and trajectory of exactly one connected length. A break abandons its windup. */
final class Flight {
    enum Move {
        DASH(2,14,14), COIL(4,12,68), VOLLEY(8,19,32), BREATH(12,26,28);
        final int minimum,windup,duration;
        Move(int minimum,int windup,int duration) {
            this.minimum=minimum;
            this.windup=windup;
            this.duration=duration;
        }
        boolean allowed(int length) { return length>=minimum; }
    }

    private final ArrayDeque<Vec3> trail=new ArrayDeque<>();
    private int delay,index,age;
    private Move move;
    private Vec3 aim,origin;
    private double angle;

    Flight(AstralBattle.Part[] parts,int start,int length) {
        for (int i=start;i<start+length;i++) trail.addLast(parts[i].pos);
        delay=24+start*3%23;
        index=start;
    }

    int cast() { return move==null?0:move.ordinal()+1; }

    static Vec3 turn(Vec3 forward,Vec3 wanted,int length) {
        if (wanted.lengthSqr()<1e-6) return forward;
        Vec3 goal=wanted.normalize();
        double rate=.083+(AstralBattle.SIZE-length)*.012;
        if (goal.dot(forward)>Math.cos(rate)) return goal;
        var side=goal.subtract(forward.scale(goal.dot(forward)));
        if (side.lengthSqr()<1e-8)
            side=forward.cross(Math.abs(forward.y)>.95?new Vec3(1,0,0):new Vec3(0,1,0));
        return forward.scale(Math.cos(rate)).add(side.normalize().scale(Math.sin(rate))).normalize();
    }

    static Vec3 constrain(Vec3 point,Vec3 center,int min,int max) {
        var delta=point.subtract(center);
        if (delta.lengthSqr()>88*88) point=center.add(delta.normalize().scale(88));
        double scale=point.horizontalDistance()<AstralBattle.OUTER+1
                ?(AstralBattle.OUTER+1)/point.horizontalDistance():1;
        return new Vec3(point.x*scale,Mth.clamp(point.y,min+2,max-3),point.z*scale);
    }

    void advance(ServerLevel level,AstralBattle battle,int start,int length,List<ServerPlayer> players) {
        var first=battle.parts[start];
        var target=players.stream().min(Comparator.comparingDouble(p->p.distanceToSqr(first.pos))).orElseThrow();
        var eye=target.getEyePosition();
        var mouth=first.pos.add(0,.56,0);
        Vec3 goal=eye.subtract(mouth);
        double speed=.40+Math.min(.26,goal.length()/140);
        if (first.pos.horizontalDistance()<AstralBattle.OUTER+5 && goal.dot(first.pos)<0)
            goal=goal.add(new Vec3(first.pos.x,0,first.pos.z).normalize().scale(7));
        if (move==null && --delay<=0 && first.mob!=null && !first.mob.isRemoved()) {
            Move[] choices=Move.values();
            do { move=choices[index++%choices.length]; } while (!move.allowed(length));
            age=-move.windup;
            angle=Math.atan2(-goal.z,-goal.x);
            aim=goal.lengthSqr()>1e-4?goal.normalize():first.direction;
            origin=mouth;
        }
        if (move!=null) {
            if (age<0) {
                speed=.18;
                if (age<-5 && goal.lengthSqr()>.01) aim=goal.normalize();
                goal=aim;
                if ((age&1)==0) {
                    var signal=mouth.add(aim.scale(1.2));
                    level.sendParticles(ParticleTypes.REVERSE_PORTAL,signal.x,signal.y,signal.z,8,.5,.5,.5,.02);
                }
            } else {
                if (age==0) origin=mouth;
                switch (move) {
                    case DASH -> { goal=aim; speed=1.04; }
                    case COIL -> {
                        double radius=6-4.6*age/move.duration;
                        angle+=.133;
                        goal=eye.add(Math.cos(angle)*radius,Math.sin(angle*2)*1.8,Math.sin(angle)*radius).subtract(mouth);
                        speed=.64;
                    }
                    case VOLLEY -> {
                        speed=.22;
                        if (first.mob!=null && !first.mob.isRemoved()) for (int i=-2;i<=2;i++) {
                            var d=aim.yRot(i*.16f);
                            var from=origin.add(d.scale(age*1.22));
                            var to=from.add(d.scale(1.22));
                            strike(level,first.mob,players,from,to,.55,7,false);
                        }
                    }
                    case BREATH -> {
                        goal=aim;
                        speed=.16;
                        if (age%3==0 && first.mob!=null && !first.mob.isRemoved())
                            strike(level,first.mob,players,mouth,mouth.add(aim.scale(28)),1.35,9,true);
                    }
                }
            }
            if (++age>=move.duration) { move=null; delay=32; }
        }
        if (first.flight!=this) return; // a reflected/thorns hit severed the chain during the attack
        var forward=move==Move.DASH && age>0?aim:turn(first.direction,goal,length);
        var next=constrain(first.pos.add(forward.scale(speed)),battle.center,
                level.getMinBuildHeight(),level.getMaxBuildHeight());
        if (next.distanceToSqr(first.pos)<.0025) {
            first.direction=battle.center.add(0,3,0).subtract(first.pos).normalize();
            if (move==Move.DASH) { move=null; delay=25; }
            return;
        }
        follow(battle.parts,start,length,next);
    }

    private static void strike(ServerLevel level,AstralDevourer actor,List<ServerPlayer> players,Vec3 from,Vec3 to,
                               double width,float power,boolean breath) {
        Vec3 line=to.subtract(from);
        int steps=breath?17:1;
        for (int i=1;i<=steps;i++) {
            var p=from.add(line.scale((double)i/steps));
            level.sendParticles(breath?ParticleTypes.DRAGON_BREATH:ParticleTypes.END_ROD,
                    p.x,p.y,p.z,breath?3:2,width*.4,width*.4,width*.4,.008);
        }
        for (var player:players) {
            if (!actor.isAlive()) return;
            var box=player.getBoundingBox().inflate(width);
            if (box.contains(from) || box.clip(from,to).isPresent())
                player.hurt(breath?actor.damageSources().mobAttack(actor):actor.damageSources().mobProjectile(actor,actor),power);
        }
    }

    // Retain the polyline only back to the tail. Sample by distance, independent of head speed.
    void follow(AstralBattle.Part[] parts,int start,int length,Vec3 next) {
        var head=parts[start];
        head.direction=next.subtract(head.pos).normalize();
        head.pos=next;
        trail.addFirst(next);
        var path=trail.iterator();
        var from=path.next();
        int remaining=trail.size()-1,used=1;
        double gap=1;
        int i=start+1;
        while (i<start+length && remaining-->0) {
            var to=path.next();
            used++;
            double span=to.distanceTo(from);
            if (span<1e-6) continue;
            var direction=from.subtract(to).normalize();
            while (i<start+length && gap<=span+1e-7) {
                var part=parts[i++];
                var point=from.subtract(direction.scale(gap));
                if (!AstralBattle.outer(point)) {
                    double scale=(AstralBattle.OUTER+.01)/point.horizontalDistance();
                    point=new Vec3(point.x*scale,point.y,point.z*scale);
                }
                part.pos=point;
                part.direction=direction;
                gap+=1;
            }
            gap-=span;
            from=to;
        }
        while (trail.size()>used) trail.removeLast();
    }
}
