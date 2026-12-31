package dev.theancientsouls.expedition;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** The copper inlays predict the next cut. Below half health the safe lanes move inwards or outwards. */
public final class CinderWheel {
    private CinderWheel() {}

    private static int impact(int stage) { return 100-stage*6; }

    public static dev.theancientsouls.combat.BattleSight.Cast current(net.minecraft.server.level.ServerPlayer player,Mob mob) {
        if (!SpireBattle.isLord(mob)) return null;
        var chunk=SpireBattle.home(mob);
        if (chunk==null || !SpireBattle.inside(player,TrialSpire.center(chunk),TrialSpire.floors(chunk)-1)) return null;
        var data=mob.getPersistentData();
        int time=data.getInt("Wheel");
        if (time<=0 || data.getInt("Idle")>0) return null;
        int stage=SpireBattle.combatStage(TrialSpire.record(chunk),TrialSpire.floors(chunk)-1);
        if (stage<1 || stage>6) return null;
        int impact=impact(stage);
        if (time>=impact+16) return null;
        if (time>=impact) return new dev.theancientsouls.combat.BattleSight.Cast("RECOVER",impact+16-time,16);
        return new dev.theancientsouls.combat.BattleSight.Cast((data.getInt("Phase")&1)==0 ? "CROSS" : "DIAGONAL",
                impact-time,impact);
    }

    static boolean hit(int phase,boolean enraged,double x,double z) {
        if ((phase&1)==0 ? Math.min(Math.abs(x),Math.abs(z))<.78 : Math.abs(Math.abs(x)-Math.abs(z))<1.1) return true;
        return enraged && ((phase&1)==0 ? x*x+z*z>=16 : x*x+z*z<=6.25);
    }

    static void tick(ServerLevel level,Mob mob,BlockPos base,Vec3 center,int stage) {
        var data=mob.getPersistentData();
        int time=data.getInt("Wheel")+1;
        int phase=data.getInt("Phase");
        int impact=impact(stage);
        data.putInt("Wheel",time);
        int left=impact-time;
        // Snapshot enrage before the telegraph. Crossing half health during wind-up cannot move safe lanes.
        if (left==36) {
            data.putBoolean("Ring",mob.getHealth()*2<=mob.getMaxHealth());
            mob.getNavigation().stop();
            mob.setNoAi(true);
            mob.playSound(SoundEvents.FIRECHARGE_USE,1,.65f);
        }
        boolean ring=data.getBoolean("Ring");
        if (left==36 || left==20 || left==7) {
            mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND,true);
            mob.playSound(SoundEvents.AMETHYST_BLOCK_CHIME,1,left==7?1.75f:.85f);
            level.sendParticles(ParticleTypes.FLAME,mob.getX(),mob.getEyeY(),mob.getZ(),9,.28,.12,.28,.008);
            for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++)
                if (hit(phase,ring,x,z))
                    level.sendParticles(ParticleTypes.SMALL_FLAME,center.x+x,center.y+.15,center.z+z,
                            4,.2,.05,.2,.004);
        }
        if (time==impact) {
            mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND,true);
            mob.getNavigation().stop();
            mob.setNoAi(true);
            mob.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,1.3f,.7f);
            level.sendParticles(ParticleTypes.FLAME,mob.getX(),mob.getY()+1,mob.getZ(),10,.5,.25,.5,.02);
            int roof=(int)(center.y-base.getY()-1)/5;
            for (var player : java.util.List.copyOf(level.players())) {
                if (!mob.isAlive() || player.level()!=level
                        || !SpireBattle.inside(player,base,roof) || !mob.hasLineOfSight(player)) continue;
                if (hit(phase,ring,player.getX()-center.x,player.getZ()-center.z))
                    player.hurt(level.damageSources().mobAttack(mob),4+stage);
            }
        }
        if (time>=impact+16) {
            data.putInt("Wheel",0);
            data.putInt("Phase",phase^1);
            mob.setNoAi(false);
        }
    }
}
