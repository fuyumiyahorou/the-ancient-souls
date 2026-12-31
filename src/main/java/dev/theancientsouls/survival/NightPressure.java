package dev.theancientsouls.survival;

import dev.theancientsouls.ecology.SpawnRefuge;
import dev.theancientsouls.expedition.Hunters;
import dev.theancientsouls.mixin.SpawnBudgetAccess;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import dev.theancientsouls.ecology.ThreatAlerts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Surface noise attracts an investigation of one position. Vanilla AI alone decides whom to attack. */
@EventBusSubscriber(modid=MOD_ID)
public final class NightPressure {
    private NightPressure() {}

    private static final Direction[] ADJACENT=Direction.values();
    private static final int WARN=12, ALERT=30, COOLDOWN=800;
    private static final String AGE=MOD_ID+":night_age", REST=MOD_ID+":night_rest",
            WHEN=MOD_ID+":night_disconnect", SCORE=MOD_ID+":night_noise", DAY=MOD_ID+":night_day";
    private static final Map<ServerPlayer,Trace> TRACES=new WeakHashMap<>();
    private static final EntityTypeTest<Entity,Mob> MOBS=EntityTypeTest.forClass(Mob.class);

    static final class Trace {
        int score, searches;
        long retry;
        boolean cooling;
        WeakReference<Mob> investigator;
        Path path;

        void stop() {
            score=searches=0;
            var mob=investigator==null ? null : investigator.get();
            // Never cancel another goal, path or fight acquired after the investigation.
            if (mob!=null && mob.getTarget()==null && mob.getNavigation().getPath()==path)
                mob.getNavigation().stop();
            investigator=null;
            path=null;
        }
    }

    public static int exposure(ServerPlayer player) {
        var trace=TRACES.get(player);
        return trace==null ? 0 : trace.score;
    }

    public static int investigations(ServerPlayer player) {
        var trace=TRACES.get(player);
        return trace==null ? 0 : trace.searches;
    }

    static boolean enabled(ServerLevel level) {
        long time=Math.floorMod(level.getDayTime(),24000L);
        return time>=13000 && time<23000 && level.dimension()==Level.OVERWORLD
                && level.getDifficulty()!=Difficulty.PEACEFUL && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
    }

    // Ignore leaves, tolerate short jumps and open lean-tos, exclude caves and sealed rooms.
    static boolean exposed(ServerLevel level,BlockPos pos) {
        int x=pos.getX(), z=pos.getZ();
        var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
        if (chunk==null || !level.getWorldBorder().isWithinBounds(pos)
                || level.getBrightness(LightLayer.BLOCK,pos)>=8 || !chunk.getFluidState(pos).isEmpty()) return false;
        int above=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-pos.getY();
        if (above< -3 || above>4 && !openGround(level,pos) || above>0 && ThermalExposure.enclosed(level,pos)) return false;
        return !nearLight(level,pos,8);
    }

    // A single high block is not a cave. Require adjacent ground at walking height
    // on at least three sides before overriding the surface cutoff.
    private static boolean openGround(ServerLevel level,BlockPos pos) {
        int open=0;
        for (var dir:Direction.Plane.HORIZONTAL) {
            var side=pos.relative(dir);
            var chunk=level.getChunkSource().getChunkNow(side.getX()>>4,side.getZ()>>4);
            if (chunk==null) continue;
            int height=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,side.getX(),side.getZ());
            if (height>=pos.getY()-2 && height<=pos.getY()) open++;
        }
        return open>=3;
    }

    /** Give a just-placed source credit before the light engine processes its update. */
    public static boolean nearLight(ServerLevel level,BlockPos pos,int threshold) {
        var view=new LoadedTerrain(level);
        if (view.getBlockState(pos).getLightEmission(view,pos)>=threshold) return true;
        for (var direction:ADJACENT) {
            var next=pos.relative(direction);
            if (view.getBlockState(next).getLightEmission(view,next)>threshold) return true;
        }
        return false;
    }

    static boolean ridingAway(ServerPlayer p) {
        if (!p.isPassenger()) return false;
        var mount=p.getRootVehicle();
        if (mount.isInWater() || mount.isUnderWater()) return true;
        if (!(mount instanceof Boat)) return !mount.onGround();
        var view=new LoadedTerrain(p.serverLevel());
        return !view.getFluidState(mount.blockPosition()).isEmpty()
                || !view.getFluidState(mount.blockPosition().below()).isEmpty();
    }

    private static boolean vulnerable(ServerPlayer p) {
        return p.tickCount>=600-p.getPersistentData().getInt(AGE) && !(p instanceof FakePlayer) && p.isAlive() && !p.isRemoved()
                && !p.isSpectator() && !p.isCreative() && !p.hasDisconnected() && !p.isSleeping()
                && !p.isChangingDimension() && !ridingAway(p) && !p.getAbilities().flying && !p.isFallFlying()
                && !p.isInWater() && !p.isInvisible() && !p.isInvulnerable()
                && !SpawnRefuge.protects(p.level(),p.blockPosition()) && exposed(p.serverLevel(),p.blockPosition())
                && !p.serverLevel().isCloseToVillage(p.blockPosition(),2);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && (p.tickCount+p.getId())%20==0) sample(p);
    }

    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var tag=p.getPersistentData();
        tag.putInt(AGE,Math.min(600,tag.getInt(AGE)+Math.min(600,p.tickCount)));
        var trace=TRACES.get(p);
        if (trace!=null && !trace.cooling && trace.score>0 && p.isAlive() && enabled(p.serverLevel())) {
            tag.putLong(WHEN,p.level().getGameTime());
            tag.putLong(DAY,Math.floorDiv(p.level().getDayTime(),24000));
            tag.putInt(SCORE,trace.score);
        }
        reset(p);
    }

    @SubscribeEvent public static void clonePlayer(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer old) || !(event.getEntity() instanceof ServerPlayer p)) return;
        reset(old);
        var tag=p.getPersistentData();
        tag.remove(SCORE);
        // Returning from the End also replaces the entity, but is not a death.
        tag.putInt(AGE,event.isWasDeath()?0:Math.min(600,old.getPersistentData().getInt(AGE)+Math.min(old.tickCount,600)));
        tag.putLong(REST,old.getPersistentData().getLong(REST));
    }

    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) reset(p);
    }

    private static void reset(ServerPlayer player) {
        var trace=TRACES.remove(player);
        if (trace!=null) trace.stop();
    }

    /** The original approach only. Never report a new path issued by another goal. */
    public static boolean investigating(ServerPlayer p,Mob mob) {
        var trace=TRACES.get(p);
        return trace!=null && trace.investigator!=null && trace.investigator.get()==mob
                && enabled(p.serverLevel()) && vulnerable(p) && (mob.getTarget()==p
                || mob.getTarget()==null && mob.getNavigation().getPath()==trace.path && !mob.getNavigation().isDone());
    }

    static void sample(ServerPlayer p) {
        var level=p.serverLevel();
        var tag=p.getPersistentData();
        long now=level.getGameTime();
        int previous=tag.getInt(SCORE);
        if (previous>0) tag.remove(SCORE);
        if (!enabled(level) || !vulnerable(p)) {
            var trace=TRACES.get(p);
            if (trace!=null) {
                trace.stop();
                if (trace.retry<=level.getGameTime()) TRACES.remove(p);
            }
            return;
        }
        var trace=TRACES.computeIfAbsent(p,ignored->new Trace());
        if (tag.getLong(REST)>now) return;
        if (trace.cooling) {
            trace.cooling=false;
            trace.score=0;
        }
        if (previous>0 && now>=tag.getLong(WHEN) && now-tag.getLong(WHEN)<1200
                && tag.getLong(DAY)==Math.floorDiv(level.getDayTime(),24000))
            trace.score=Math.min(WARN-1,previous); // Re-issue a warning before resuming a search.
        int before=trace.score;
        trace.score=Math.min(ALERT,before+(p.isShiftKeyDown()?1:3));
        if (before<WARN && trace.score>=WARN) ThreatAlerts.exposure(p);
    }

    /** Called with the current vanilla spawn budget. One player per five ticks, no catch-up work. */
    public static void pulse(ServerLevel level,NaturalSpawner.SpawnState state) {
        long now=level.getGameTime();
        if (now%5!=0 || TRACES.isEmpty() || !enabled(level)) return;
        var players=level.players();
        if (players.isEmpty()) return;
        var player=players.get(Math.floorMod(now/5,players.size()));
        var trace=TRACES.get(player);
        if (trace==null || trace.cooling || trace.score<ALERT || trace.retry>now || !vulnerable(player)) return;
        trace.retry=now+60;
        var origin=player.blockPosition();
        for (var other:players) if (other.isSleeping() && player.distanceToSqr(other)<48*48) return;

        var locals=new ArrayList<Mob>(32);
        level.getEntities(MOBS,new AABB(origin).inflate(40,8,40),m->m instanceof Enemy && m.isAlive(),locals,32);
        if (!tryLocals(level,player,trace,locals) && locals.size()<8)
            recruit(level,player,trace,(SpawnBudgetAccess)state);
    }

    // True even when both routes failed. A trapped group must not cause extra spawns.
    static boolean tryLocals(ServerLevel level,ServerPlayer player,Trace trace,Iterable<Mob> locals) {
        Mob closest=null, second=null;
        double nearest=40*40, next=nearest;
        for (var mob:locals) {
            double distance=mob.distanceToSqr(player);
            if (distance>=next || !eligible(level,mob,player)) continue;
            if (distance<nearest) {
                next=nearest;
                second=closest;
                nearest=distance;
                closest=mob;
            } else {
                next=distance;
                second=mob;
            }
        }
        if (closest==null) return false;
        int before=trace.searches;
        investigate(level,player,closest,trace);
        if (second!=null && trace.searches==before) investigate(level,player,second,trace);
        return true;
    }

    private static boolean eligible(ServerLevel level,Mob mob,ServerPlayer player) {
        if (mob.getType()!=EntityType.SPIDER && mob.getType()!=EntityType.ZOMBIE) return false;
        return (!(mob instanceof Zombie zombie) || !zombie.canBreakDoors())
                && mob.getSpawnType()==MobSpawnType.NATURAL && !mob.isNoAi() && !mob.isPersistenceRequired()
                && (!mob.hasCustomName() || "nightweaver".equals(mob.getPersistentData().getString(Hunters.HUNTER)))
                && !mob.isPassenger() && !mob.isVehicle() && !mob.isLeashed()
                && mob.onGround() && mob.getTarget()==null && mob.getLastHurtByMob()==null && mob.canAttack(player)
                && !SpawnRefuge.protects(level,mob.blockPosition())
                && exposed(level,mob.blockPosition()) && !level.isCloseToVillage(mob.blockPosition(),2);
    }

    // The three-argument path query lets a spider investigate farther than its normal
    // target range, without teaching its climbing fallback to chase an unreachable point.
    private static Path route(ServerLevel level,Mob mob,BlockPos goal) {
        int range=Math.min(48,8+(int)Math.ceil(mob.position().distanceTo(goal.getBottomCenter())));
        int radius=range+8;
        for (int x=(mob.getBlockX()-radius)>>4;x<=(mob.getBlockX()+radius)>>4;x++)
            for (int z=(mob.getBlockZ()-radius)>>4;z<=(mob.getBlockZ()+radius)>>4;z++)
                if (level.getChunkSource().getChunkNow(x,z)==null) return null;
        var path=mob.getNavigation().createPath(goal,1,range);
        return path!=null && path.canReach() && path.getNodeCount()>1 ? path : null;
    }

    static void investigate(ServerLevel level,ServerPlayer player,Mob mob,Trace trace) {
        var path=route(level,mob,player.blockPosition());
        if (path!=null) approach(level,player,mob,trace,path);
    }

    private static void approach(ServerLevel level,ServerPlayer player,Mob mob,Trace trace,Path path) {
        if (!mob.getNavigation().moveTo(path,1.05)) return;
        trace.investigator=new WeakReference<>(mob);
        trace.path=mob.getNavigation().getPath();
        trace.searches++;
        long next=level.getGameTime()+COOLDOWN;
        trace.retry=next;
        trace.cooling=true;
        player.getPersistentData().putLong(REST,next);
        for (var other:level.players()) {
            if (other==player || player.distanceToSqr(other)>48*48) continue;
            var nearby=TRACES.computeIfAbsent(other,ignored->new Trace());
            nearby.cooling=true;
            nearby.score=0;
            other.getPersistentData().putLong(REST,next);
            nearby.retry=Math.max(next,nearby.retry);
        }
        ThreatAlerts.search(mob,player);
    }

    // Only when no idle local hunter is available. No new mob in the arrival area,
    // within 24 blocks of any player, in an unlisted biome or beyond either cap.
    private static void recruit(ServerLevel level,ServerPlayer player,Trace trace,SpawnBudgetAccess budget) {
        var origin=player.blockPosition();
        var type=EntityType.SPIDER;
        double start=level.random.nextDouble()*Math.PI*2;
        for (int i=0;i<8;i++) {
            int range=25+level.random.nextInt(6);
            double angle=start+i*Math.PI/4;
            int x=origin.getX()+(int)Math.round(Math.cos(angle)*range);
            int z=origin.getZ()+(int)Math.round(Math.sin(angle)*range);
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
            if (chunk==null || !level.isNaturalSpawningAllowed(chunk.getPos())
                    || !budget.ancient$budget(MobCategory.MONSTER,chunk.getPos())) continue;
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+1,z);
            var at=pos.getBottomCenter();
            if (Math.abs(origin.getY()-pos.getY())>6 || !level.getWorldBorder().isWithinBounds(pos)
                    || SpawnRefuge.protects(level,pos) || level.getLevelData().getSpawnPos().closerToCenterThan(at,24)
                    || level.getNearestPlayer(at.x,at.y,at.z,24.01,false)!=null
                    || level.isCloseToVillage(pos,2) || !SpawnPlacements.isSpawnPositionOk(type,level,pos)
                    || !SpawnPlacements.checkSpawnRules(type,level,MobSpawnType.NATURAL,pos,level.random)
                    || !level.noCollision(type.getSpawnAABB(at.x,at.y,at.z))
                    || !budget.ancient$potential(type,pos,chunk)) continue;
            var table=level.getChunkSource().getGenerator().getMobsAt(level.getBiome(pos),
                    level.structureManager(),MobCategory.MONSTER,pos);
            if (EventHooks.getPotentialSpawns(level,MobCategory.MONSTER,pos,table).unwrap().stream()
                    .noneMatch(entry->entry.type==type && entry.getWeight().asInt()>0)) continue;
            var mob=type.create(level);
            if (mob==null) return;
            mob.moveTo(at.x,at.y,at.z,level.random.nextFloat()*360,0);
            if (!EventHooks.checkSpawnPosition(mob,level,MobSpawnType.NATURAL)) continue;
            EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.NATURAL,null);
            if (mob.isSpawnCancelled() || mob.getSpawnType()!=MobSpawnType.NATURAL || mob.isVehicle()
                    || !mob.blockPosition().equals(pos) || mob.isNoAi() || mob.getTarget()!=null) return;
            mob.setOnGround(true);
            var path=route(level,mob,origin);
            if (path==null || !level.addFreshEntity(mob)) return;
            budget.ancient$account(mob,chunk);
            approach(level,player,mob,trace,path);
            return;
        }
    }
}
