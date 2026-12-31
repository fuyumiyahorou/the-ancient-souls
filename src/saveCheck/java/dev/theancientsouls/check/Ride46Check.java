package dev.theancientsouls.check;

import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.HudLayout.Box;
import dev.theancientsouls.clienthud.HudLayout.Slot;
import dev.theancientsouls.combat.BattleHud;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.myth.mount.FlightMount;
import dev.theancientsouls.myth.mount.FlightMounts;
import dev.theancientsouls.trauma.Trauma;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** A real mounted pilot and second-phase boss plus two extra server boss bars at minimum GUI size. */
final class Ride46Check {
    private static CompletableFuture<Boolean> work;
    private static CompletableFuture<Void> capture;
    private static int age,stable;

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<12) return false;
        expect(++age<320,"ride timeout "+mc.player.getVehicle()+" phase="+BattleHud.secondPhase()
                +" bars="+HudLayout.lastBossBottom()+" leg="+Trauma.hp(mc.player,4));
        if (work==null) {
            mc.options.hideGui=false;
            mc.options.guiScale().set(2);
            mc.getWindow().setWindowed(640,480);
            mc.resizeDisplay();
            NeoForge.EVENT_BUS.addListener(Ride46Check::frame);
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            work=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
        }
        if (!work.isDone()) return false;
        work.join();
        if (capture!=null) {
            if (!capture.isDone()) return false;
            capture.join();
            return true;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (!(mc.player.getVehicle() instanceof FlightMount mount) || mount.getMaxHealth()<=60
                || mount.getHealth()<=60 || mount.getHealth()>=mount.getMaxHealth()
                || !BattleHud.secondPhase() || HudLayout.lastBossBottom()<50 || !Trauma.legDisabled(mc.player)
                || mc.getWindow().getGuiScaledWidth()!=320 || mc.getWindow().getGuiScaledHeight()!=240) {
            stable=0;
            return false;
        }
        if (++stable>=6) capture=new CompletableFuture<>();
        return false;
    }

    private static boolean prepare(ServerPlayer p) {
        var level=p.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign save");
        p.setGameMode(GameType.SURVIVAL);
        level.setDayTime(4800);
        level.setWeatherParameters(6000,0,false,false);
        var center=p.chunkPosition().getBlockAt(8,192,8);
        for (int x=-7;x<=7;x++) for (int z=-7;z<=7;z++) {
            level.setBlockAndUpdate(center.offset(x,-1,z),Blocks.STONE_BRICKS.defaultBlockState());
            if (Math.abs(x)==7 || Math.abs(z)==7)
                level.setBlockAndUpdate(center.offset(x,0,z),Blocks.STONE_BRICK_WALL.defaultBlockState());
        }
        var at=center.north(4).getBottomCenter();
        p.teleportTo(level,at.x,at.y,at.z,0,12);
        var mount=FlightMounts.hatch(level,1,p.getUUID());
        mount.setBaby(false);
        mount.moveTo(at.x,at.y,at.z,0,0);
        mount.setHealth(66);
        expect(level.addFreshEntity(mount),"mount spawn");
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SADDLE));
        p.interactOn(mount,InteractionHand.MAIN_HAND);
        p.interactOn(mount,InteractionHand.MAIN_HAND);
        expect(mount.pilot(p),"pilot");
        var v=PlayerState.vitals(p);
        v.putFloat("hp_left_leg",0);
        v.putFloat("water",11);
        v.putFloat("stamina",45);
        v.putFloat("temperature",39);
        v.putInt("thirst",400);
        var boss=DelveBoss.create(level,4);
        boss.setHome(center);
        var spawn=center.south(3).getBottomCenter();
        boss.moveTo(spawn.x,spawn.y,spawn.z,180,0);
        boss.setHealth(boss.getMaxHealth()*.4f);
        boss.setTarget(p);
        expect(level.addFreshEntity(boss),"boss spawn");
        for(var type:new EntityType<?>[]{EntityType.WITHER,EntityType.ENDER_DRAGON}) {
            var bar=new ServerBossEvent(type.getDescription(),BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.PROGRESS);
            bar.setProgress(type==EntityType.WITHER?.6f:.82f);
            bar.addPlayer(p);
        }
        return true;
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null || capture.isDone()) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var row=HudLayout.lastVitalRow();
            expect(row!=null && row.baseline()<=171 && BattleHud.secondPhase(),"mount reserve or phase "+row);
            var boxes=new ArrayList<Box>();
            var boss=HudLayout.lastBossRegion();
            expect(boss.w()>0 && boss.y()==HudLayout.lastBossTop() && boss.y()+boss.h()==HudLayout.lastBossBottom(),
                    "boss overlay region "+boss);
            boxes.add(boss);
            boxes.addAll(HudLayout.lastVanillaEffects());
            boxes.addAll(HudLayout.lastEffects());
            // The mount, jump bar and hotbar remain at the bottom. Player vitals are in the island.
            boxes.add(new Box(66,row.y(),188,240-row.y()));
            for(var slot:Slot.values()) if (HudLayout.wasDrawn(slot)) boxes.add(HudLayout.lastBox(slot));
            for(var slot:new Slot[]{Slot.ISLAND,Slot.SEASON,Slot.COMBAT}) expect(HudLayout.wasDrawn(slot),"hidden "+slot);
            for(var slot:new Slot[]{Slot.BODY,Slot.TEMP,Slot.SOUL})
                expect(!HudLayout.wasDrawn(slot) && HudLayout.lastBox(slot).w()==0 && HudLayout.lastBox(slot).h()==0,
                        "legacy HUD reservation "+slot);
            for (var box:boxes) expect(box.x()>=0 && box.y()>=0 && box.w()>0 && box.h()>0
                    && box.x()+box.w()<=320 && box.y()+box.h()<=240,"ride offscreen "+box);
            for(int i=0;i<boxes.size();i++) for(int j=0;j<i;j++) {
                var a=boxes.get(i);
                var b=boxes.get(j);
                expect(a.x()+a.w()<=b.x() || b.x()+b.w()<=a.x() || a.y()+a.h()<=b.y() || b.y()+b.h()<=a.y(),
                        "ride collision "+a+" / "+b+" all="+boxes);
            }
            expect(image.getWidth()==640 && image.getHeight()==480,"ride image dimensions");
            var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
            var name=mc.getLanguageManager().getSelected().startsWith("zh")?"ride46_zh.png":"ride46_en.png";
            image.writeToFile(dir.resolve(name));
            System.out.println("TAS_RIDE46 "+name+" "+boxes);
            capture.complete(null);
        } catch (Exception | AssertionError failure) {
            capture.completeExceptionally(failure);
        }
    }
}
