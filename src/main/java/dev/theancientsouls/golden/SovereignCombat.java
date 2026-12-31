package dev.theancientsouls.golden;

import dev.theancientsouls.golden.GoldenSovereign.Move;
import dev.theancientsouls.golden.court.Succession;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A committed strike keeps its original heading and cannot hit a player who missed its opening motion. */
final class SovereignCombat {
    private static final Move[] CLOSE={Move.CLEAVE,Move.STOMP,Move.CLEAVE,Move.GRAB};
    private final Set<Integer> present=new HashSet<>();
    private int sequence, recovery, chargeDelay;
    private Vec3 heading=Vec3.ZERO;

    void reset(GoldenSovereign boss) {
        if (boss.move()==Move.CHARGE) stop(boss);
        boss.pose(Move.IDLE,0);
        present.clear();
        recovery=0;
    }

    private static Vec3 offset(GoldenSovereign boss,Player player) {
        return player.position().subtract(boss.position()).multiply(1,0,1);
    }

    private static boolean clear(GoldenSovereign boss,Player target) {
        if (!boss.hasLineOfSight(target)) return false;
        var ray=new ClipContext(boss.position().add(0,1,0),target.position().add(0,1,0),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,boss);
        return boss.level().clip(ray).getType()==HitResult.Type.MISS;
    }

    private static void stop(GoldenSovereign boss) {
        boss.getNavigation().stop();
        boss.setSpeed(0);
        boss.setZza(0);
        boss.setDeltaMovement(0,boss.getDeltaMovement().y,0);
    }

    private void face(GoldenSovereign boss) {
        float yaw=(float)Math.toDegrees(Math.atan2(-heading.x,heading.z));
        boss.setYRot(yaw);
        boss.setYBodyRot(yaw);
        boss.setYHeadRot(yaw);
    }

    void tick(GoldenSovereign boss) {
        if (chargeDelay>0) chargeDelay--;
        if (boss.move()!=Move.IDLE) {
            advance(boss,boss.level().players());
            return;
        }
        if (!(boss.getTarget() instanceof Player target)) {
            var home=Succession.home(boss);
            if (home==null || home.closerToCenterThan(boss.position(),2)) boss.getNavigation().stop();
            else if (boss.tickCount%20==0 && boss.level().isLoaded(home))
                boss.getNavigation().moveTo(home.getX()+.5,home.getY(),home.getZ()+.5,1);
            return;
        }
        double distance=offset(boss,target).lengthSqr();
        if (boss.onGround() && Math.abs(boss.getY()-target.getY())<2.5 && clear(boss,target)) {
            if (distance<=3.25*3.25) {
                Move move=CLOSE[sequence];
                sequence=(sequence+1)%CLOSE.length;
                begin(boss,target,move,boss.level().players());
                return;
            }
            if (chargeDelay==0 && distance>=25 && distance<=13*13) {
                begin(boss,target,Move.CHARGE,boss.level().players());
                return;
            }
        }
        boss.getLookControl().setLookAt(target,20,20);
        if (boss.tickCount%10==0) boss.getNavigation().moveTo(target,1);
    }

    void begin(GoldenSovereign boss,Player target,Move move,List<? extends Player> nearby) {
        stop(boss);
        heading=offset(boss,target).normalize();
        if (heading.lengthSqr()<.5) heading=Vec3.directionFromRotation(0,boss.getYRot());
        face(boss);
        present.clear();
        for (var p:nearby) {
            if (boss.canAttack(p) && boss.distanceToSqr(p)<18*18 && clear(boss,p)) present.add(p.getId());
        }
        recovery=0;
        if (move==Move.CHARGE) chargeDelay=80;
        boss.pose(move,0);
        boss.playSound(switch (move) {
            case CHARGE -> SoundEvents.PIGLIN_BRUTE_ANGRY;
            case CLEAVE -> SoundEvents.ARMOR_EQUIP_IRON.value();
            case STOMP -> SoundEvents.IRON_GOLEM_STEP;
            default -> SoundEvents.PIGLIN_BRUTE_AMBIENT;
        },1,.78f);
    }

    void advance(GoldenSovereign boss,List<? extends Player> nearby) {
        Move move=boss.move();
        int age=boss.moveAge()+1;
        face(boss);
        boss.pose(move,age);
        if (recovery>0) {
            if (--recovery==0) reset(boss);
            return;
        }
        if (age<move.windup) return;
        boolean hit=false;
        for (var p:nearby) {
            if (!present.contains(p.getId()) || !boss.canAttack(p) || !inReach(boss,p,move) || !clear(boss,p)) continue;
            strike(boss,p,move);
            hit=true;
            if (move==Move.CHARGE || move==Move.GRAB) break;
        }
        if (move==Move.CHARGE && !hit && age<move.windup+16 && !boss.horizontalCollision && canRush(boss)) {
            boss.setDeltaMovement(heading.x*.78,boss.getDeltaMovement().y,heading.z*.78);
            if ((age&3)==0) boss.playSound(SoundEvents.IRON_GOLEM_STEP,1,.8f);
            return;
        }
        stop(boss);
        if (move==Move.CHARGE) boss.pose(move,move.windup+16);
        recovery=switch (move) {
            case CLEAVE -> hit?18:36;
            case CHARGE -> 21;
            case STOMP -> 24;
            default -> 18;
        };
        boss.playSound(switch (move) {
            case CLEAVE -> hit?SoundEvents.IRON_GOLEM_ATTACK:SoundEvents.PLAYER_ATTACK_SWEEP;
            case STOMP -> SoundEvents.ANVIL_LAND;
            default -> SoundEvents.IRON_GOLEM_STEP;
        },1,.8f);
    }

    private boolean canRush(GoldenSovereign boss) {
        var next=boss.position().add(heading.scale(.78));
        var floor=BlockPos.containing(next.add(0,-.15,0));
        var level=boss.level();
        return boss.inCourt(next) && level.isLoaded(floor) && level.getWorldBorder().isWithinBounds(floor)
                && level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP)
                && level.getFluidState(floor.above()).isEmpty();
    }

    boolean inReach(GoldenSovereign boss,Player p,Move move) {
        Vec3 relative=offset(boss,p);
        double d=relative.lengthSqr(), height=p.getY()-boss.getY();
        double dot=relative.normalize().dot(heading);
        if (Math.abs(height)>=2.5) return false;
        return switch (move) {
            case CHARGE -> d<=1.9*1.9 && dot>=0;
            case CLEAVE -> d<=4*4 && dot>=.46;
            case STOMP -> d<=4.25*4.25 && Math.abs(height)<.85;
            case GRAB -> d<=3.5*3.5 && dot>=.82;
            default -> false;
        };
    }

    static void strike(GoldenSovereign boss,Player target,Move move) {
        var source=boss.damageSources().mobAttack(boss);
        var shield=target.getUseItem().getItem();
        boolean blocked=move==Move.CLEAVE && target.isDamageSourceBlocked(source);
        float power=(float)boss.getAttributeValue(Attributes.ATTACK_DAMAGE);
        boolean hurt=target.hurt(source,power*switch (move) {
            case CLEAVE -> 1.45f;
            case STOMP -> .8f;
            case GRAB -> .6f;
            default -> 1f;
        });
        if (blocked && !hurt && target.isBlocking()) {
            target.getCooldowns().addCooldown(shield,70);
            target.stopUsingItem();
            boss.playSound(SoundEvents.SHIELD_BREAK,.9f,.85f);
        }
        if (!hurt || !target.isAlive()) return;
        Vec3 away=offset(boss,target).normalize();
        if (move==Move.GRAB) {
            // A short physical tug can be resisted by stepping aside. Never teleport or mount the victim.
            target.setDeltaMovement(-away.x*.57,.23,-away.z*.57);
        } else {
            target.knockback(move==Move.CHARGE?1.05:.62,-away.x,-away.z);
        }
        target.hurtMarked=true;
    }
}
