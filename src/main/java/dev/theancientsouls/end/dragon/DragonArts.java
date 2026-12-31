package dev.theancientsouls.end.dragon;

import dev.theancientsouls.events.EventEncounters;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class DragonArts {
    static final int BITE=0,CLAW=1,TAIL=2;
    private DragonArts() {}

    static boolean eligible(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.isCreative() && !p.isRemoved()
                && p.position().horizontalDistanceSqr()<=90*90 && p.getY()>25 && p.getY()<160;
    }

    private static boolean clear(EnderDragon dragon,Vec3 from,Player target) {
        return dragon.level().clip(new ClipContext(from,target.getEyePosition(),ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,dragon)).getType()==HitResult.Type.MISS;
    }

    private static Vec3 forward(EnderDragon dragon) {
        double angle=Math.toRadians(dragon.getYRot());
        return new Vec3(Math.sin(angle),0,-Math.cos(angle));
    }

    static void breath(ServerLevel level,EnderDragon dragon,Player player) {
        Vec3 mouth=dragon.position().add(forward(dragon).scale(6.5)).add(0,1,0);
        if (!clear(dragon,mouth,player)) return;
        var shot=new DragonFireball(level,dragon,player.getEyePosition().subtract(mouth).normalize());
        shot.setPos(mouth);
        level.addFreshEntity(shot);
        dragon.playSound(SoundEvents.ENDER_DRAGON_SHOOT,2,1);
    }

    static void swoop(ServerLevel level,EnderDragon dragon) {
        dragon.playSound(SoundEvents.ENDER_DRAGON_FLAP,2,.75f);
        for (var p:level.getEntitiesOfClass(Player.class,new AABB(dragon.blockPosition()).inflate(5),DragonArts::eligible))
            if (p.distanceToSqr(dragon)<25 && clear(dragon,dragon.position(),p))
                p.hurt(dragon.damageSources().mobAttack(dragon),10);
    }

    static void melee(ServerLevel level,EnderDragon dragon,int kind) {
        var axis=forward(dragon);
        dragon.playSound(kind==BITE ? SoundEvents.ENDER_DRAGON_SHOOT : SoundEvents.ENDER_DRAGON_FLAP,2,.7f);
        for (var p:level.getEntitiesOfClass(Player.class,new AABB(dragon.blockPosition()).inflate(11,4,11),DragonArts::eligible)) {
            Vec3 offset=p.position().subtract(dragon.position());
            if (Math.abs(offset.y)>3 || !clear(dragon,dragon.position(),p)) continue;
            double along=axis.dot(offset),side=Math.abs(axis.x*offset.z-axis.z*offset.x);
            boolean hit=switch(kind) {
                case BITE -> along>=3 && along<=9 && side<=2.1;
                case CLAW -> along>=0 && along<=5 && side<=6;
                case TAIL -> along<=-1 && along>=-10 && side<=4;
                default -> false;
            };
            if (hit) p.hurt(dragon.damageSources().mobAttack(dragon),kind==BITE ? 12 : 9);
        }
        // Use the actual limb direction. No telegraph circle or damaging blocks.
        var origin=dragon.position().add(axis.scale(kind==BITE?6:kind==CLAW?3:-6));
        level.sendParticles(ParticleTypes.SWEEP_ATTACK,origin.x,origin.y,origin.z,5,1.2,.3,1.2,0);
    }

    static void rift(ServerLevel level,Player player,CompoundTag state) {
        var spot=player.position();
        state.putLong("Rift",level.getGameTime()+46);
        state.putDouble("RX",spot.x);
        state.putDouble("RY",spot.y);
        state.putDouble("RZ",spot.z);
    }

    static void riftTick(ServerLevel level,EnderDragon dragon,CompoundTag state) {
        if (!state.contains("Rift")) return;
        long left=state.getLong("Rift")-level.getGameTime();
        if (left<=0 || left>46) { state.remove("Rift"); return; }
        double x=state.getDouble("RX"),y=state.getDouble("RY"),z=state.getDouble("RZ");
        level.sendParticles(ParticleTypes.REVERSE_PORTAL,x,y+1,z,18,.25,.55,1.15,.025);
        // The rift opens for ten ticks before contact damage starts. No gravity pulses until it closes.
        if (left>36 || left%12!=0) return;
        var cut=new AABB(x-.45,y,z-2,x+.45,y+2,z+2);
        var center=new Vec3(x,y+1,z);
        for (var p:level.getEntitiesOfClass(Player.class,cut,DragonArts::eligible))
            if (clear(dragon,center,p)) p.hurt(dragon.damageSources().mobAttack(dragon),5);
    }

    static Vec3 impulse(Vec3 offset) {
        var horizontal=offset.multiply(1,0,1);
        double distance=horizontal.lengthSqr();
        if (distance<.1 || distance>14*14 || Math.abs(offset.y)>4) return Vec3.ZERO;
        return horizontal.normalize().scale(distance<=6*6?.32:-.3);
    }

    static void gravity(ServerLevel level,EnderDragon dragon) {
        dragon.playSound(SoundEvents.ENDERMAN_TELEPORT,1.6f,.65f);
        for (var p:level.getEntitiesOfClass(Player.class,new AABB(dragon.blockPosition()).inflate(15,5,15),DragonArts::eligible)) {
            if (p.isShiftKeyDown() || !clear(dragon,dragon.position(),p)) continue;
            Vec3 vector=impulse(p.position().subtract(dragon.position()));
            if (vector.lengthSqr()==0 || !EventEncounters.safePull(level,p,vector)) continue;
            p.push(vector.x,0,vector.z);
            p.hurtMarked=true;
        }
    }
}
