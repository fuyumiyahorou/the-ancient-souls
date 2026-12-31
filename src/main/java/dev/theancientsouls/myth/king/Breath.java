package dev.theancientsouls.myth.king;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/** Three independent lock-ons. The last 28 ticks are fully committed to the old aim. */
final class Breath {
    private final int index;
    private int clock,turn;
    private Vec3 aim=Vec3.ZERO;

    Breath(int index) { this.index=index; }
    void clear(DragonKing king) {
        clock=turn=0;
        aim=Vec3.ZERO;
        king.aim(index,0);
    }
    static int pack(Vec3 aim,int opening) {
        int yaw=(int)Math.round(Math.toDegrees(Math.atan2(aim.x,aim.z)));
        int pitch=(int)Math.round(Math.toDegrees(-Math.asin(aim.y)));
        return (yaw&65535)<<16 | (pitch&255)<<8 | opening;
    }
    void step(DragonKing king,ServerLevel world,List<ServerPlayer> players) {
        var mouth=king.mouth(index);
        int power=3-king.survivors();
        if (++clock==1) {
            var player=players.get((index+turn++)%players.size());
            aim=player.getBoundingBox().getCenter().subtract(mouth).normalize();
            world.playSound(null,BlockPos.containing(mouth),switch(index) {
                case 0->SoundEvents.BLAZE_SHOOT;
                case 1->SoundEvents.GLASS_BREAK;
                default->SoundEvents.TRIDENT_THUNDER.value();
            },SoundSource.HOSTILE,.8f,.68f+index*.16f);
        }
        int elapsed=clock-29;
        if (elapsed<=12) {
            var direction=ray(elapsed);
            king.aim(index,pack(direction,Math.min(clock,24)));
            if (elapsed>=0 && (index==2?elapsed==6:elapsed%3==0))
                release(king,world,players,mouth,direction,power);
        } else if (elapsed==13) king.aim(index,0);
        if (clock>=100+index*6-power*17) clock=0;
    }
    private Vec3 ray(int elapsed) {
        if (index==2) return aim;
        float arc=(index==0?1:-1)*.052f*(Math.max(0,elapsed)-6);
        return aim.yRot(arc);
    }
    private void release(DragonKing king,ServerLevel world,List<ServerPlayer> players,Vec3 from,Vec3 direction,int power) {
        double range=DragonKing.RANGE+5;
        for (int i=1;i<=range;i++) if (!world.hasChunkAt(BlockPos.containing(from.add(direction.scale(i))))) {
            range=i-1;
            break;
        }
        var end=world.clip(new ClipContext(from,from.add(direction.scale(range)),ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,king)).getLocation();
        double reach=from.distanceTo(end);
        var particle=switch(index) {
            case 0->ParticleTypes.FLAME;
            case 1->ParticleTypes.SNOWFLAKE;
            default->ParticleTypes.ELECTRIC_SPARK;
        };
        for(double d=.65;d<reach;d+=.72) {
            var p=from.add(direction.scale(d));
            world.sendParticles(particle,p.x,p.y,p.z,3,.23,.23,.23,.014);
        }
        for(var p:players) {
            if (!king.targetable(p)) continue;
            var center=p.getBoundingBox().getCenter();
            double d=center.subtract(from).dot(direction);
            double width=index==1?1.42:index==2?1.12:.96;
            if (d<0 || d>reach+.1 || center.distanceToSqr(from.add(direction.scale(d)))>width*width) continue;
            float damage=(float)king.getAttributeValue(Attributes.ATTACK_DAMAGE)*(index==2?1.18f:index==0?.91f:.73f);
            if (!p.hurt(world.damageSources().mobAttack(king),damage*(1+.26f*power))) continue;
            if (index==0) p.igniteForSeconds(2);
            else if (index==1) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,44,0));
            else p.knockback(.8,-direction.x,-direction.z);
        }
    }
}
