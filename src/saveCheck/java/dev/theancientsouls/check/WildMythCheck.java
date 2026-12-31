package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;
import dev.theancientsouls.myth.drakes.DrakeEgg;
import dev.theancientsouls.myth.drakes.ElementalDrakes;
import dev.theancientsouls.myth.mount.FlightMount;
import dev.theancientsouls.myth.wild.WildMyths;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Isolated FIELD save. Shorten only a persisted incubation countdown after its first natural tick. */
final class WildMythCheck {
    private record Frame(String label,Vec3 eye,int id,boolean baby) {}
    private static Frame frame;
    private static CompletableFuture<Frame> job;
    private static CompletableFuture<Void> shot;
    private static boolean hidden,ready,shortened,verified;
    private static int fov,step,wait,stable;
    private static double gamma;
    private static CameraType initial;
    private static BlockPos center;
    private static final UUID[] children=new UUID[3];
    private static Mob subject;

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<12) return false;
        expect(++wait<520,"wild myth timeout step="+step+" frame="+frame);
        if (initial==null) {
            initial=mc.options.getCameraType();
            hidden=mc.options.hideGui;
            fov=mc.options.fov().get();
            gamma=mc.options.gamma().get();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.fov().set(37);
            mc.options.gamma().set(.86);
            mc.getWindow().setWindowed(1280,720);
            NeoForge.EVENT_BUS.addListener(WildMythCheck::capture);
        }
        if (shot!=null) {
            if (!shot.isDone()) return false;
            shot.join();
            shot=null;
            step++;
            wait=stable=0;
            frame=null;
        }
        if (step==20) {
            mc.options.setCameraType(initial);
            mc.options.hideGui=hidden;
            mc.options.fov().set(fov);
            mc.options.gamma().set(gamma);
            return true;
        }
        if (job!=null) {
            if (!job.isDone()) return false;
            frame=job.join();
            job=null;
        }
        if (frame==null) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            int n=step;
            job=server.submit(()->prepare(server.getPlayerList().getPlayer(id),n));
            return false;
        }
        mc.getToasts().clear();
        if (mc.player.getEyePosition().distanceToSqr(frame.eye)>.04) return false;
        if (step>0 && (!(mc.level.getEntity(frame.id) instanceof Mob live) || live.isBaby()!=frame.baby
                || live instanceof FlightMount mount && mount.saddled()==frame.baby)) return false;
        if (++stable==(step==0?46:20)) {
            if (step>0) {
                var model=(Mob)mc.level.getEntity(frame.id);
                if (!frame.baby) MobPixelCheck.verify(mc,frame.id);
                MobPixelCheck.alternate(mc,model);
            }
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
        Screenshot.grab(mc.gameDirectory,frame.label+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
    private static BlockPos nest(int i) { return center.offset((i-1)*3,0,0); }

    private static Frame prepare(ServerPlayer p,int n) {
        var world=p.serverLevel();
        expect("wildmyths".equals(System.getProperty("tas.saveCheck"))
                && SaveCheck.WORLD_LABEL.equals(world.getServer().getWorldData().getLevelName())
                && world.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize()
                .getFileName().toString().startsWith("tas-wildmyths-"),"not disposable wild myth fixture");
        if (n==0) {
            center=p.chunkPosition().getBlockAt(8,215,8);
            for (var pos:BlockPos.betweenClosed(center.offset(-17,-1,-17),center.offset(17,-1,17)))
                world.setBlock(pos,Blocks.GRASS_BLOCK.defaultBlockState(),2);
            world.setWeatherParameters(3000,0,false,false);
            world.setDayTime(4800);
            world.updateSkyBrightness();
            p.setGameMode(GameType.SURVIVAL);
            var at=center.south(3).getBottomCenter();
            p.teleportTo(world,at.x,at.y,at.z,180,20);
            for (int i=0;i<3;i++) {
                var base=nest(i).below();
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(DrakeEgg.item(i)));
                var hit=new BlockHitResult(base.getCenter().add(0,.5,0),Direction.UP,base,false);
                expect(p.getMainHandItem().useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,hit)).consumesAction()
                        && p.getMainHandItem().isEmpty(),"egg not consumed "+i);
                var clutch=(DrakeEgg.Clutch)world.getBlockEntity(nest(i));
                expect(p.getUUID().equals(clutch.owner()) && clutch.remaining()==DrakeEgg.DURATION,"unbound egg");
                children[i]=clutch.child();
            }
            p.setGameMode(GameType.SPECTATOR);
            var eye=center.getBottomCenter().add(0,1.48,7);
            p.teleportTo(world,eye.x,eye.y-p.getEyeHeight(),eye.z,180,11);
            return new Frame("drake_clutches",eye,-1,false);
        }
        if (!shortened) {
            for (int i=0;i<3;i++) {
                var clutch=(DrakeEgg.Clutch)world.getBlockEntity(nest(i));
                if (clutch.remaining()>=DrakeEgg.DURATION) return null;
            }
            for (int i=0;i<3;i++) {
                var clutch=(DrakeEgg.Clutch)world.getBlockEntity(nest(i));
                var tag=clutch.saveWithFullMetadata(world.registryAccess());
                tag.putInt("Remaining",40);
                clutch.loadWithComponents(tag,world.registryAccess());
                clutch.setChanged();
            }
            shortened=true;
            return null;
        }
        if (!verified) {
            for (int i=0;i<3;i++) {
                if (!(world.getEntity(children[i]) instanceof FlightMount m)) return null;
                m.setNoAi(true);
                expect(m.isBaby() && m.element()==i && !m.saddled() && p.getUUID().equals(m.ownerId())
                        && world.isEmptyBlock(nest(i)),"hatch result "+i);
                m.moveTo(center.getX()-10,center.getY(),center.getZ()-10+i*4,0,0);
            }
            expect(world.getEntitiesOfClass(FlightMount.class,new AABB(center).inflate(16)).size()==3,"duplicate clutch");
            System.out.println("TAS_WILD_HATCH realPlace=true shortenedRemaining=40 owners=3 unique=3");
            verified=true;
        }
        boolean baby=n<17 && n%2==1;
        if (subject!=null && !(n<=6 && !baby)) subject.discard();
        var spot=center.getBottomCenter();
        if (n<=6) {
            var mount=(FlightMount)world.getEntity(children[(n-1)/2]);
            if (!baby) {
                mount.setBaby(false);
                p.setGameMode(GameType.SURVIVAL);
                p.teleportTo(world,spot.x,spot.y,spot.z+3,180,0);
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SADDLE));
                p.interactOn(mount,InteractionHand.MAIN_HAND);
                expect(mount.saddled() && p.getMainHandItem().isEmpty(),"saddle failed");
                p.setGameMode(GameType.SPECTATOR);
            }
            subject=mount;
        } else {
            if (n<13) subject=List.of(WildMyths.UNICORN.get(),WildMyths.COCKATRICE.get(),WildMyths.WYVERN.get())
                    .get((n-7)/2).create(world);
            else subject=ElementalDrakes.wild(n<17?1+(n-13)/2:n-17,n>=17).create(world);
            subject.setBaby(baby);
            subject.setNoAi(true);
            subject.setPersistenceRequired();
        }
        float yaw=n>=17?-46:32;
        subject.moveTo(spot.x,spot.y,spot.z,yaw,0);
        subject.setYHeadRot(yaw);
        subject.setYBodyRot(yaw);
        if (n>=7) expect(world.addFreshEntity(subject),"subject spawn");
        double size=subject.getBbHeight();
        double distance=Math.max(2.6,size*(n>=17?2.35:2.02));
        var eye=spot.add(0,size*.8,distance);
        p.teleportTo(world,eye.x,eye.y-p.getEyeHeight(),eye.z,180,7);
        String name=BuiltInRegistries.ENTITY_TYPE.getKey(subject.getType()).getPath();
        return new Frame(name+(baby?"_young":""),eye,subject.getId(),baby);
    }
}
