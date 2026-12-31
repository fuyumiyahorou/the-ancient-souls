package dev.theancientsouls.end.army;

import dev.theancientsouls.end.army.EndLegion.Move;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

/** A locked line or arc hits only its intended opponent. Teleports move the wielder, never the victim. */
final class BladeDance {
    int sequence;
    private int remaining,evadeAt=-1;
    private LivingEntity opponent;
    private Vec3 direction=Vec3.ZERO;

    static boolean ranged(DamageSource hit) {
        return hit.getDirectEntity() instanceof Projectile || hit.is(DamageTypeTags.IS_PROJECTILE)
                || hit.is(DamageTypes.ARROW) || hit.is(DamageTypes.TRIDENT) || hit.is(DamageTypes.THROWN)
                || hit.is(DamageTypes.INDIRECT_MAGIC) || hit.getEntity() instanceof Player && hit.getDirectEntity()!=hit.getEntity();
    }

    boolean avoid(EndLegion king,DamageSource hit) {
        if (ranged(hit)) {
            if (king.tickCount>=evadeAt && king.move()==Move.IDLE && hit.getEntity() instanceof Player p
                    && king.canAttack(p) && king.hasLineOfSight(p)) {
                evadeAt=king.tickCount+45;
                flank(king,p);
            }
            return true;
        }
        if (king.move()!=Move.GUARD || !hit.is(DamageTypes.PLAYER_ATTACK)
                || !(hit.getDirectEntity() instanceof Player player) || !king.canAttack(player)) return false;
        Vec3 incoming=flat(player.position().subtract(king.position()));
        if (direction.dot(incoming)<=0) return false;
        opponent=player;
        king.setTarget(player);
        lock(king,player);
        king.pose(Move.RIPOSTE,0);
        king.playSound(SoundEvents.SHIELD_BLOCK,1,1.3f);
        return true;
    }

    private static Vec3 flat(Vec3 d) { return d.multiply(1,0,1).normalize(); }

    private static void face(EndLegion king,Vec3 dir) {
        float yaw=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
        king.setYRot(yaw);
        king.setYHeadRot(yaw);
        king.setYBodyRot(yaw);
    }

    void lock(EndLegion king,LivingEntity foe) {
        direction=flat(foe.position().subtract(king.position()));
        if (direction.lengthSqr()<.5) direction=flat(king.getLookAngle());
        face(king,direction);
    }

    boolean land(EndLegion king,Vec3 at) {
        if (!(king.level() instanceof ServerLevel level)) return false;
        var center=BlockPos.containing(at);
        for (int radius=0;radius<=3;radius++) for (int dx=-radius;dx<=radius;dx++) for (int dz=-radius;dz<=radius;dz++) {
            if (Math.max(Math.abs(dx),Math.abs(dz))!=radius) continue;
            var pos=center.offset(dx,0,dz);
            if (!king.inside(pos.getBottomCenter()) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.hasChunkAt(pos) || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)) continue;
            var feet=pos.getBottomCenter();
            var box=king.getBoundingBox().move(feet.subtract(king.position()));
            if (!level.hasChunkAt(BlockPos.containing(box.minX,box.minY,box.minZ))
                    || !level.hasChunkAt(BlockPos.containing(box.maxX,box.maxY,box.maxZ))
                    || !level.noCollision(king,box) || level.containsAnyLiquid(box)
                    || !level.getEntities(king,box,e->e instanceof LivingEntity && e.isAlive()).isEmpty()) continue;
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,king.getX(),king.getY()+1,king.getZ(),24,.4,.65,.4,.05);
            king.getNavigation().stop();
            king.moveTo(feet.x,feet.y,feet.z,king.getYRot(),0);
            king.resetFallDistance();
            king.setDeltaMovement(Vec3.ZERO);
            king.playSound(SoundEvents.ENDERMAN_TELEPORT,.8f,1.3f);
            return true;
        }
        return false;
    }

    private void flank(EndLegion king,LivingEntity foe) {
        var home=EndLegion.home(king);
        if (home==null) return;
        Vec3 side=flat(foe.getLookAngle()).yRot((remaining%2==0?1:-1)*1.5708f).scale(2.6);
        var target=new Vec3(foe.getX(),home.getY(),foe.getZ());
        if (!land(king,target.add(side))) land(king,target.subtract(side));
        lock(king,foe);
    }

    void cancel(EndLegion king) {
        if (king.move()!=Move.IDLE) king.pose(Move.IDLE,0);
        remaining=0;
        opponent=null;
    }

    void step(EndLegion king,LivingEntity target) {
        if (target==null || !king.canAttack(target) || opponent!=null && opponent!=target) {
            cancel(king);
            king.getNavigation().stop();
            return;
        }
        int age=king.age()+1;
        switch (king.move()) {
            case IDLE -> {
                if (!king.hasLineOfSight(target)) {
                    if (king.tickCount%20==0) king.getNavigation().moveTo(target,1);
                    return;
                }
                opponent=target;
                king.getNavigation().stop();
                lock(king,target);
                int stage=sequence;
                sequence=(sequence+1)%4;
                if (stage==1) {
                    king.pose(Move.GUARD,0);
                    king.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(),.7f,1.4f);
                } else if (stage==3) {
                    king.pose(Move.CUT,0);
                    king.playSound(SoundEvents.ENDERMAN_SCREAM,.55f,1.6f);
                } else {
                    remaining=stage==0?1:3;
                    flank(king,target);
                    king.pose(Move.FLANK,0);
                }
            }
            case GUARD -> {
                face(king,direction);
                if (age>=32) king.pose(Move.RECOVER,0);
                else king.pose(Move.GUARD,age);
            }
            case FLANK, RIPOSTE, CUT -> {
                face(king,direction);
                int wait=king.move()==Move.CUT?26:king.move()==Move.FLANK?15:9;
                if (age<wait) { king.pose(king.move(),age); return; }
                strike(king,target,king.move()==Move.CUT);
                if (king.move()==Move.FLANK && --remaining>0) {
                    flank(king,target);
                    king.pose(Move.FLANK,0);
                } else king.pose(Move.RECOVER,0);
            }
            case RECOVER -> {
                if (age>=24) cancel(king);
                else king.pose(Move.RECOVER,age);
            }
        }
    }

    private void strike(EndLegion king,LivingEntity foe,boolean line) {
        king.swing(InteractionHand.MAIN_HAND);
        king.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,1,.72f);
        var level=(ServerLevel)king.level();
        var d=foe.position().subtract(king.position());
        if (line) {
            for (int i=1;i<=28;i++) {
                var at=king.position().add(direction.scale(i*.5)).add(0,1,0);
                if (!king.inside(at) || !level.hasChunkAt(BlockPos.containing(at))
                        || level.getBlockState(BlockPos.containing(at)).isSolid()) break;
                level.sendParticles(ParticleTypes.END_ROD,at.x,at.y,at.z,3,.15,.45,.15,.004);
            }
            if (d.dot(direction)<0 || d.dot(direction)>14 || Math.abs(d.x*direction.z-d.z*direction.x)>.95
                    || Math.abs(d.y)>1.6) return;
        } else if (d.lengthSqr()>16 || direction.dot(flat(d))<.27) return;
        if (king.hasLineOfSight(foe)) king.doHurtTarget(foe);
    }
}
