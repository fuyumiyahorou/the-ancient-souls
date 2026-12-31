package dev.theancientsouls.check;

import dev.theancientsouls.ecology.land.LandPredator;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Paired old/new observations. No summons, AI calls, spawn retries, budget overrides or RNG resets. */
final class Pressure51Check {
    private static CompletableFuture<Void> setup;
    private static volatile RuntimeException failure;
    private static volatile boolean done,shift;
    private static volatile int walking;

    static boolean tick(Minecraft mc) {
        expect(Boolean.getBoolean("tas.fieldAudit"),"pressure51 requires -PfieldAudit");
        if (setup==null) {
            // Exactly the earlier daylight survey: 1260 ticks each, real forest, plain and control.
            if (!LandCheck.tick(mc)) return false;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            setup=server.submit(()->new Pressure51Check(server.getPlayerList().getPlayer(id)).begin());
        }
        mc.options.keyShift.setDown(!done && failure==null && shift);
        mc.options.keyUp.setDown(!done && failure==null && walking>0);
        mc.options.keyDown.setDown(!done && failure==null && walking<0);
        if (!setup.isDone()) return false;
        setup.join();
        if (failure!=null) throw failure;
        return done;
    }

    private enum Phase {
        WALK(320,false,false), LIT(400,true,false), SNEAK(400,false,true),
        RELIT(100,true,false), DARK(600,false,false);
        final int length;
        final boolean light,crouch;
        Phase(int length,boolean light,boolean crouch) {
            this.length=length;
            this.light=light;
            this.crouch=crouch;
        }
    }

    private final ServerPlayer player;
    private final ServerLevel level;
    private final Set<UUID> spawned=new HashSet<>(), targeted=new HashSet<>(), hits=new HashSet<>(),
            hunters=new HashSet<>(), pursuit=new HashSet<>(), nearby=new HashSet<>(), prior=new HashSet<>();
    private BlockPos center;
    private Phase phase;
    private int wait,ticks,moving,peak,first,points,calls,warning,alert,paths,land;
    private Method exposure,investigations;

    private Pressure51Check(ServerPlayer player) {
        this.player=player;
        level=player.serverLevel();
    }

    private void begin() {
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName())
                && level.getSeed()==Long.getLong("tas.seedNumber",77113L)
                && level.players().size()==1 && !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING),
                "requires isolated survival fixture");
        try {
            var type=Class.forName("dev.theancientsouls.survival.NightPressure");
            exposure=type.getMethod("exposure",ServerPlayer.class);
            investigations=type.getMethod("investigations",ServerPlayer.class);
        } catch (ClassNotFoundException missing) {
            expect("0.50.0".equals(System.getProperty("tas.legacyRelease")),"missing NightPressure on new release");
        } catch (ReflectiveOperationException bad) {
            throw new IllegalStateException(bad);
        }
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,this::arrival);
        NeoForge.EVENT_BUS.addListener(this::impact);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,this::step);
        start(Phase.WALK);
    }

    /** Match an elevated grass control to a broad forest/plain. Leave existing terrain intact. */
    private BlockPos pad(boolean forest) {
        var rng=new java.util.Random(level.getSeed()+(forest?51:52));
        for (int n=0;n<16384;n++) {
            int x=rng.nextInt(1024)*16-8184,z=rng.nextInt(1024)*16-8184;
            var c=new BlockPos(x,244,z);
            if (player.distanceToSqr(c.getCenter())<512*512 || c.distSqr(level.getSharedSpawnPos())<512*512) continue;
            int count=0;
            for (int dx=-32;dx<=32;dx+=32) for (int dz=-32;dz<=32;dz+=32) {
                var b=level.getUncachedNoiseBiome((x+dx)>>2,61,(z+dz)>>2);
                if (forest?b.is(BiomeTags.IS_FOREST):b.is(Biomes.PLAINS)) count++;
            }
            if (count<8) continue;
            for (int i=-44;i<=44;i++) for (int j=-44;j<=44;j++) {
                var ground=c.offset(i,-1,j);
                expect(level.isEmptyBlock(ground),"unexpected obstacle above terrain");
                level.setBlock(ground,Blocks.GRASS_BLOCK.defaultBlockState(),2);
            }
            return c;
        }
        throw new IllegalStateException("no pressure control site");
    }

    private void start(Phase next) {
        phase=next;
        if (next==Phase.WALK || next==Phase.LIT) {
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,level.getServer());
            center=pad(next==Phase.WALK);
            level.setDayTime(next==Phase.WALK?6000:16000);
            level.updateSkyBrightness();
            player.teleportTo(level,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
            player.resetFallDistance();
        }
        shift=next.crouch;
        walking=0;
        if (next!=Phase.WALK) {
            // Keep the lamp on during input transitions. Count only confirmed server poses.
            level.setBlock(center.east().below(),Blocks.GLOWSTONE.defaultBlockState(),3);
        }
        ticks=-1;
        wait=moving=peak=points=calls=paths=land=0;
        warning=alert=first=-1;
        spawned.clear();
        targeted.clear();
        hits.clear();
        hunters.clear();
        pursuit.clear();
        nearby.clear();
        prior.clear();
    }

    private boolean local(Mob m) {
        return m.level()==level && m.isAlive() && m instanceof Enemy && m.getSpawnType()==MobSpawnType.NATURAL
                && Math.abs(m.getY()-center.getY())<6 && center.closerToCenterThan(m.position(),48);
    }

    private void arrival(EntityJoinLevelEvent e) {
        if (!done && ticks>=0 && !e.loadedFromDisk() && !e.isCanceled() && e.getEntity() instanceof Mob m
                && local(m) && spawned.add(m.getUUID()) && m instanceof LandPredator) land++;
    }

    // Same stationary observer policy as LandCheck: count attempted hits and prevent death only.
    private void impact(LivingIncomingDamageEvent e) {
        if (done || e.getEntity()!=player) return;
        if (ticks>=0 && e.getSource().getEntity() instanceof Mob m && local(m)) hits.add(m.getUUID());
        e.setCanceled(true);
    }

    private void step(ServerTickEvent.Post e) {
        if (done || failure!=null || e.getServer()!=level.getServer()) return;
        try { advance(); }
        catch (ReflectiveOperationException | RuntimeException error) {
            failure=new IllegalStateException("pressure51 "+phase+" tick="+ticks,error);
        }
    }

    private void advance() throws ReflectiveOperationException {
        boolean walk=phase==Phase.WALK;
        expect(player.isAlive() && !player.isCreative() && !player.isSpectator() && !player.getAbilities().flying
                && level.isDay()==walk && !level.isRaining(),"wrong observer or weather");
        if (!walk && !player.blockPosition().equals(center)) {
            player.teleportTo(level,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
            player.resetFallDistance();
        }
        int light=level.getBrightness(LightLayer.BLOCK,center);
        if (ticks<0) {
            expect(++wait<800,"input or terrain did not settle");
            if (wait<30 || player.isShiftKeyDown()!=phase.crouch) return;
            for (int x=-40;x<=40;x+=8) for (int z=-40;z<=40;z+=8) {
                var c=level.getChunkSource().getChunkNow((center.getX()+x)>>4,(center.getZ()+z)>>4);
                if (c==null || !level.isNaturalSpawningAllowed(c.getPos())) return;
            }
            if (!walk && !phase.light && !level.getBlockState(center.east().below()).is(Blocks.GRASS_BLOCK)) {
                if (light>7 && level.getGameTime()%20==1)
                    level.setBlock(center.east().below(),Blocks.GRASS_BLOCK.defaultBlockState(),3);
                return;
            }
            if ((light>7)!=phase.light) return;
            if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
                expect(level.getEntitiesOfClass(Mob.class,new AABB(center).inflate(48,6,48),this::local).isEmpty(),
                        "control already contains natural enemies");
                level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,level.getServer());
            }
            for (var m:level.getEntitiesOfClass(Mob.class,new AABB(center).inflate(48,6,48),this::local))
                if (m.getTarget()==player) prior.add(m.getUUID());
            ticks=0;
            if (walk) walking=1;
            else level.getServer().tickRateManager().requestGameToSprint(phase.length);
            return;
        }
        expect(player.isShiftKeyDown()==phase.crouch && (light>7)==phase.light
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING),"input/light/spawn changed");
        ticks++;
        if (walk) {
            if (player.getKnownMovement().horizontalDistanceSqr()>=.0025 && player.onGround()) moving++;
            if (player.getZ()>center.getZ()+8) walking=-1;
            if (player.getZ()<center.getZ()-8) walking=1;
            expect(center.closerToCenterThan(player.position(),24),"walk escaped control");
        } else if (exposure!=null) {
            points=(int)exposure.invoke(null,player);
            calls=(int)investigations.invoke(null,player);
            if (points>=12 && warning<0) warning=ticks;
            if (points>=30 && alert<0) alert=ticks;
            if (phase.light) expect(points==0 && calls==0,"light did not reset exposure");
        }
        if (ticks%5==0) observe();
        if (ticks!=phase.length) return;
        System.out.println("TAS_PRESSURE51 seed="+level.getSeed()+" phase="+phase+" center="+center.toShortString()
                +" ticks="+ticks+" moving="+moving+" blockLight="+light+" crouch="+player.isShiftKeyDown()
                +" natural="+spawned.size()+" land="+land+" encountered="+nearby.size()+" priorTargets="+prior.size()
                +" newTargets="+targeted.size()+" firstNewTarget="+first+" peakTargets="+peak+" attackers="+hits.size()
                +" spidersZombies="+hunters.size()+" approach="+pursuit.size()+" pathSamples="+paths
                +" exposure="+(exposure==null?"NA":points)+" warning="+warning+" alert="+alert
                +" investigations="+(exposure==null?"NA":calls));
        if (walk) expect(moving>=100,"insufficient actual walking");
        if (exposure!=null && phase==Phase.SNEAK)
            expect(points>=18 && points<=22 && warning>0 && alert<0 && calls==0,"stealth did not delay");
        if (exposure!=null && phase==Phase.DARK)
            expect(points==30 && warning>0 && alert>warning && alert<=220,"no dark warning or escalation");
        if (phase==Phase.DARK) {
            System.out.println("TAS_PRESSURE51_OK seed="+level.getSeed()+" nightHook="+(exposure!=null));
            done=true;
        } else start(Phase.values()[phase.ordinal()+1]);
    }

    private void observe() {
        int count=0;
        for (var m:level.getEntitiesOfClass(Mob.class,new AABB(center).inflate(48,6,48),this::local)) {
            if (player.distanceToSqr(m)<=8*8) nearby.add(m.getUUID());
            if (m.getTarget()==player) {
                count++;
                if (!prior.contains(m.getUUID()) && targeted.add(m.getUUID()) && first<0) first=ticks;
            }
            if (!(m instanceof Spider || m instanceof Zombie)) continue;
            hunters.add(m.getUUID());
            var nav=m.getNavigation();
            if (m.getTarget()==null && !nav.isDone() && nav.getTargetPos()!=null
                    && nav.getTargetPos().distSqr(center)<=9 && player.distanceToSqr(m)>36) {
                paths++;
                pursuit.add(m.getUUID());
            }
        }
        peak=Math.max(peak,count);
    }
}
