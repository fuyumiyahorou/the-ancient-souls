package dev.theancientsouls.check;

import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.landmarks.DrakeDen;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Survey actual newly decorated chunks. Only move the observer. Store identities for a second launch. */
final class DrakeSurvey {
    private static final boolean AUDIT = Boolean.getBoolean("tas.drakeAudit");
    private static final boolean SHOTS = Boolean.getBoolean("tas.drakeShots");
    private static final String[] LABEL = {"surface", "deep", "empty"};
    private static final List<ChunkPos> regions = new ArrayList<>();
    private static int scene, phase, ticks, cursor, checked;
    private static BlockPos center;
    private static CompletableFuture<Boolean> job;
    private static CompletableFuture<Void> saved;

    static boolean tick(Minecraft mc) {
        if (job!=null) {
            if (!job.isDone()) return false;
            if (job.join()) { phase++; ticks=0; }
            job=null;
        }
        if (scene==LABEL.length) return true;
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        if (phase==0) {
            if (++ticks<18) return false;
            if (scene==0) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui=true;
                mc.options.gamma().set(.86);
                mc.getWindow().setWindowed(1440,810);
                mc.getToasts().clear();
            }
            mc.options.fov().set(scene!=0?75:58);
            job=server.submit(()->find(server.getPlayerList().getPlayer(id)));
        } else if (phase==1) {
            expect(++ticks<260,"entity load timed out "+LABEL[scene]+" "+center);
            if (ticks<26 || !mc.level.getBlockState(DrakeDen.supplies(center)).is(Blocks.BARREL)) return false;
            int elapsed=ticks;
            job=server.submit(()->verify(server.getPlayerList().getPlayer(id), elapsed));
        } else if (phase==2) {
            if (SHOTS) {
                if (++ticks<92) return false;
                if (saved==null) {
                    var result=new CompletableFuture<Void>();
                    saved=result;
                    Screenshot.grab(mc.gameDirectory,"den_"+LABEL[scene]+".png",mc.getMainRenderTarget(),msg->{
                        if (msg.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                            result.complete(null);
                        else result.completeExceptionally(new IllegalStateException(msg.getString()));
                    });
                }
                if (!saved.isDone()) return false;
                saved.join();
                saved=null;
            }
            ++scene;
            phase=ticks=cursor=checked=0;
            center=null;
        }
        return false;
    }

    private static boolean find(ServerPlayer p) {
        var level=p.serverLevel();
        if (regions.isEmpty()) {
            p.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setDayTime(3500);
            level.setWeatherParameters(6000,0,false,false);
            int x=p.chunkPosition().x,z=p.chunkPosition().z;
            // Reference locations only narrow the search. All candidates still pass every live test.
            if (level.getSeed()==77113L) {
                regions.add(new ChunkPos(49,152));
                regions.add(new ChunkPos(-33,21));
            } else if (level.getSeed()==24L) {
                // Three naturally generated sites independently recorded by DenSurvey.
                regions.add(new ChunkPos(1,7));
                regions.add(new ChunkPos(28,-3));
                regions.add(new ChunkPos(-10,21));
            }
            for (int r=0;r<=160;r++) for (int dx=-r;dx<=r;dx++) {
                regions.add(new ChunkPos(x+dx,z+r));
                if(r>0)regions.add(new ChunkPos(x+dx,z-r));
                if(Math.abs(dx)<r){
                    regions.add(new ChunkPos(x+r,z+dx));
                    regions.add(new ChunkPos(x-r,z+dx));
                }
            }
        }
        String key="site_"+LABEL[scene];
        if (AUDIT) {
            expect(p.getPersistentData().contains(key),"missing previous site");
            center=BlockPos.of(p.getPersistentData().getLong(key));
        } else {
            boolean deep=scene!=0;
            int attempts=0;
            while (cursor<regions.size() && attempts<20) {
                var pos=regions.get(cursor++);
                if (!DrakeDen.candidate(level.getSeed(),pos.x,pos.z,deep)
                        || DrakeDen.occupied(level.getSeed(),pos.x,pos.z,deep)!=(scene!=2)) continue;
                ++attempts;
                if (!(level.getSeed()==24L && cursor<=3) && !likely(level,pos,deep)) continue;
                ++checked;
                var chunk=level.getChunk(pos.x,pos.z);
                for (var at:chunk.getBlockEntitiesPos()) {
                    if (at.getX()!=pos.getMinBlockX()+12 || at.getZ()!=pos.getMinBlockZ()+10) continue;
                    if (level.getBlockEntity(at) instanceof BarrelBlockEntity barrel &&
                        (deep?"deep":"surface").equals(barrel.getPersistentData().getString(DrakeDen.MARKER))) {
                        center=at.offset(-4,0,-2);
                        break;
                    }
                }
                if (center!=null) break;
                if (checked%10==0) System.out.println("TAS_DEN_SEARCH "+LABEL[scene]+" chunks="+checked+" cursor="+cursor);
                expect(checked<80,"no suitable "+LABEL[scene]+" in prefetched candidates");
                return false;
            }
            expect(center!=null || cursor<regions.size(),"no "+LABEL[scene]+" candidate near spawn, checks="+checked);
            if(center==null)return false;
            p.getPersistentData().putLong(key,center.asLong());
        }
        double x=scene!=0 ? -1.6 : -5.6, z=scene!=0 ? 4.6 : 7.2, y=scene!=0 ? 2.75 : 7.1;
        float yaw=scene!=0 ? 196 : 218;
        p.teleportTo(level,center.getX()+.5+x,center.getY()+y-p.getEyeHeight(),
                center.getZ()+.5+z,yaw,scene!=0 ? 19 : 37);
        System.out.println("TAS_CHECK_DEN_FOUND "+LABEL[scene]+" seed="+level.getSeed()+" "+center+" chunks="+checked);
        return true;
    }

    // This is a prefilter only. Final evidence must be a generated barrel, cave and resident.
    private static boolean likely(ServerLevel level, ChunkPos pos, boolean deep) {
        var source=level.getChunkSource();
        var gen=source.getGenerator();
        int x=pos.getMinBlockX()+8,z=pos.getMinBlockZ()+8;
        if (deep) {
            for (var side:List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST)) {
                var col=gen.getBaseColumn(x+side.getStepX()*7,z+side.getStepZ()*7,level,source.randomState());
                for (int y=-10;y>=-48;y--) if (col.getBlock(y).isAir() && col.getBlock(y+1).isAir()
                        && col.getBlock(y-1).isSolid()) return true;
            }
            return false;
        }
        int h=gen.getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,level,source.randomState());
        if (h<94) return false;
        for (Direction side:Direction.Plane.HORIZONTAL) {
            int n=gen.getBaseHeight(x+5*side.getStepX(),z+5*side.getStepZ(),
                    Heightmap.Types.WORLD_SURFACE_WG,level,source.randomState());
            if (Math.abs(n-h)>2) return false;
        }
        return true;
    }

    private static boolean verify(ServerPlayer p,int elapsed) {
        var world=p.serverLevel();
        var residents=world.getEntitiesOfClass(RedcragDrake.class,new AABB(center).inflate(24),
                d->d.nest().equals(center));
        if (elapsed<60 && scene!=2 && residents.isEmpty()) return false;
        if (scene==0 && world.getSeed()==24L)
            expect(center.equals(new BlockPos(24,124,120)), "missing snowy plains reference site " + center);
        expect(residents.size()==(scene==2 ? 0 : 1),"unexpected residents "+residents.size()+" at "+center);
        var cache=(BarrelBlockEntity)world.getBlockEntity(DrakeDen.supplies(center));
        boolean deep=scene!=0;
        expect(cache!=null && cache.getPersistentData().getString(DrakeDen.MARKER)
                .equals(deep?"deep":"surface"),"missing marker");
        expect(world.getBlockState(center.offset(-3,-2,0)).is(Blocks.LAVA),"missing fissure");
        expect(world.getBlockState(center.offset(2,1,-3)).is(Blocks.BONE_BLOCK),"missing bones");
        expect(cache.getItem(5).is(Items.RAW_COPPER) && cache.getItem(12).is(Items.BONE),"missing minerals");
        if (deep) {
            expect(cache.getItem(16).is(Items.RAW_IRON) && Equipment.isGuard(cache.getItem(20)), "deep treasure");
            boolean open=false;
            for (Direction side : List.of(Direction.SOUTH,Direction.NORTH,Direction.EAST)) {
                boolean path=true;
                for (int dist=1;dist<=7;dist++) {
                    var foot=center.relative(side,dist);
                    if (!world.isEmptyBlock(foot) || !world.isEmptyBlock(foot.above())
                        || !world.getBlockState(foot.below()).isFaceSturdy(world,foot.below(),Direction.UP)) path=false;
                }
                open|=path;
            }
            expect(open,"blocked cave access");
        }
        for (int i=0;i<cache.getContainerSize();i++) expect(!Equipment.isEquipment(cache.getItem(i)),"finished equipment");
        if (!residents.isEmpty()) {
            var drake=residents.getFirst();
            expect(drake.isAlive() && drake.denWatcher()==deep && drake.isPersistenceRequired(),"resident flags");
            String key="drake_"+LABEL[scene];
            if(AUDIT) expect(p.getPersistentData().getUUID(key).equals(drake.getUUID()),"resident replaced");
            else p.getPersistentData().putUUID(key,drake.getUUID());
        }
        System.out.println("TAS_CHECK_DEN_OK "+LABEL[scene]+" "+(AUDIT?"reload":"first")+
            " at="+center.toShortString()+" residents="+residents.size()+" copper="+cache.getItem(5).getCount()+
            " iron="+cache.getItem(16).getCount()+" guard="+cache.getItem(20));
        return true;
    }
}
