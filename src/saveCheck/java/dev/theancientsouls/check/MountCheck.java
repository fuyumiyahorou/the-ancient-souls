package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.myth.mount.FlightMount;
import dev.theancientsouls.myth.mount.FlightMounts;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Two wild species at their native scale, then one real owner, saddle, input channel and fitted bow. */
public final class MountCheck {
    private static final String KEY="tas_save_check:mount";
    private record Frame(String name,Vec3 eye,int id) {}
    private static Frame view;
    private static CompletableFuture<Frame> work;
    private static CompletableFuture<Void> shot;
    private static int step,age,stable,fov;
    private static CameraType camera;
    private static boolean hidden,ready;
    private static double gamma;
    private static Vec3 center,hover;
    private static FlightMount subject;
    private static double ground;
    private static final String[] SHOTS={"pegasus","pegasus_turn","pegasus_foal",
            "griffin","griffin_turn","griffin_chick"};

    public static boolean tick(Minecraft mc,boolean reopen) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<12) return false;
        expect(++age<760,"mount timeout step="+step+" vehicle="+mc.player.getVehicle());
        if (camera==null && !reopen) {
            camera=mc.options.getCameraType();
            hidden=mc.options.hideGui;
            fov=mc.options.fov().get();
            gamma=mc.options.gamma().get();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.fov().set(36);
            mc.options.gamma().set(.86);
            mc.getWindow().setWindowed(1280,720);
            NeoForge.EVENT_BUS.addListener(MountCheck::capture);
        }
        if (work!=null) {
            if (!work.isDone()) return false;
            view=work.join();
            work=null;
            if (reopen) return true;
            advance();
        }
        if (shot!=null) {
            if (!shot.isDone()) return false;
            shot.join();
            shot=null;
            view=null;
            advance();
        }
        mc.getToasts().clear();
        if (step==19 && (age<4 || mc.player.isUsingItem())) return false;
        if (reopen || step<=12 && step%2==0 || step==19 || step==22 || step==24) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            int now=step;
            work=server.submit(()->prepare(server.getPlayerList().getPlayer(id),now,reopen));
            return false;
        }
        if (step<12) {
            if (mc.player.getEyePosition().distanceToSqr(view.eye)>.04
                    || !(mc.level.getEntity(view.id) instanceof FlightMount mount)
                    || mount.isBaby()!=(step/2%3==2)) { stable=0;return false; }
            if (++stable==(step==1?48:22)) {
                if (step==1 || step==7) MobPixelCheck.verify(mc,view.id);
                ready=true;
            }
            return false;
        }
        var o=mc.options;
        if (step==25) {
            if (mc.player.isPassenger() || ++stable<14) return false;
            o.setCameraType(camera);
            o.hideGui=hidden;
            o.fov().set(fov);
            o.gamma().set(gamma);
            return true;
        }
        if (!(mc.player.getVehicle() instanceof FlightMount mount) || !mount.pilot(mc.player)
                || !(mc.player.getMainHandItem().getItem() instanceof BowItem)) return false;
        switch (step) {
            case 13 -> {
                if (age<16) return false;
                ground=mount.getY();
                o.keyJump.setDown(true);
                expect(mc.player.isHandsBusy(),"ascent has free hands");
                KeyMapping.click(o.keyUse.getKey());
                advance();
            }
            case 14 -> {
                expect(!mc.player.isUsingItem(),"began using an item during ascent");
                if (!mount.airborne() || mount.getY()<ground+4) return false;
                o.keyJump.setDown(false);
                expect(!mc.player.isHandsBusy(),"hover blocks use");
                advance();
            }
            case 15 -> {
                if (age<12) return false;
                hover=mount.position();
                mc.player.setYRot(mc.player.getYRot()+85);
                mc.player.setXRot(-18);
                advance();
            }
            case 16 -> {
                if (age<28) return false;
                expect(hover.distanceToSqr(mount.position())<.003 && !mc.player.isHandsBusy(),"look moved hover");
                o.keyUse.setDown(true);
                KeyMapping.click(o.keyUse.getKey());
                advance();
            }
            case 17 -> {
                if (!mc.player.isUsingItem() || mc.player.getTicksUsingItem()<24) return false;
                o.keyUp.setDown(true);
                expect(mc.player.isHandsBusy(),"forward did not occupy hands");
                advance();
            }
            case 18 -> {
                if (age<8 || hover.distanceToSqr(mount.position())<1) return false;
                expect(mc.player.isUsingItem(),"steering cancelled drawn bow");
                o.keyUse.setDown(false);
                advance();
            }
            case 20 -> {
                o.keyUp.setDown(false);
                o.keySprint.setDown(true);
                expect(mc.player.isHandsBusy(),"descent did not occupy hands");
                advance();
            }
            case 21 -> {
                if (mount.airborne()) return false;
                o.keySprint.setDown(false);
                advance();
            }
            case 23 -> {
                if (age<6) return false;
                expect(!mc.player.isHandsBusy(),"ground idle occupied hands");
                advance();
            }
        }
        return false;
    }

    private static void advance() {
        step++;
        age=stable=0;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null || mc.level==null) return;
        ready=false;
        var saved=new CompletableFuture<Void>();
        shot=saved;
        Screenshot.grab(mc.gameDirectory,view.name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static Frame prepare(ServerPlayer p,int n,boolean reopen) {
        var level=p.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"not a mount fixture");
        if (reopen) {
            expect(p.getPersistentData().hasUUID(KEY),"missing mount id");
            var id=p.getPersistentData().getUUID(KEY);
            var marker=BlockPos.of(p.getPersistentData().getLong(KEY+"pos"));
            level.getChunkAt(marker);
            expect(level.getEntity(id) instanceof FlightMount saved && saved.ownerId().equals(p.getUUID())
                    && saved.saddled() && !saved.isBaby() && !saved.isVehicle()
                    && !saved.airborne() && !saved.assisting(),"mount persistence");
            System.out.println("TAS_MOUNT reopen owner=true saddle=true adult=true");
            return null;
        }
        if (n==0) {
            p.setGameMode(GameType.SPECTATOR);
            var at=p.chunkPosition().getBlockAt(8,210,8);
            center=at.getBottomCenter();
            for (var pos:BlockPos.betweenClosed(at.offset(-22,-1,-22),at.offset(22,-1,22)))
                level.setBlock(pos,Blocks.GRASS_BLOCK.defaultBlockState(),2);
            level.setWeatherParameters(3000,0,false,false);
            level.setDayTime(4500);
            level.updateSkyBrightness();
        }
        if (n<12) {
            if (subject!=null) subject.discard();
            int i=n/2;
            boolean baby=i%3==2;
            subject=(i<3?FlightMounts.PEGASUS:FlightMounts.GRIFFIN).get().create(level);
            subject.setBaby(baby);
            subject.setPersistenceRequired();
            subject.setNoAi(true);
            float yaw=i%3==1?-86:25;
            subject.moveTo(center.x,center.y,center.z,yaw,0);
            subject.setYHeadRot(yaw);
            subject.setYBodyRot(yaw);
            expect(level.addFreshEntity(subject),"mount model spawn");
            var eye=center.add(0,baby?1.06:1.5,baby?3.05:4.4);
            p.teleportTo(level,eye.x,eye.y-p.getEyeHeight(),eye.z,180,6);
            return new Frame(SHOTS[i],eye,subject.getId());
        }
        if (n==12) {
            subject.discard();
            subject=FlightMounts.GRIFFIN.get().create(level);
            subject.moveTo(center.x,center.y,center.z,0,0);
            expect(level.addFreshEntity(subject),"training mount spawn");
            p.setGameMode(GameType.SURVIVAL);
            p.teleportTo(level,center.x,center.y,center.z+2,180,0);
            p.getInventory().clearContent();
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.RABBIT,4));
            for (int i=0;i<4;i++) p.interactOn(subject,InteractionHand.MAIN_HAND);
            expect(p.getMainHandItem().isEmpty() && p.getUUID().equals(subject.ownerId()),"rabbit taming");
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SADDLE));
            p.interactOn(subject,InteractionHand.MAIN_HAND);
            expect(subject.saddled() && p.getMainHandItem().isEmpty(),"mount saddle");
            p.interactOn(subject,InteractionHand.MAIN_HAND);
            expect(subject.pilot(p),"owner failed to board");
            var bow=Equipment.assemble(Fittings.core("bow"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            p.setItemInHand(InteractionHand.MAIN_HAND,bow);
            p.getInventory().setItem(8,new ItemStack(Items.ARROW,3));
            p.inventoryMenu.broadcastChanges();
        } else if (n==19) {
            var arrows=level.getEntitiesOfClass(AbstractArrow.class,p.getBoundingBox().inflate(40),a->a.getOwner()==p);
            expect(FlightMounts.busy(p) && arrows.size()==1 && !p.isUsingItem(),"release while steering "+arrows.size());
            System.out.println("TAS_MOUNT hover=true ascent=true movingRelease=true arrows="+arrows.size());
        } else if (n==22) {
            expect(subject.pilot(p) && !subject.airborne() && subject.onGround(),"flight landing");
        } else if (n==24) {
            p.stopRiding();
            p.getPersistentData().putUUID(KEY,subject.getUUID());
            p.getPersistentData().putLong(KEY+"pos",subject.blockPosition().asLong());
            System.out.println("TAS_MOUNT saddle=true landed=true dismounted=true");
        }
        return null;
    }
}
