package dev.theancientsouls.check;

import dev.theancientsouls.end.islands.EndIslands;
import dev.theancientsouls.end.islands.IslandBands;
import dev.theancientsouls.end.islands.StarSkate;
import dev.theancientsouls.world.RegionalBiomeSource;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** No block placement or pressure changes. The two plants are natural, the model is posed. */
public final class IslandCheck {
    private record View(String name,Vec3 eye,BlockPos marker,int mob) {}
    private static final RandomSource random=RandomSource.create(77113);
    private static final String KEY="tas_save_check:islands_";
    private static CompletableFuture<View> work;
    private static CompletableFuture<Void> shot;
    private static View view;
    private static CameraType camera;
    private static Vec3 home;
    private static int step,stable,ticks,fov,generated;
    private static boolean hidden,ready;
    private static double gamma;

    public static boolean tick(Minecraft mc,boolean reopen) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<8) return false;
        if (++ticks>1400) throw new IllegalStateException("island timeout "+step+" view="+view);
        if (work!=null) {
            if (!work.isDone()) return false;
            view=work.join();
            work=null;
            if (reopen) return true;
            if (view==null) return false;
            stable=0;
            if (step<5) mc.options.fov().set(step<2?66:34);
        }
        if (camera==null && !reopen) {
            camera=mc.options.getCameraType();
            hidden=mc.options.hideGui;
            gamma=mc.options.gamma().get();
            fov=mc.options.fov().get();
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(.86);
            NeoForge.EVENT_BUS.addListener(IslandCheck::capture);
        }
        if (shot!=null) {
            if (!shot.isDone()) return false;
            shot.join();
            shot=null;
            view=null;
            step++;
            ticks=stable=generated=0;
        }
        if (view==null) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            work=server.submit(()->prepare(server.getPlayerList().getPlayer(id),reopen));
            return false;
        }
        if (step==5) {
            if (mc.level.dimension()!=Level.OVERWORLD || mc.gameMode.getPlayerMode()!=GameType.SURVIVAL
                    || mc.player.position().distanceToSqr(home)>25) {
                stable=0;
                return false;
            }
            if (++stable<10) return false;
            mc.options.hideGui=hidden;
            mc.options.setCameraType(camera);
            mc.options.fov().set(fov);
            mc.options.gamma().set(gamma);
            return true;
        }
        mc.getToasts().clear();
        if (mc.level.dimension()!=Level.END || mc.level.isEmptyBlock(view.marker)
                || mc.player.getEyePosition().distanceToSqr(view.eye)>.06
                || view.mob!=0 && !(mc.level.getEntity(view.mob) instanceof StarSkate)) {
            stable=0;
            return false;
        }
        if (++stable==(step<2?48:24)) {
            if (step==2) MobPixelCheck.verify(mc,view.mob);
            ready=true;
        }
        return false;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null || mc.level==null) return;
        ready=false;
        var saved=new CompletableFuture<Void>();
        shot=saved;
        System.out.println("TAS_ISLAND_FRAME "+view);
        Screenshot.grab(mc.gameDirectory,view.name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static View prepare(ServerPlayer player,boolean reopen) {
        var server=player.serverLevel().getServer();
        var level=server.getLevel(Level.END);
        expect(server.getWorldData().getLevelName().equals(SaveCheck.WORLD_LABEL)
                && level.getChunkSource().getGenerator().getBiomeSource() instanceof RegionalBiomeSource
                && level.getSeed()==Long.getLong("tas.seedNumber",77113L),"wrong island fixture");
        var data=player.getPersistentData();
        if (reopen || step==5) {
            for (int i=0;i<2;i++) {
                expect(data.contains(KEY+i),"missing marker "+i);
                var at=BlockPos.of(data.getLong(KEY+i));
                var chunk=level.getChunkAt(at);
                expect(chunk.getInhabitedTime()>=61000
                        && chunk.getNoiseBiome(at.getX()>>2,at.getY()>>2,at.getZ()>>2)
                        .is(i==0 ? IslandBands.FOREST : IslandBands.STEPPE)
                        && chunk.getBlockState(at).is(i==0 ? EndIslands.GLOWCAP.get() : EndIslands.STARGRASS.get()),
                        "changed island "+at);
                System.out.println("TAS_ISLAND_RECHECK reopen="+reopen+" marker="+at);
            }
            if (reopen) return null;
            var entity=level.getEntity(data.getUUID(KEY+"model"));
            if (entity!=null) entity.discard();
            player.teleportTo(server.overworld(),home.x,home.y,home.z,0,0);
            player.setGameMode(GameType.SURVIVAL);
            return new View("home",home,BlockPos.ZERO,0);
        }
        if (home==null) {
            home=player.position();
            player.setGameMode(GameType.SPECTATOR);
        }
        if (step<2) {
            var at=habitat(level,step==0);
            if (at==null) return null;
            data.putLong(KEY+step,at.asLong());
            var eye=at.getBottomCenter().add(0,step==0?11:5,step==0?12:8);
            return look(player,level,step==0?"chorus_forest":"starlit_wastes",at,0,eye,
                    at.getBottomCenter().add(0,step==0?3:0,0));
        }
        var at=BlockPos.of(data.getLong(KEY+1));
        var center=at.getBottomCenter().add(0,3,0);
        StarSkate model;
        if (step==2) {
            model=StarSkate.TYPE.get().create(level);
            model.setNoAi(true);
            model.setPersistenceRequired();
            model.moveTo(center.x,center.y,center.z,0,0);
            model.setYBodyRot(0);
            model.setYHeadRot(0);
            expect(level.addFreshEntity(model),"star skate setup");
            data.putUUID(KEY+"model",model.getUUID());
        } else model=(StarSkate)level.getEntity(data.getUUID(KEY+"model"));
        expect(model!=null && model.isAlive(),"lost star skate");
        var eye=switch (step) {
            case 2 -> center.add(1.35,1.8,2.55);
            case 3 -> center.add(2.85,1,-.2);
            default -> center.add(-.8,-1.2,2.55);
        };
        return look(player,level,step==2?"star_skate":step==3?"star_skate_turn":"star_skate_under",
                at,model.getId(),eye,center.add(0,.3,-.12));
    }

    private static View look(ServerPlayer player,ServerLevel level,String name,BlockPos at,int id,Vec3 eye,Vec3 aim) {
        var diff=aim.subtract(eye);
        float yaw=(float)Math.toDegrees(Math.atan2(-diff.x,diff.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(diff.y,diff.horizontalDistance()));
        player.teleportTo(level,eye.x,eye.y-player.getEyeHeight(),eye.z,yaw,pitch);
        return new View(name,eye,at,id);
    }

    private static BlockPos habitat(ServerLevel level,boolean forest) {
        var source=level.getChunkSource();
        expect(++generated<=6,"missing island vegetation, forest="+forest);
        for (int n=0;n<12000;n++) {
            int x=(forest?-1:1)*(96+random.nextInt(480)),z=random.nextInt(960)-480;
            if (!level.getUncachedNoiseBiome(x*4+2,16,z*4+2)
                    .is(forest?IslandBands.FOREST:IslandBands.STEPPE)) continue;
            int floor=source.getGenerator().getBaseHeight(x*16+8,z*16+8,Heightmap.Types.WORLD_SURFACE_WG,
                    level,source.randomState());
            if (floor<44) continue;
            var chunk=level.getChunk(x,z);
            int count=0,chorus=0;
            BlockPos pick=null;
            var center=chunk.getPos().getBlockAt(8,floor,8);
            for (var p:BlockPos.betweenClosed(center.offset(-8,-16,-8),center.offset(7,20,7))) {
                var state=chunk.getBlockState(p);
                if (state.is(Blocks.CHORUS_PLANT)) chorus++;
                if (!state.is(forest ? EndIslands.GLOWCAP.get() : EndIslands.STARGRASS.get())) continue;
                count++;
                if (pick==null || p.distSqr(center)<pick.distSqr(center)) pick=p.immutable();
            }
            if (count<3 || forest && chorus<8) return null;
            chunk.setInhabitedTime(61000);
            chunk.setUnsaved(true);
            System.out.println("TAS_ISLAND_NATURAL forest="+forest+" at="+pick+" plants="+count+" chorus="+chorus
                    +" generated="+generated);
            return pick;
        }
        throw new IllegalStateException("no preliminary island candidates");
    }
}
