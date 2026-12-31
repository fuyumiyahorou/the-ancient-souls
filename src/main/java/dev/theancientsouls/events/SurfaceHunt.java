package dev.theancientsouls.events;

import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.mixin.SpawnBudgetAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.EventHooks;

/** One optional surface candidate per pulse. All counters are sampled on the server thread only. */
public final class SurfaceHunt {
    private SurfaceHunt() {}

    public record Stats(long pulses,long columns,long budget,long placements,long added) {}
    private static long pulses,columns,budget,placements,added;
    private static boolean checking;

    public static Stats stats() { return new Stats(pulses,columns,budget,placements,added); }
    public static boolean checking() { return checking; }

    public static void pulse(ServerLevel level,NaturalSpawner.SpawnState state) {
        if (checking) return;
        if (WorldEvents.data(level).incident!=null) {
            checking=true;
            try { Incursion.pulse(level,(SpawnBudgetAccess)state); }
            finally { checking=false; }
            return;
        }
        var window=WorldEvents.current(level);
        if (window==null || window.kind()!=EventKind.HUNT) return;
        long age=level.getGameTime()-window.start();
        if (age<0 || age%100!=1) return;
        var players=level.players();
        int n=players.size();
        for (int i=0;i<n;i++) {
            var player=players.get((int)((age/100+i)%n));
            if (!WorldEvents.eligible(player) || player.getAbilities().flying || player.isFallFlying()
                    || !window.contains(player.blockPosition())
                    || !WorldEvents.habitat(level,player.blockPosition(),EventKind.HUNT)
                    || EventEncounters.atCamp(level,player.blockPosition())) continue;
            if (!level.getEntitiesOfClass(RimeLurker.class,new AABB(player.blockPosition()).inflate(64),
                    RimeLurker::isAlive).isEmpty()) continue;
            checking=true;
            pulses++;
            try {
                attempt(level,window,player,(SpawnBudgetAccess)state,RandomSource.create(level.getSeed()^window.id()^age));
            } finally {
                checking=false;
            }
            return;
        }
    }

    private static void attempt(ServerLevel level,WorldEvents.Window window,ServerPlayer player,
                                SpawnBudgetAccess state,RandomSource random) {
        var source=level.getChunkSource();
        var type=RimeLurker.TYPE.get();
        var origin=player.blockPosition();
        BlockPos fallback=null;
        int rays=0;
        for (int i=0;i<80 && rays<8;i++) {
            double angle=random.nextDouble()*Math.PI*2;
            int distance=25+random.nextInt(13);
            int x=origin.getX()+(int)Math.round(Math.cos(angle)*distance);
            int z=origin.getZ()+(int)Math.round(Math.sin(angle)*distance);
            columns++;
            var chunk=source.getChunkNow(x>>4,z>>4);
            if (chunk==null || !level.isNaturalSpawningAllowed(chunk.getPos())
                    || !state.ancient$budget(MobCategory.MONSTER,chunk.getPos())) continue;
            budget++;
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+1,z);
            var at=pos.getBottomCenter();
            if (!window.contains(pos) || player.distanceToSqr(at)>4096 || level.getSharedSpawnPos().closerToCenterThan(at,24)
                    || level.getNearestPlayer(at.x,at.y,at.z,24.01,false)!=null
                    || !WorldEvents.habitat(level,pos,EventKind.HUNT)
                    || !SpawnPlacements.isSpawnPositionOk(type,level,pos)) continue;
            var table=source.getGenerator().getMobsAt(level.getBiome(pos),level.structureManager(),MobCategory.MONSTER,pos);
            if (EventHooks.getPotentialSpawns(level,MobCategory.MONSTER,pos,table).unwrap().stream()
                    .noneMatch(m->m.type==type && m.getWeight().asInt()>0)) continue;
            placements++;
            if (!SpawnPlacements.checkSpawnRules(type,level,MobSpawnType.NATURAL,pos,level.random)
                    || !level.noCollision(type.getSpawnAABB(at.x,at.y,at.z))
                    || !state.ancient$potential(type,pos,chunk) || EventEncounters.atCamp(level,pos)) continue;
            if (fallback==null) fallback=pos;
            // Prefer a visible ridge. Never load an intervening chunk just for the view check.
            rays++;
            if (loaded(level,origin,pos) && level.clip(new ClipContext(player.getEyePosition(),
                    at.add(0,type.getDimensions().eyeHeight(),0),ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    player)).getType()==HitResult.Type.MISS) {
                fallback=pos;
                break;
            }
        }
        if (fallback!=null) {
            var pos=fallback;
            var at=pos.getBottomCenter();
            var chunk=source.getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if (chunk==null || !state.ancient$budget(MobCategory.MONSTER,chunk.getPos())
                    || !state.ancient$potential(type,pos,chunk)) return;
            var mob=type.create(level);
            if (mob==null) return;
            mob.moveTo(at.x,at.y,at.z,random.nextFloat()*360,0);
            if (!EventHooks.checkSpawnPosition(mob,level,MobSpawnType.NATURAL)) return;
            EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.NATURAL,null);
            if (!mob.isSpawnCancelled() && mob.getSpawnType()==MobSpawnType.NATURAL
                    && EventEncounters.id(mob)==window.id() && mob.blockPosition().equals(pos)
                    && level.addFreshEntity(mob)) {
                state.ancient$account(mob,chunk);
                added++;
            }
        }
    }

    private static boolean loaded(ServerLevel level,BlockPos a,BlockPos b) {
        for (int cx=Math.min(a.getX(),b.getX())>>4;cx<=Math.max(a.getX(),b.getX())>>4;cx++)
            for (int cz=Math.min(a.getZ(),b.getZ())>>4;cz<=Math.max(a.getZ(),b.getZ())>>4;cz++)
                if (level.getChunkSource().getChunkNow(cx,cz)==null) return false;
        return true;
    }
}
