package dev.theancientsouls.check;

import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.events.SurfaceHunt;
import dev.theancientsouls.expedition.Hunters;
import dev.theancientsouls.expedition.WorldPressure;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Observe vanilla's own spawn attempts. No platform, summon, forced spawn roll or player combat. */
final class EventSurvey {
    private static final boolean MOUNTAIN=Boolean.getBoolean("tas.mountainSurvey");
    private static final boolean SKY=MOUNTAIN && Boolean.getBoolean("tas.skySurvey");
    private static final int LENGTH=SKY ? 600 : 300, RADIUS=96, HEIGHT=SKY ? 90 : 0;
    private static CompletableFuture<Void> setup;
    private static volatile boolean done;
    private static volatile RuntimeException failure;
    private static int stable;
    private final ServerPlayer player;
    private final ServerLevel home;
    private final BlockPos origin;
    private final Set<UUID> arrived=new HashSet<>(), visible=new HashSet<>(), close=new HashSet<>();
    private int scene, phase, ticks, checked, hosts, hunters, specialists, tagged, firstSight;
    private int pools, poolWeight, totalWeight, surfaceSpiders, nightweavers, caveSkeletons, sentries;
    private int placementChecks, approved, surfaceMonsters;
    private final Set<UUID> supplemental=new HashSet<>();
    private SurfaceHunt.Stats initial;
    private int extraSight;
    private EventKind kind;
    private BlockPos center;
    private boolean active, observing;
    private RandomSource random;

    private EventSurvey(ServerPlayer player) {
        this.player=player;
        home=player.serverLevel();
        origin=player.blockPosition();
    }

    static boolean tick(Minecraft mc) {
        if (setup==null) {
            if (mc.player.tickCount<30 || mc.screen!=null) return false;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            setup=server.submit(()->new EventSurvey(server.getPlayerList().getPlayer(id)).start());
        }
        if (!setup.isDone()) return false;
        setup.join();
        if (failure!=null) throw failure;
        if (!done || mc.level.dimension()!=Level.OVERWORLD || mc.player.isSpectator()) return false;
        return ++stable>=20;
    }

    private void start() {
        var server=home.getServer();
        expect(home.dimension()==Level.OVERWORLD && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                && home.getSeed()==Long.getLong("tas.seedNumber",77113L) && !Boolean.getBoolean("tas.fieldAudit")
                && Boolean.getBoolean("tas.eventSurvey"),"foreign survey");
        var pack=server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("event_survey");
        try {
            expect(!Files.exists(pack),"survey requires fresh world");
            var file=pack.resolve("data/the_ancient_souls/events/defaults.json");
            Files.createDirectories(file.getParent());
            Files.writeString(pack.resolve("pack.mcmeta"),"{\"pack\":{\"pack_format\":48,\"description\":\"Survey\"}}");
            Files.writeString(file,"{\"warning\":20}");
        } catch(IOException e) { throw new UncheckedIOException(e); }
        var repo=server.getPackRepository();
        var ids=new ArrayList<>(repo.getSelectedIds());
        repo.reload();
        ids.add("file/event_survey");
        expect(repo.getAvailableIds().containsAll(ids),"survey pack missing");
        server.reloadResources(ids).join();
        expect(WorldEvents.rules().warning()==20 && WorldEvents.rules().radius()==RADIUS,"wrong survey rules");
        var rules=home.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(true,server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false,server);
        home.setWeatherParameters(6000,0,false,false);
        home.setDayTime(18000);
        home.updateSkyBrightness();
        for(int i=0;i<9;i++) WorldPressure.record(home,"boss","survey_"+i,3);
        for(int i=0;i<4;i++) for(var category: new String[]{"special","elite"})
            WorldPressure.record(home,category,"survey_"+i,3);
        expect(WorldPressure.stage(home)==3,"survey pressure");
        NeoForge.EVENT_BUS.addListener(this::join);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,this::pool);
        if (SKY) NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,this::placement);
        NeoForge.EVENT_BUS.addListener(this::step);
    }

    private boolean biome(ServerLevel level,int x,int y,int z) {
        var b=level.getUncachedNoiseBiome(x>>2,y>>2,z>>2);
        return switch(kind) {
            case HUNT -> b.is(Biomes.FROZEN_PEAKS) || b.is(Biomes.JAGGED_PEAKS) || b.is(Biomes.SNOWY_SLOPES);
            case TIDE -> b.is(Biomes.BASALT_DELTAS);
            case DRIFT -> b.is(Biomes.END_HIGHLANDS) || b.is(Biomes.END_MIDLANDS);
        };
    }

    private BlockPos locate(ServerLevel level) {
        var source=level.getChunkSource();
        for (int n=0;n<256;n++) {
            int x=random.nextInt(12000)-6000,z=random.nextInt(12000)-6000;
            if (x*x+z*z<1500*1500) continue;
            int y=kind==EventKind.HUNT ? 128 : 64;
            if (!biome(level,x,y,z)) continue;
            int around=0;
            for (int a=-48;a<=48;a+=48) for(int b=-48;b<=48;b+=48)
                if (biome(level,x+a,y,z+b)) around++;
            if (around<6) continue;
            if (kind!=EventKind.TIDE) {
                y=source.getGenerator().getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,level,source.randomState());
                if (y<(kind==EventKind.HUNT ? MOUNTAIN && scene>0 ? 136 : 112 : 48)) continue;
            }
            expect(++checked<=30,"too many rejected sites "+kind);
            var chunk=level.getChunk(x>>4,z>>4);
            // getChunk can return just before the chunk becomes accessible to getChunkNow.
            // Choose actual solid ground now and validate the event API after observer tickets settle.
            for(int u=2;u<=13;u+=2) for(int v=2;v<=13;v+=2) {
                var column=chunk.getPos().getBlockAt(u,0,v);
                int top=kind==EventKind.TIDE ? 100 : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,u,v)+1;
                int bottom=kind==EventKind.TIDE ? 36 : Math.max(kind==EventKind.HUNT ? 96:40,top-1);
                for(int height=top;height>=bottom;height--) {
                    var at=column.atY(height);
                    var floor=chunk.getBlockState(at.below());
                    if ((!chunk.getBlockState(at).isAir() && !chunk.getBlockState(at).is(Blocks.SNOW))
                            || !chunk.getBlockState(at.above()).isAir() || floor.is(Blocks.POWDER_SNOW)
                            || !floor.isFaceSturdy(level,at.below(),Direction.UP)
                            || !biome(level,at.getX(),height,at.getZ())) continue;
                    System.out.println("TAS_EVENT_SITE_PENDING kind="+kind+" pos="+at+" floor="+floor);
                    return at;
                }
            }
            return null;
        }
        return null;
    }

    private void step(ServerTickEvent.Post event) {
        if (done || failure!=null || event.getServer()!=home.getServer()) return;
        try { advance(); }
        catch (RuntimeException e) { observing=false; failure=e; }
    }

    private void advance() {
        expect(player.isAlive(),"survey observer died");
        switch(phase) {
            case 0 -> {
                if (scene==EventKind.values().length) {
                    if (SKY) {
                        player.getAbilities().flying=false;
                        player.getAbilities().mayfly=false;
                        player.onUpdateAbilities();
                    }
                    player.teleportTo(home,origin.getX()+.5,origin.getY(),origin.getZ()+.5,0,0);
                    player.setInvulnerable(false);
                    player.setGameMode(GameType.SURVIVAL);
                    System.out.println("TAS_EVENT_SURVEY_OK seed="+home.getSeed()+" windows=6 ticks="+LENGTH+" mountain="+MOUNTAIN+" sky="+SKY);
                    done=true;
                    return;
                }
                player.setGameMode(GameType.SPECTATOR);
                kind=MOUNTAIN ? EventKind.HUNT : EventKind.values()[scene];
                random=RandomSource.create(home.getSeed()+scene);
                ticks=checked=0;
                phase=1;
            }
            case 1 -> {
                var level=home.getServer().getLevel(kind.dimension());
                expect(++ticks<300,"no matching natural terrain "+kind);
                center=locate(level);
                if(center==null) return;
                player.teleportTo(level,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
                ticks=0;
                phase=2;
            }
            case 2 -> {
                if (++ticks<100) return;
                var level=player.serverLevel();
                if (!WorldEvents.habitat(level,center,kind) || kind==EventKind.TIDE && !level.getBiome(center).is(Biomes.BASALT_DELTAS)) {
                    System.out.println("TAS_EVENT_SITE_REJECT kind="+kind+" pos="+center+" biome="+level.getBiome(center)
                            +" sky="+level.canSeeSky(center)+" village="+level.isCloseToVillage(center,2));
                    ticks=0;
                    phase=1;
                    return;
                }
                expect(WorldEvents.current(level)==null,"unexpected event before control "+kind);
                player.setGameMode(GameType.SURVIVAL);
                player.setInvulnerable(true);
                begin(false);
            }
            case 3 -> {
                observe();
                if (++ticks<LENGTH) return;
                observing=false;
                if (kind==EventKind.HUNT) {
                    var now=SurfaceHunt.stats();
                    long extraVisible=visible.stream().filter(supplemental::contains).count();
                    long extraNear=close.stream().filter(supplemental::contains).count();
                    System.out.println("TAS_EVENT_EXTRA site="+scene+" active="+active+" pos="+center.toShortString()
                            +" pulses="+(now.pulses()-initial.pulses())+" columns="+(now.columns()-initial.columns())
                            +" budgetPassed="+(now.budget()-initial.budget())+" placementChecks="+(now.placements()-initial.placements())
                            +" added="+(now.added()-initial.added())+" arrivals="+supplemental.size()
                            +" visible="+extraVisible+" near24="+extraNear+" firstSight="+extraSight);
                    expect(active || now.pulses()==initial.pulses(),"supplemental attempt outside active window");
                    expect(now.added()-initial.added()==supplemental.size(),"surface additions differ from joined entities");
                    visible.removeAll(supplemental);
                    close.removeAll(supplemental);
                    arrived.removeAll(supplemental);
                }
                System.out.println("TAS_EVENT_NATURAL kind="+kind+" active="+active+" duration="+ticks
                        +" arrivals="+arrived.size()+" hostSpecies="+hosts+" hunters="+hunters+" specialists="+specialists
                        +" tagged="+tagged+" visible="+visible.size()+" near24="+close.size()+" firstSight="+firstSight
                        +" site="+scene+" pos="+center.toShortString());
                if (kind==EventKind.HUNT) System.out.println("TAS_EVENT_MOUNTAIN active="+active+" poolQueries="+pools
                        +" rimeWeightSum="+poolWeight+" monsterWeightSum="+totalWeight+" skySpiders="+surfaceSpiders
                        +" nightweavers="+nightweavers+" caveSkeletons="+caveSkeletons+" sentries="+sentries
                        +" site="+scene+" pos="+center.toShortString());
                if (SKY) System.out.println("TAS_EVENT_SKY site="+scene+" active="+active+" observer="+player.blockPosition()
                        +" naturalRimeChecks="+placementChecks+" passed="+approved+" surfaceMonsters="+surfaceMonsters
                        +" arrivalsRime="+specialists+" tagged="+tagged+" mode=survival_flight height="+HEIGHT);
                if (!active) {
                    // Anchor the event to the same ground biome, even if the sky has a different biome.
                    if (SKY) player.teleportTo(center.getX()+.5,center.getY(),center.getZ()+.5);
                    command("start "+kind.id());
                    var hint=WorldEvents.snapshot(player);
                    expect(hint.getBoolean("warning") && hint.getBoolean("inside"),"missing warning "+kind);
                    System.out.println("TAS_EVENT_SIGNAL kind="+kind+" warning="+hint);
                    ticks=0;
                    phase=4;
                } else {
                    command("stop");
                    expect(WorldEvents.snapshot(player).isEmpty(),"lingering event cue");
                    scene++;
                    phase=0;
                }
            }
            case 4 -> {
                expect(++ticks<=60,"survey warning did not expire "+kind);
                if (WorldEvents.active(player.serverLevel(),center)!=null) begin(true);
            }
        }
    }

    private void command(String action) {
        var source=player.createCommandSourceStack().withPermission(2);
        home.getServer().getCommands().performPrefixedCommand(source,"tasevent "+action);
    }

    private void begin(boolean enabled) {
        var level=player.serverLevel();
        player.teleportTo(center.getX()+.5,center.getY()+HEIGHT,center.getZ()+.5);
        if (SKY) {
            player.getAbilities().mayfly=true;
            player.getAbilities().flying=true;
            player.onUpdateAbilities();
        }
        expect(WorldEvents.habitat(level,center,kind) && (WorldEvents.active(level,center)!=null)==enabled,"window mismatch");
        // Start both windows with the same empty local natural monster population. Never clear mid-sample.
        var local=level.getEntitiesOfClass(Mob.class,new AABB(center).inflate(144),
                m->m.getType().getCategory()==MobCategory.MONSTER && m.getSpawnType()==MobSpawnType.NATURAL
                        && !m.isPersistenceRequired());
        local.forEach(Mob::discard);
        active=enabled;
        ticks=hosts=hunters=specialists=tagged=0;
        pools=poolWeight=totalWeight=surfaceSpiders=nightweavers=caveSkeletons=sentries=0;
        placementChecks=approved=surfaceMonsters=0;
        firstSight=-1;
        initial=SurfaceHunt.stats();
        supplemental.clear();
        extraSight=-1;
        arrived.clear();
        visible.clear();
        close.clear();
        if(kind==EventKind.HUNT) {
            // Check the real center's pool once outside the measured natural queries.
            var table=level.getBiome(center).value().getMobSettings().getMobs(MobCategory.MONSTER);
            var pool=EventHooks.getPotentialSpawns(level,MobCategory.MONSTER,center,table);
            int all=0,rime=0;
            for(var entry:pool.unwrap()) {
                all+=entry.getWeight().asInt();
                if(entry.type==RimeLurker.TYPE.get()) rime+=entry.getWeight().asInt();
            }
            expect(rime>0 && all>rime,"mountain center has no rime pool");
            System.out.println("TAS_EVENT_CENTER_POOL site="+scene+" pos="+center.toShortString()+" active="+active
                    +" weight="+rime+" total="+all);
        }
        observing=true;
        phase=3;
        System.out.println("TAS_EVENT_SITE seed="+home.getSeed()+" kind="+kind+" active="+active+" pressure="+WorldPressure.stage(level)
                +" pos="+center.toShortString()+" biome="+level.getBiome(center).unwrapKey().orElseThrow().location()
                +" sky="+level.canSeeSky(center)+" night="+level.isNight()+" light="+level.getMaxLocalRawBrightness(center)
                +" initialCleared="+local.size()+" signal="+WorldEvents.snapshot(player));
    }

    private static boolean natural(Mob mob) {
        return mob.getType().getCategory()==MobCategory.MONSTER && mob.getSpawnType()==MobSpawnType.NATURAL;
    }

    // Passive Forge event only. Do not consume the world's RNG with a simulated placement.
    private void placement(MobSpawnEvent.SpawnPlacementCheck event) {
        if (SurfaceHunt.checking()) return;
        if (!observing || event.getLevel()!=home || event.getEntityType()!=RimeLurker.TYPE.get()
                || event.getSpawnType()!=MobSpawnType.NATURAL || !home.getServer().isSameThread()) return;
        var pos=event.getPos();
        double dx=pos.getX()-center.getX(),dz=pos.getZ()-center.getZ();
        if (dx*dx+dz*dz>RADIUS*RADIUS) return;
        placementChecks++;
        if (event.getPlacementCheckResult()) approved++;
    }

    // A queried table need not result in a successful spawn. Report it independently of arrivals.
    private void pool(LevelEvent.PotentialSpawns event) {
        if (SurfaceHunt.checking()) return;
        if (!observing || kind!=EventKind.HUNT || event.getLevel()!=home || event.getMobCategory()!=MobCategory.MONSTER
                || !home.getServer().isSameThread()) return;
        var pos=event.getPos();
        double dx=pos.getX()-center.getX(),dz=pos.getZ()-center.getZ();
        if (dx*dx+dz*dz>RADIUS*RADIUS || !WorldEvents.habitat(home,pos,kind)) return;
        pools++;
        for(var item:event.getSpawnerDataList()) {
            totalWeight+=item.getWeight().asInt();
            if(item.type==RimeLurker.TYPE.get()) poolWeight+=item.getWeight().asInt();
        }
    }

    private void join(EntityJoinLevelEvent event) {
        if (!observing || event.getLevel()!=player.serverLevel() || event.loadedFromDisk() || event.isCanceled()
                || !(event.getEntity() instanceof Mob mob) || !natural(mob)) return;
        double dx=mob.getX()-center.getX()-.5,dz=mob.getZ()-center.getZ()-.5;
        if (dx*dx+dz*dz>RADIUS*RADIUS || !arrived.add(mob.getUUID())) return;
        if (SurfaceHunt.checking() && mob instanceof RimeLurker) {
            expect(active && kind==EventKind.HUNT && EventEncounters.id(mob)>0,"supplemental mob not tagged");
            supplemental.add(mob.getUUID());
            return;
        }
        if (SKY && home.canSeeSky(mob.blockPosition())) surfaceMonsters++;
        if (kind==EventKind.HUNT && !home.isCloseToVillage(mob.blockPosition(),2)) {
            if (mob.getType()==EntityType.SPIDER && home.canSeeSky(mob.blockPosition())) {
                surfaceSpiders++;
                if (mob.getPersistentData().contains(Hunters.HUNTER)) nightweavers++;
            }
            if (mob.getType()==EntityType.SKELETON && mob.getY()<32 && !home.canSeeSky(mob.blockPosition())) {
                caveSkeletons++;
                if (mob.getPersistentData().contains(Hunters.HUNTER)) sentries++;
            }
        }
        boolean host=switch(kind) {
            case HUNT -> mob.getType()==EntityType.SPIDER && player.serverLevel().canSeeSky(mob.blockPosition());
            case TIDE -> mob.getType()==EntityType.MAGMA_CUBE;
            case DRIFT -> mob.getType()==EntityType.ENDERMAN;
        };
        if (host && WorldEvents.habitat(player.serverLevel(),mob.blockPosition(),kind)) {
            hosts++;
            if (mob.getPersistentData().contains(Hunters.HUNTER)) hunters++;
        }
        if (mob instanceof RimeLurker) specialists++;
        if (EventEncounters.id(mob)>0) tagged++;
    }

    private void observe() {
        var level=player.serverLevel();
        expect((WorldEvents.active(level,center)!=null)==active && player.distanceToSqr(center.above(HEIGHT).getBottomCenter())<16
                        && (!SKY || player.getAbilities().flying && player.gameMode.getGameModeForPlayer()==GameType.SURVIVAL),
                "observer moved or lost active site "+kind);
        if (ticks%5!=0) return;
        for(var m:level.getEntitiesOfClass(Mob.class,new AABB(center).inflate(64),m->arrived.contains(m.getUUID()))) {
            if (player.distanceToSqr(m)<=24*24) close.add(m.getUUID());
            if (player.distanceToSqr(m)<=64*64 && !visible.contains(m.getUUID()) && player.hasLineOfSight(m)) {
                visible.add(m.getUUID());
                if (supplemental.contains(m.getUUID())) {
                    if (extraSight<0) extraSight=ticks+1;
                } else if (firstSight<0) firstSight=ticks+1;
            }
        }
    }
}
