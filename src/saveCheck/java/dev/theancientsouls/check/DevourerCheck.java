package dev.theancientsouls.check;

import dev.theancientsouls.end.devourer.AstralDevourer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Photograph an actual bait summon, first charge and mid-chain cut in the disposable End. */
final class DevourerCheck {
    private static final String[] SHOTS={"astral_devourer","astral_devourer_turn",
            "astral_devourer_windup","astral_devourer_split"};
    private static final Vec3 BASE=new Vec3(1490,155,7.625);
    private record Part(int id,Vec3 pos,boolean head,boolean tail,int cast) {}
    private record View(List<Part> parts,Vec3 eye) {}
    private static CameraType camera;
    private static boolean hidden,ready;
    private static int index,stable,ticks,fov;
    private static double gamma;
    private static CompletableFuture<View> setup;
    private static CompletableFuture<Void> written;

    private DevourerCheck() {}

    static boolean tick(Minecraft mc) {
        if (setup!=null && setup.isCompletedExceptionally()) setup.join();
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<8) return false;
        if (camera==null) {
            camera=mc.options.getCameraType();
            hidden=mc.options.hideGui;
            gamma=mc.options.gamma().get();
            fov=mc.options.fov().get();
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(1d);
            mc.options.fov().set(34);
            NeoForge.EVENT_BUS.addListener(DevourerCheck::capture);
            NeoForge.EVENT_BUS.addListener(DevourerCheck::serverTick);
        }
        mc.getToasts().clear();
        if (written!=null) {
            if (!written.isDone()) return false;
            written.join();
            written=null;
            setup=null;
            stable=ticks=0;
            if (++index==SHOTS.length) {
                mc.options.setCameraType(camera);
                mc.options.hideGui=hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println("TAS_DEVOURER_ART_OK views=4 initial=16 after_split=15 chains=2");
                return true;
            }
        }
        if (setup==null) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            int view=index;
            var result=new CompletableFuture<View>();
            setup=result;
            server.execute(()->{
                try {
                    expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign devourer save");
                    if (view==0) {
                        server.setDifficulty(Difficulty.NORMAL,true);
                        session=new Session(server.getPlayerList().getPlayer(id));
                    }
                    session.begin(view,result);
                } catch (Throwable failure) { result.completeExceptionally(failure); }
            });
            return false;
        }
        expect(++ticks<470,"devourer view timeout "+SHOTS[index]);
        if (ready || !setup.isDone() || mc.level.dimension()!=Level.END) return false;
        var frame=setup.join();
        if (mc.player.getEyePosition().distanceToSqr(frame.eye)>.15) return false;
        var visible=new ArrayList<AstralDevourer>();
        for (var part:frame.parts) {
            if (!(mc.level.getEntity(part.id) instanceof AstralDevourer mob) || mob.head()!=part.head
                    || mob.tail()!=part.tail || mob.cast()!=part.cast || mob.distanceToSqr(part.pos)>.03) {
                stable=0;
                return false;
            }
            visible.add(mob);
        }
        if (++stable<(index==0?40:16)) return false;
        if (index==0) MobPixelCheck.verify(mc,visible.get(1).getId());
        int heads=0,tails=0;
        for (int i=0;i<visible.size();i++) {
            var mob=visible.get(i);
            if (mob.head()) heads++;
            if (mob.tail()) tails++;
            if (mob.head() || mob.tail() || i==2) MobPixelCheck.alternate(mc,mob);
        }
        expect(heads==(index==3?2:1) && tails==heads,"head/tail count");
        System.out.println("TAS_DEVOURER_VIEW "+SHOTS[index]+" sections="+visible.size()
                +" heads="+heads+" tails="+tails+" cast="+visible.getFirst().cast());
        ready=true;
        return false;
    }

    // Server-only state. Pause pursuit by leaving survival, never by replacing or posing the sections.
    private static Session session;
    private static void serverTick(ServerTickEvent.Post event) {
        var s=session;
        if (s==null || s.result==null || s.result.isDone() || event.getServer()!=s.player.serverLevel().getServer()) return;
        try { s.advance(); } catch (Throwable failure) { s.result.completeExceptionally(failure); }
    }

    private static final class Session {
        final ServerPlayer player;
        final ServerLevel end;
        final List<AstralDevourer> parts=new ArrayList<>();
        CompletableFuture<View> result;
        int view,age;

        Session(ServerPlayer p) {
            player=p;
            end=p.serverLevel().getServer().getLevel(Level.END);
        }

        void begin(int view,CompletableFuture<View> result) {
            this.view=view;
            this.result=result;
            age=0;
            if (view==0) {
                floatCamera();
                player.teleportTo(end,BASE.x,BASE.y+12,BASE.z,0,0);
            } else if (view==1 || view==3) {
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(end,BASE.x+2,BASE.y+6,BASE.z,0,0);
                if (view==3) {
                    var victim=parts.get(7);
                    expect(victim.hurt(player.damageSources().playerAttack(player),10000) && victim.isRemoved(),
                            "middle section survived");
                    parts.remove(7);
                    expect(parts.get(6).tail() && parts.get(7).head() && parts.getFirst().cast()==0,"failed promotion");
                }
            }
        }

        void advance() {
            expect(++age<300,"devourer stage "+view);
            if (view==0) {
                if (age<12 || !end.isPositionEntityTicking(BlockPos.containing(BASE))) return;
                var base=BlockPos.containing(BASE);
                for (int x=-4;x<=24;x++) for (int z=-13;z<=22;z++) {
                    var floor=base.offset(x,5,z);
                    var tile=Math.floorMod(x,5)==1 && Math.floorMod(z,5)==0?Blocks.SEA_LANTERN:
                            (x==-4 || x==24 || z==-13 || z==22)?Blocks.PURPUR_BLOCK:Blocks.END_STONE_BRICKS;
                    end.setBlock(floor,tile.defaultBlockState(),2);
                }
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(end,BASE.x,BASE.y,BASE.z,0,0);
                var bait=AstralDevourer.BAIT.toStack();
                player.setItemInHand(InteractionHand.MAIN_HAND,bait);
                bait.getItem().use(end,player,InteractionHand.MAIN_HAND);
                parts.addAll(end.getEntitiesOfClass(AstralDevourer.class,new AABB(base).inflate(24)));
                parts.sort(Comparator.comparingDouble((AstralDevourer mob)->mob.getZ()).reversed());
                expect(bait.isEmpty() && parts.size()==16 && parts.getFirst().head() && parts.getLast().tail(),
                        "invalid live bait summon "+parts.size());
            }
            if (view==1 && parts.getFirst().cast()==0) return;
            if (view==3 && age<14) return;
            floatCamera();
            var head=parts.getFirst();
            var center=head.position().add(0,.55,0);
            Vec3 eye;
            if (view==0 || view==2) {
                var forward=Vec3.directionFromRotation(head.getXRot(),head.getYRot());
                var side=forward.cross(new Vec3(0,1,0)).normalize();
                eye=center.add(forward.scale(3.65)).add(side.scale(view==0?2.12:-1.65)).add(0,1.15,0);
            } else {
                AABB bounds=head.getBoundingBox();
                for (var part:parts) bounds=bounds.minmax(part.getBoundingBox());
                center=bounds.getCenter();
                // Fit the whole chain after projecting its real 3D positions onto the camera plane.
                var toward=new Vec3(.88,1.10,.3).normalize();
                var right=toward.cross(new Vec3(0,1,0)).normalize();
                var up=right.cross(toward);
                double distance=6;
                for (var part:parts) {
                    var point=part.getBoundingBox().getCenter().subtract(center);
                    double extent=Math.max(Math.abs(point.dot(up))+1.15,(Math.abs(point.dot(right))+1.3)*.57);
                    distance=Math.max(distance,point.dot(toward)+extent/.287);
                }
                eye=center.add(toward.scale(distance));
            }
            var aim=center.subtract(eye);
            float yaw=(float)Math.toDegrees(Math.atan2(-aim.x,aim.z));
            float pitch=(float)Math.toDegrees(Math.atan2(-aim.y,aim.horizontalDistance()));
            player.teleportTo(end,eye.x,eye.y-player.getEyeHeight(),eye.z,yaw,pitch);
            player.setDeltaMovement(Vec3.ZERO);
            var frame=parts.stream().map(m->new Part(m.getId(),m.position(),m.head(),m.tail(),m.cast())).toList();
            result.complete(new View(frame,eye));
        }

        void floatCamera() {
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying=true;
            player.onUpdateAbilities();
            player.fallDistance=0;
        }
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        ready=false;
        var captured=new CompletableFuture<Void>();
        written=captured;
        Screenshot.grab(mc.gameDirectory,SHOTS[index]+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents contents && contents.getKey().equals("screenshot.success"))
                captured.complete(null);
            else captured.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
}
