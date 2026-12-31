package dev.theancientsouls.check;

import dev.theancientsouls.infernal.command.BoneMarshal;
import dev.theancientsouls.infernal.command.MarshalWyrm;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Sample the live passenger tree, then kill its vehicle in flight and follow the same rider. */
final class MarshalCheck {
    private enum View {
        MOUNTED(18,12.1,2.07), TURN(-118,14.2,2.05), PROFILE(62,13.2,2.05), FLIGHT(32,14.2,5.35),
        LANDING(-151,7.4,1.26), FOOT(27,6.2,1.36);
        final float yaw;
        final double distance, aim;
        View(float yaw,double distance,double aim) { this.yaw=yaw; this.distance=distance; this.aim=aim; }
        boolean mounted() { return this!=LANDING && this!=FOOT; }
    }
    private record Stage(int rider,BlockPos base) {}
    private static CameraType camera;
    private static boolean hidden,ready;
    private static int fov,index,ticks,stable;
    private static double gamma;
    private static CompletableFuture<Stage> setup;
    private static CompletableFuture<Void> saved;

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<25) return false;
        if (camera==null) {
            camera=mc.options.getCameraType();
            fov=mc.options.fov().get();
            hidden=mc.options.hideGui;
            gamma=mc.options.gamma().get();
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(32);
            NeoForge.EVENT_BUS.addListener(MarshalCheck::capture);
        }
        mc.getToasts().clear();
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            ticks=stable=0;
            if (++index==View.values().length) {
                mc.options.setCameraType(camera);
                mc.options.hideGui=hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println("TAS_MARSHAL_ART_OK poses=6 mounted=4 foot=2");
                return true;
            }
        }
        var view=View.values()[index];
        expect(++ticks<350,"marshal view timed out "+view);
        if (ticks==1 || view==View.FLIGHT && ticks%85==0 && setup.isDone()) {
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            var previous=setup==null ? null : setup.join();
            setup=server.submit(()->stage(server.getPlayerList().getPlayer(player),previous,view));
            return false;
        }
        if (!setup.isDone()) return false;
        var stage=setup.join();
        if (!(mc.level.getEntity(stage.rider()) instanceof BoneMarshal rider) || !rider.isAlive()
                || !aligned(mc,stage,rider,view)) {
            ready=false;
            stable=0;
            return false;
        }
        int wait=index==0 ? 44 : view==View.FLIGHT ? 1 : 18;
        if (++stable==wait) {
            // verify() sweeps attack and walk on a new model. alternate() reads the current client entities.
            if (view==View.MOUNTED) {
                MobPixelCheck.verify(mc,rider.getId());
                MobPixelCheck.verify(mc,rider.getVehicle().getId());
            }
            MobPixelCheck.alternate(mc,rider);
            if (rider.getVehicle() instanceof MarshalWyrm mount) MobPixelCheck.alternate(mc,mount);
            System.out.println("TAS_MARSHAL_VIEW "+view+" rider="+rider.getId()+" mounted="+rider.isPassenger());
            ready=true;
        }
        return false;
    }

    private static boolean aligned(Minecraft mc,Stage stage,BoneMarshal rider,View view) {
        var base=stage.base().getBottomCenter();
        if (Math.abs(mc.player.getZ()-base.z-view.distance)>.1 || mc.player.getEyeY()<base.y) return false;
        if (view.mounted()) {
            return rider.getVehicle() instanceof MarshalWyrm dragon && dragon.getFirstPassenger()==rider
                    && dragon.isAlive() && Math.abs(Mth.wrapDegrees(dragon.yBodyRot-view.yaw))<4
                    && (view==View.FLIGHT ? dragon.getY()-base.y>2.6 && dragon.getY()-base.y<3.9
                            && dragon.distanceToSqr(dragon.xo,dragon.yo,dragon.zo)>.01
                            : dragon.position().distanceToSqr(base)<.09)
                    && rider.position().distanceToSqr(dragon.getPassengerRidingPosition(rider))<.02;
        }
        return !rider.isPassenger() && rider.position().distanceToSqr(base)<.02
                && Math.abs(Mth.wrapDegrees(rider.yBodyRot-view.yaw))<4;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        ready=false;
        var result=new CompletableFuture<Void>();
        saved=result;
        String file="marshal_"+View.values()[index].name().toLowerCase(java.util.Locale.ROOT)+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    private static Stage stage(ServerPlayer player,Stage last,View view) {
        var level=player.serverLevel();
        var server=level.getServer();
        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign world");
        BoneMarshal rider;
        BlockPos base;
        if (last==null) {
            player.setGameMode(GameType.SPECTATOR);
            base=player.chunkPosition().getBlockAt(8,248,8);
            server.setDifficulty(Difficulty.NORMAL,true);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(4400);
            level.updateSkyBrightness();
            for (int x=-13;x<=13;x++) for (int z=-9;z<=16;z++) {
                level.setBlock(base.offset(x,-1,z),Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),2);
                if (z!=-9) continue;
                for (int y=0;y<=9;y++) {
                    var block=Math.abs(x)%5==4 ? Blocks.CHISELED_POLISHED_BLACKSTONE : Blocks.NETHER_BRICKS;
                    if (Math.abs(x)==4 && y==2) block=Blocks.SHROOMLIGHT;
                    level.setBlock(base.offset(x,y,z),block.defaultBlockState(),2);
                }
            }
            rider=(BoneMarshal)BoneMarshal.create(level);
            rider.setNoAi(true);
            rider.moveTo(base,view.yaw,0);
            expect(level.addFreshEntity(rider),"marshal spawn");
            level.tickNonPassenger(rider);
        } else {
            base=last.base();
            rider=(BoneMarshal)level.getEntity(last.rider());
            expect(rider!=null && rider.isAlive(),"marshal despawn");
        }
        if (view!=View.FOOT) {
            expect(rider.getVehicle() instanceof MarshalWyrm,"marshal never mounted");
            var dragon=(MarshalWyrm)rider.getVehicle();
            dragon.setYRot(view.yaw);
            dragon.setYHeadRot(view.yaw);
            dragon.setYBodyRot(view.yaw);
            // Vanilla only turns a mob carrying another mob when it moves horizontally.
            // Let the vehicle's actual return-to-roost flight propagate that rotation.
            dragon.teleportTo(base.getX()+(view==View.FLIGHT ? 2.5 : 3.5),
                    base.getY()+(view==View.FLIGHT ? 10 : view.mounted()?2:8),base.getZ()+.5);
            if (view==View.LANDING) {
                expect(dragon.hurt(level.damageSources().generic(),10000) && !dragon.isAlive()
                        && rider.onFoot() && !rider.isPassenger() && rider.blockPosition().equals(base)
                        && rider.getHealth()==rider.getMaxHealth(),"failed aerial dismount");
            }
        }
        rider.setYRot(view.yaw);
        rider.setYHeadRot(view.yaw);
        rider.setYBodyRot(view.yaw);
        double lift=view.mounted() ? 1.18 : .42;
        player.teleportTo(level,base.getX()+.5,base.getY()+view.aim+lift-player.getEyeHeight(),
                base.getZ()+.5+view.distance,180,(float)Math.toDegrees(Math.atan2(lift,view.distance)));
        return new Stage(rider.getId(),base);
    }
}
