package dev.theancientsouls.combat;

import dev.theancientsouls.delve.BossArts;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.expedition.CinderWheel;
import dev.theancientsouls.realms.RealmArts;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A single observed enemy, never a list of nearby entities or a forecast of its next attack. */
public record BattleSight(int subject, int affixes, int stars, int phase, Move move, int left, int total) {
    public enum Move {
        NONE, FAULT, QUAKE, BRAND, BREATH, THREAD, GAZE, PRESSURE, CURRENT,
        HEAT, QUENCH, GRAVITY, ORBIT, CROSS, DIAGONAL, RECOVER
    }
    public record Cast(Move move,int left,int total) {
        public Cast(String name,int left,int total) { this(Move.valueOf(name),left,total); }
    }

    static final BattleSight NONE=new BattleSight(0,0,0,0,Move.NONE,0,0);
    private static final double RANGE=18;

    public static boolean visible(Player viewer,Entity target) {
        if (!(target instanceof Mob mob) || !mob.isAlive() || mob.isRemoved() || mob.level()!=viewer.level()
                || mob.isInvisibleTo(viewer) || viewer.distanceToSqr(mob)>RANGE*RANGE) return false;
        // A view ray may touch a neighbouring chunk. Never generate or synchronously fetch one for the HUD.
        var bounds=new AABB(viewer.getEyePosition(),mob.getEyePosition()).inflate(.01);
        for (int x=(int)Math.floor(bounds.minX)>>4;x<=(int)Math.floor(bounds.maxX)>>4;x++)
            for (int z=(int)Math.floor(bounds.minZ)>>4;z<=(int)Math.floor(bounds.maxZ)>>4;z++)
                if (!viewer.level().hasChunk(x,z)) return false;
        return viewer.hasLineOfSight(mob);
    }

    private static BattleSight boss(Mob mob,boolean second,Cast cast) {
        return new BattleSight(mob.getId(),0,0,second?2:1,cast==null?Move.NONE:cast.move(),
                cast==null?0:cast.left(),cast==null?0:cast.total());
    }

    private static boolean candidate(Mob mob) {
        return mob instanceof DelveBoss || mob instanceof Stray || mob.getPersistentData().getBoolean(Elites.ELITE);
    }

    static BattleSight observe(ServerPlayer p) {
        if (p.isSpectator() || !p.isAlive() || p.getCamera()!=p) return NONE;
        double best=Double.POSITIVE_INFINITY;
        BattleSight focus=NONE;
        int aimed=-1;
        for (var mob:p.serverLevel().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(RANGE),BattleSight::candidate)) {
            if (mob instanceof DelveBoss lord) {
                if (lord.validTarget(p) && visible(p,lord))
                    return boss(lord,lord.secondPhase(),lord.rank()>=4 ? RealmArts.current(lord) : BossArts.current(lord));
                continue;
            }
            if (mob instanceof Stray && mob.getPersistentData().contains("Wheel")) {
                var cast=CinderWheel.current(p,mob);
                if (cast!=null && visible(p,mob)) return boss(mob,mob.getHealth()*2<=mob.getMaxHealth(),cast);
            }
            int mask=Elites.badges(mob);
            if (mask==0) continue;
            if (aimed==-1) {
                Vec3 eye=p.getEyePosition(), end=eye.add(p.getLookAngle().scale(RANGE));
                var hit=ProjectileUtil.getEntityHitResult(p,eye,end,new AABB(eye,end).inflate(1),
                        e->!e.isSpectator() && e.isPickable(),RANGE*RANGE);
                aimed=hit==null ? 0 : hit.getEntity().getId();
            }
            boolean pointed=mob.getId()==aimed;
            double distance=p.distanceToSqr(mob);
            if (!pointed && (distance>16 || distance>=best) || !visible(p,mob)) continue;
            best=pointed ? -1 : distance;
            focus=new BattleSight(mob.getId(),mask,Elites.stars(mob),0,Move.NONE,0,0);
        }
        return focus;
    }
}
