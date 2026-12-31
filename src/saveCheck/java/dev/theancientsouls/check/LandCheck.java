package dev.theancientsouls.check;

import dev.theancientsouls.ecology.land.LandPredators.Kind;
import dev.theancientsouls.ecology.land.LandPredator;
import java.util.concurrent.CompletableFuture;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

final class LandCheck {
    private static final boolean WILD=Boolean.getBoolean("tas.wild53");
    private static final Kind[] SUBJECTS=WILD?new Kind[]{Kind.BOAR,Kind.BEETLE,Kind.LIZARD}:Kind.values();
    private static final int VIEWS=WILD?7:3;
    private record Shot(String suffix,float yaw,int beat) {}
    private static CameraType camera;
    private static int fov,index,ticks,stable;
    private static boolean hidden,ready;
    private static double gamma;
    private static CompletableFuture<Integer> setup;
    private static CompletableFuture<Void> saved;

    private static Shot shot(Kind kind) {
        return switch (index%VIEWS) {
            case 0 -> new Shot("",16,0);
            case 1 -> new Shot("_turn",-89,0);
            case 2 -> new Shot("_prime",-35,kind.windup-1);
            case 3 -> new Shot("_attack",35,kind.windup-1);
            case 4 -> new Shot("_relentless_front",16,0);
            case 5 -> new Shot("_relentless_turn",-89,0);
            default -> new Shot("_relentless",35,kind.windup-1);
        };
    }

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<25) return false;
        if (Boolean.getBoolean("tas.fieldAudit")) return Survey.run(mc);
        if (camera==null) {
            camera=mc.options.getCameraType();
            fov=mc.options.fov().get();
            gamma=mc.options.gamma().get();
            hidden=mc.options.hideGui;
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(30);
            NeoForge.EVENT_BUS.addListener(LandCheck::capture);
        }
        mc.getToasts().clear();
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            ticks=stable=0;
            if (++index==SUBJECTS.length*VIEWS) {
                mc.options.setCameraType(camera);
                mc.options.hideGui=hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println("TAS_LAND_ART_OK species="+SUBJECTS.length+" poses="+index);
                return true;
            }
        }
        expect(++ticks<400,"land pose timed out "+index);
        var kind=SUBJECTS[index/VIEWS];
        var shot=shot(kind);
        if (ticks==1) {
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            int previous=setup==null?-1:setup.join();
            setup=server.submit(()->stage(server.getPlayerList().getPlayer(player),previous,kind,shot));
            return false;
        }
        if (!setup.isDone()) return false;
        ready=false;
        if (!(mc.level.getEntity(setup.join()) instanceof LandPredator mob)
                || mob.kind!=kind || mob.pose()!=shot.beat || mob.prime()!=(index%VIEWS==2 || index%VIEWS>=4) || mob.relentless()!=(index%VIEWS>=4)
                || Math.abs(Mth.wrapDegrees(mob.yBodyRot-shot.yaw))>=4 || mc.player.getEyeY()<244) {
            stable=0;
            return false;
        }
        int wait=index%VIEWS==0?46:18;
        if (++stable==wait) {
            if (index%VIEWS==0) MobPixelCheck.verify(mc,mob.getId());
            else MobPixelCheck.alternate(mc,mob);
        }
        ready=stable>=wait;
        return false;
    }

    /**
     * Opt-in, disposable survival worlds only. Two unmodified landscapes and a high grass
     * control above the same plain. No summoned mobs, spawn hooks invoked by hand, cap
     * changes, forced random rolls or periodic removal of monsters.
     */
    private static final class Survey {
        private static final int LENGTH=1260, RADIUS=48;
        private static final String[] SCENES=WILD?new String[]{"desert"}:new String[]{"forest","plain","grass_control"};
        private static CompletableFuture<Void> launched;
        private static volatile RuntimeException failure;
        private static volatile boolean done;
        private final ServerPlayer player;
        private final ServerLevel level;
        private final Set<UUID> arrivals=new HashSet<>(), engaged=new HashSet<>();
        private final List<Mob> joined=new ArrayList<>();
        private final Map<String,Integer> species=new TreeMap<>();
        private BlockPos center;
        private int scene,settle,ticks,first,peak,peakTargeted,peakEnemy,occupied,enemyJoins,full;
        private long start,free,cap,total;
        private boolean running;

        private Survey(ServerPlayer player) {
            this.player=player;
            level=player.serverLevel();
        }

        static boolean run(Minecraft mc) {
            if (launched==null) {
                var server=mc.getSingleplayerServer();
                var id=mc.player.getUUID();
                launched=server.submit(()->new Survey(server.getPlayerList().getPlayer(id)).begin());
            }
            if (!launched.isDone()) return false;
            launched.join();
            if (failure!=null) throw failure;
            return done;
        }

        private void begin() {
            var server=level.getServer();
            expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                    && level.getSeed()==Long.getLong("tas.seedNumber",77113L)
                    && level.players().size()==1 && !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING),
                    "land survey requires a fresh isolated world");
            player.setGameMode(GameType.SURVIVAL);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false,server);
            level.setDayTime(6000);
            level.setWeatherParameters(24000,0,false,false);
            level.updateSkyBrightness();
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,this::join);
            NeoForge.EVENT_BUS.addListener(this::protect);
            NeoForge.EVENT_BUS.addListener(this::step);
            next();
        }

        private boolean habitat(int x,int z,int y) {
            var biome=level.getUncachedNoiseBiome(x>>2,y>>2,z>>2);
            return WILD?biome.is(Biomes.DESERT):scene==0?biome.is(BiomeTags.IS_FOREST):biome.is(Biomes.PLAINS);
        }

        private BlockPos locate() {
            var rng=new java.util.Random(level.getSeed()+scene);
            for (int n=0;n<16384;n++) {
                int side=WILD && n<4096?256:1024;
                int x=(rng.nextInt(side)-side/2)*16+8,z=(rng.nextInt(side)-side/2)*16+8;
                if (level.getSharedSpawnPos().distSqr(new BlockPos(x,70,z))<256*256 || !habitat(x,z,72)) continue;
                int samples=0;
                for (int dx=-32;dx<=32;dx+=32) for (int dz=-32;dz<=32;dz+=32)
                    if (habitat(x+dx,z+dz,72) && (scene==0 || habitat(x+dx,z+dz,244))) samples++;
                if (samples<8) continue;
                var chunk=level.getChunk(x>>4,z>>4);
                for (int u=-5;u<=5;u++) for (int v=-5;v<=5;v++) {
                    var p=new BlockPos(x+u,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x+u,z+v)+1,z+v);
                    if (p.getY()<62 || p.getY()>(WILD?142:102) || !habitat(p.getX(),p.getZ(),p.getY())
                            || !chunk.getBlockState(p.below()).is(WILD?BlockTags.SAND:BlockTags.DIRT)
                            || !chunk.getBlockState(p).isAir() || !chunk.getBlockState(p.above()).isAir()
                            || level.isCloseToVillage(p,3)) continue;
                    return p;
                }
            }
            throw new IllegalStateException("cannot locate "+SCENES[scene]);
        }

        private void next() {
            running=false;
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,level.getServer());
            if (scene==SCENES.length) {
                System.out.println("TAS_LAND_SPAWN_OK seed="+level.getSeed()+" windows="+scene+" ticks="+LENGTH);
                done=true;
                return;
            }
            if (scene==2) {
                center=new BlockPos(center.getX(),244,center.getZ());
                for (int x=-44;x<=44;x++) for (int z=-44;z<=44;z++) {
                    var pos=center.offset(x,-1,z);
                    expect(level.getBlockState(pos).isAir(),"control above ground");
                    level.setBlock(pos,Blocks.GRASS_BLOCK.defaultBlockState(),2);
                }
            } else center=locate();
            player.teleportTo(level,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
            player.resetFallDistance();
            settle=ticks=peak=peakTargeted=peakEnemy=occupied=enemyJoins=full=0;
            first=-1;
            cap=free=total=0;
            arrivals.clear();
            engaged.clear();
            species.clear();
            joined.clear();
            System.out.println("TAS_LAND_SITE scene="+SCENES[scene]+" center="+center.toShortString()
                    +" biome="+level.getBiome(center).unwrapKey().orElseThrow().location());
        }

        // Cancel damage to the stationary observer only. Survival targeting, AI, despawning and
        // natural spawn caps stay active. No creative mode, no invulnerability flag.
        private void protect(LivingIncomingDamageEvent event) {
            if (!done && event.getEntity()==player) event.setCanceled(true);
        }

        private void join(EntityJoinLevelEvent event) {
            if (running && event.getLevel()==level && !event.loadedFromDisk() && !event.isCanceled()
                    && event.getEntity() instanceof Mob mob && mob instanceof Enemy
                    && mob.getSpawnType()==MobSpawnType.NATURAL) joined.add(mob);
        }

        private boolean surface(Mob mob) {
            double dx=mob.getX()-center.getX()-.5,dz=mob.getZ()-center.getZ()-.5;
            if (dx*dx+dz*dz>RADIUS*RADIUS || Math.abs(mob.getY()-center.getY())>10) return false;
            var c=level.getChunkSource().getChunkNow(mob.getBlockX()>>4,mob.getBlockZ()>>4);
            return c!=null && mob.getY()>=c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,mob.getBlockX(),mob.getBlockZ())-1;
        }

        private void step(ServerTickEvent.Post event) {
            if (event.getServer()!=level.getServer() || done || failure!=null) return;
            try { advance(); }
            catch (RuntimeException error) { running=false; failure=error; }
        }

        private void advance() {
            expect(player.isAlive() && !player.isCreative() && !player.isSpectator() && !player.getAbilities().flying
                    && level.isDay() && !level.isRaining(),"observer or daytime changed");
            if (!player.blockPosition().equals(center)) {
                player.teleportTo(level,center.getX()+.5,center.getY(),center.getZ()+.5,0,0);
                player.resetFallDistance();
            }
            if (!running) {
                expect(++settle<1000,"natural spawning area did not settle");
                if (settle<60 || level.getGameTime()%60!=0) return;
                int columns=0,canopy=0;
                for (int dx=-36;dx<=36;dx+=4) for (int dz=-36;dz<=36;dz+=4) {
                    var p=center.offset(dx,0,dz);
                    var c=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
                    if (c==null || !level.isNaturalSpawningAllowed(c.getPos())) return;
                    if (dx*dx+dz*dz<24*24 || dx*dx+dz*dz>35*35) continue;
                    int y=c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,p.getX(),p.getZ())+1;
                    var ground=new BlockPos(p.getX(),y,p.getZ());
                    if (Math.abs(y-center.getY())<=7 && c.getBlockState(ground.below()).is(WILD?BlockTags.SAND:BlockTags.DIRT)
                            && level.getBrightness(LightLayer.BLOCK,ground)<=4 && !level.isCloseToVillage(ground,2)) {
                        columns++;
                        if (!level.canSeeSky(ground)) canopy++;
                    }
                }
                expect(columns>0 && !level.isCloseToVillage(center,2),"no unlit habitat");
                start=level.getGameTime();
                System.out.println("TAS_LAND_READY scene="+SCENES[scene]+" start="+start
                        +" substrateLightSamples="+columns+" shaded="+canopy);
                level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,level.getServer());
                running=true;
                level.getServer().tickRateManager().requestGameToSprint(LENGTH);
                return;
            }
            expect(level.getGameTime()-start==++ticks && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING),
                    "missing natural spawn ticks");
            var state=level.getChunkSource().getLastSpawnState();
            expect(state!=null && state.getSpawnableChunkCount()>0,"empty spawn state");
            int limit=MobCategory.MONSTER.getMaxInstancesPerChunk()*state.getSpawnableChunkCount()/289;
            int remaining=Math.max(0,limit-state.getMobCategoryCounts().getInt(MobCategory.MONSTER));
            cap+=limit;
            free+=remaining;
            if (remaining==0) full++;
            for (var mob:joined) if (mob.isAddedToLevel() && surface(mob) && arrivals.add(mob.getUUID())) {
                enemyJoins++;
                if (mob instanceof LandPredator predator) {
                    if (first<0) first=ticks;
                    species.merge(predator.kind.id,1,Integer::sum);
                }
            }
            joined.clear();
            if (ticks%10==0) {
                int live=0,targeting=0,enemies=0;
                for (var mob:level.getEntitiesOfClass(Mob.class,new AABB(center).inflate(RADIUS,11,RADIUS),
                        m->m.isAlive() && m instanceof Enemy && surface(m))) {
                    enemies++;
                    if (mob instanceof LandPredator && mob.getSpawnType()==MobSpawnType.NATURAL) {
                        live++;
                        if (mob.getTarget()==player) {
                            targeting++;
                            engaged.add(mob.getUUID());
                        }
                    }
                }
                total+=live;
                if (live>0) occupied++;
                peak=Math.max(peak,live);
                peakTargeted=Math.max(peakTargeted,targeting);
                peakEnemy=Math.max(peakEnemy,enemies);
            }
            if (ticks<LENGTH) return;
            System.out.printf(java.util.Locale.ROOT,
                    "TAS_LAND_SPAWN seed=%d scene=%s ticks=%d radius=%d naturalLand=%d species=%s firstTick=%d peakLand=%d meanLand=%.3f occupied=%d/%d targeted=%d peakTargeted=%d naturalEnemies=%d peakEnemies=%d meanFree=%.2f meanCap=%.2f fullTicks=%d%n",
                    level.getSeed(),SCENES[scene],ticks,RADIUS,species.values().stream().mapToInt(Integer::intValue).sum(),
                    species,first,peak,total*10.0/LENGTH,occupied,LENGTH/10,engaged.size(),peakTargeted,enemyJoins,peakEnemy,
                    free/(double)LENGTH,cap/(double)LENGTH,full);
            scene++;
            next();
        }
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        ready=false;
        var result=new CompletableFuture<Void>();
        saved=result;
        var kind=SUBJECTS[index/VIEWS];
        Screenshot.grab(mc.gameDirectory,kind.id+shot(kind).suffix+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
    private static int stage(ServerPlayer player,int previous,Kind kind,Shot shot) {
        var level=player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign world");
        var mob=previous<0?null:(LandPredator)level.getEntity(previous);
        if (mob==null || mob.kind!=kind || (index%VIEWS==3 && mob.prime())) {
            if (mob!=null) mob.discard();
            var c=player.chunkPosition().getBlockAt(8,244,8);
            player.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(5200);
            level.updateSkyBrightness();
            for (int x=-8;x<=8;x++) for (int z=-6;z<=7;z++) {
                var ground=switch (kind) {
                    case HOUND, BOAR -> Blocks.GRASS_BLOCK;
                    case SCORPION, LIZARD -> Blocks.SANDSTONE;
                    case PLANT, BEETLE -> Blocks.MOSS_BLOCK;
                };
                level.setBlock(c.offset(x,-1,z),ground.defaultBlockState(),2);
                if (z==-5) for (int y=0;y<6;y++)
                    level.setBlock(c.offset(x,y,z),(Math.abs(x)%4==3?Blocks.OAK_LOG:Blocks.MOSS_BLOCK)
                            .defaultBlockState(),2);
            }
            mob=kind.type().create(level);
            mob.setNoAi(true);
            mob.moveTo(c.getX()+.5,c.getY(),c.getZ()+.5,shot.yaw,0);
            expect(level.addFreshEntity(mob),"land gallery spawn "+kind);
        }
        mob.setYRot(shot.yaw);
        mob.setYBodyRot(shot.yaw);
        mob.setYHeadRot(shot.yaw);
        if (index%VIEWS==4) mob.becomeRelentless();
        if (shot.beat>0 || index%VIEWS==4) {
            try {
                var mature=LandPredator.class.getDeclaredMethod("mature");
                mature.setAccessible(true);
                if (index%VIEWS==2) mature.invoke(mob);
                var pose=LandPredator.class.getDeclaredMethod("pose",int.class);
                pose.setAccessible(true);
                pose.invoke(mob,shot.beat);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        double aim=(kind==Kind.SCORPION || kind==Kind.BEETLE || kind==Kind.LIZARD)?.39:.60;
        double distance=kind==Kind.SCORPION?2.85:3.4;
        double offset=kind==Kind.SCORPION?.66:.31;
        player.teleportTo(level,mob.getX(),mob.getY()+aim+offset-player.getEyeHeight(),mob.getZ()+distance,
                180,(float)Math.toDegrees(Math.atan2(offset,distance)));
        return mob.getId();
    }
}
