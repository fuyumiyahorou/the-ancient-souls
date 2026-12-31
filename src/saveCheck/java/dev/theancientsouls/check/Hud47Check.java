package dev.theancientsouls.check;

import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.HudWarnings;
import dev.theancientsouls.clienthud.ClientKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import dev.theancientsouls.clienthud.HudLayout.Box;
import dev.theancientsouls.clienthud.HudLayout.Slot;
import dev.theancientsouls.clientmap.CompassMarkers;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.core.StateSync;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.component.CustomData;
import java.util.List;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Isolated hud47 world only. Samples the submitted HUD on top of live vanilla bars. */
public final class Hud47Check {
    private Hud47Check() {}
    private static int step,wait,age,pin,px,pz;
    private static CompletableFuture<?> work;
    private static CompletableFuture<Void> photo;
    private static String shot;
    private static Box smallIsland;
    private static final ArrayList<ServerBossEvent> bars=new ArrayList<>();

    public static boolean tick(Minecraft mc) {
        if (mc.getOverlay()!=null || (mc.screen!=null && step<20) || mc.player.tickCount<15) return false;
        expect(++age<1100,"hud47 timeout step="+step+" status="+HudLayout.lastEffects()+" boss="+HudLayout.lastBossBottom());
        if (work!=null) {
            if (!work.isDone()) return false;
            work.join();
            work=null;
        }
        if (photo!=null) {
            if (!photo.isDone()) return false;
            photo.join();
            photo=null;
        }
        mc.getToasts().clear();
        if (!(mc.screen instanceof ChatScreen)) mc.gui.getChat().clearMessages(false);
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        wait++;
        switch(step) {
            case 0 -> {
                expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign world");
                HeartbeatCheck.verify();
                NeoForge.EVENT_BUS.addListener(Hud47Check::frame);
                mc.options.hideGui=false;
                mc.options.guiScale().set(2);
                mc.getWindow().setWindowed(640,480);
                mc.resizeDisplay();
                work=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
            }
            case 1 -> {
                if(wait<10 || mc.getWindow().getGuiScaledWidth()!=320 || !MapSurvey.ready()
                        || !HudLayout.wasDrawn(Slot.TARGET) || HudLayout.lastEffects().size()<3) return false;
                px=mc.player.getBlockX()+4;
                pz=mc.player.getBlockZ();
                if(!MapSurvey.explored(px,pz)) return false;
                expect(MapSurvey.savePin(0,px,pz,3,"hud47"),"write HUD pin");
                pin=MapSurvey.pins().stream().filter(p->p.name().equals("hud47")).findFirst().orElseThrow().id();
                expect(CompassMarkers.nearby(mc.player,5).stream().anyMatch(m->m.x()==px && m.z()==pz && m.icon().equals("home"))
                        && CompassMarkers.nearby(mc.player,3).stream().noneMatch(m->m.x()==px && m.z()==pz),"map radius");
            }
            case 2 -> {
                if(wait<4) return false;
                snap("ordinary");
            }
            case 3 -> {
                work=server.submit(()->boss(server.getPlayerList().getPlayer(id)));
            }
            case 4 -> {
                if(wait<8 || HudLayout.lastBossRegion().h()<3*19 || HudLayout.wasDrawn(Slot.TARGET)
                        || EquipmentTemplate.forStack(mc.player.getOffhandItem())!=EquipmentTemplate.SHIELD) return false;
                mc.options.keyUse.setDown(true);
                var started=mc.gameMode.useItem(mc.player,InteractionHand.OFF_HAND);
                expect(started.consumesAction(),"kite shield use "+started);
            }
            case 5 -> {
                expect(wait<90,"kite shield did not block using="+mc.player.isUsingItem()+" blocking="+mc.player.isBlocking()
                        +" item="+mc.player.getOffhandItem()+" effects="+HudLayout.lastEffects());
                if(wait<8 || !mc.player.isBlocking() || HudLayout.lastEffects().size()<4) return false;
                snap("guard_boss");
            }
            case 6 -> {
                // All are delivered by the normal server -> client overlay packet route.
                work=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    p.displayClientMessage(danger(),true);
                    p.displayClientMessage(hunter("footsteps",41),true);
                    p.displayClientMessage(hunter("clear",42),true);
                    p.displayClientMessage(Component.literal("Vanilla action bar"),true);
                });
            }
            case 7 -> {
                expect(wait<55,"imminent warning never rendered");
                if(wait<5 || HudWarnings.dangerLevel()!=3) return false;
                snap("guard_alarm");
            }
            case 8 -> {
                mc.options.keyUse.setDown(false);
                mc.gameMode.releaseUsingItem(mc.player);
                expect(MapSurvey.removePin(pin),"delete pin");
                work=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    for(var bar:bars) bar.removePlayer(p);
                    p.removeAllEffects();
                    p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
                    var data=PlayerState.vitals(p);
                    data.remove("thirst");
                    data.remove("parasites");
                    data.putLong("pain_relief",p.level().getGameTime()+5);
                    p.teleportTo(p.serverLevel(),p.getX(),p.getY(),p.getZ(),0,10);
                    StateSync.send(p);
                });
                mc.getWindow().setWindowed(960,540);
                mc.resizeDisplay();
            }
            case 9 -> {
                if(wait<64 || mc.getWindow().getGuiScaledWidth()!=480 || !HudLayout.wasDrawn(Slot.TARGET)
                        || !HudLayout.lastEffects().isEmpty()) return false;
                expect(HudWarnings.dangerLevel()==0,"warning outlived action bar timeout");
                expect(CompassMarkers.nearby(mc.player,5).stream().noneMatch(m->m.x()==px && m.z()==pz && m.icon().equals("home")),"stale pin");
                snap("wide");
            }
            case 10 -> {
                mc.options.mainHand().set(net.minecraft.world.entity.HumanoidArm.LEFT);
                mc.getWindow().setWindowed(960,720);
                mc.resizeDisplay();
                work=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    p.setMainArm(net.minecraft.world.entity.HumanoidArm.LEFT);
                    p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(net.minecraft.world.item.Items.TORCH));
                    PlayerState.setSouls(p,Integer.MAX_VALUE);
                    StateSync.send(p);
                });
            }
            case 11 -> {
                if (mc.getWindow().getHeight()>=720 && mc.options.guiScale().get()!=3) {
                    mc.options.guiScale().set(3);
                    mc.resizeDisplay();
                    return false;
                }
                if (wait==12) System.out.println("TAS_HUD47_LEFT arm="+mc.player.getMainArm()+" width="+mc.getWindow().getGuiScaledWidth()+" souls="+PlayerState.souls(mc.player));
                if(wait<10 || mc.getWindow().getGuiScaledWidth()!=320
                        || mc.player.getMainArm()!=net.minecraft.world.entity.HumanoidArm.LEFT
                        || PlayerState.souls(mc.player)!=Integer.MAX_VALUE) return false;
                snap("left_max");
            }
            case 12 -> {
                if (wait<60) return false; // outside the previous hunter's 6s quiet period
                checkBindingConflict();
                work=server.submit(()->server.getPlayerList().getPlayer(id).displayClientMessage(hunter("footsteps",41),true));
            }
            case 13 -> {
                expect(wait<35,"no peripheral warning");
                if(wait<4 || HudWarnings.dangerLevel()!=2) return false;
                snap("steps");
            }
            case 14 -> {
                if(wait<19) return false;
                work=server.submit(()->server.getPlayerList().getPlayer(id).displayClientMessage(hunter("footsteps",41),true));
            }
            case 15 -> {
                if(wait<23) return false;
                expect(HudWarnings.dangerLevel()==0,"duplicate footsteps extended original deadline");
                work=server.submit(()->server.getPlayerList().getPlayer(id).displayClientMessage(danger(),true));
            }
            case 16 -> {
                expect(wait<30,"urgent escalation was throttled");
                if(wait<4 || HudWarnings.dangerLevel()!=3) return false;
                work=server.submit(()->server.getPlayerList().getPlayer(id).displayClientMessage(hunter("clear",41),true));
            }
            case 17 -> {
                if(wait<6) return false;
                expect(HudWarnings.dangerLevel()==0,"hunter signal outlived its source");
                mc.options.mainHand().set(net.minecraft.world.entity.HumanoidArm.RIGHT);
                work=server.submit(()->server.getPlayerList().getPlayer(id).displayClientMessage(
                        Component.translatable("night.the_ancient_souls.warning"),true));
            }
            case 18 -> {
                expect(wait<35,"no low danger pulse");
                if(wait<3 || HudWarnings.dangerLevel()!=1) return false;
                snap("low_pulse");
            }
            case 19 -> {
                if(wait<45) return false;
                expect(HudWarnings.dangerLevel()==0,"low pulse never expired");
                for(int i=0;i<16;i++) mc.gui.getChat().addMessage(Component.literal("HUD 47 / chat / "+i));
                mc.setScreen(new ChatScreen(""));
            }
            case 20 -> {
                if(wait<4) return false;
                expect(mc.screen instanceof ChatScreen,"chat focus");
                snap("chat");
            }
            case 21 -> {
                mc.setScreen(null);
                work=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    expect(p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,1200,3)),"absorption IV");
                    p.setAbsorptionAmount(16);
                    StateSync.send(p);
                });
            }
            case 22 -> {
                if(wait<6 || mc.player.getAbsorptionAmount()!=16) return false;
                snap("absorb_full");
            }
            case 23 -> work=server.submit(()->{
                var p=server.getPlayerList().getPlayer(id);
                PlayerState.vitals(p).putFloat("hp_chest",3);
                p.setAbsorptionAmount(8);
                StateSync.send(p);
            });
            case 24 -> {
                if(wait<6 || mc.player.getAbsorptionAmount()!=8 || Trauma.hp(mc.player,1)!=3) return false;
                snap("absorb_hurt");
            }
            case 25 -> work=server.submit(()->{
                var p=server.getPlayerList().getPlayer(id);
                var effect=p.getEffect(MobEffects.ABSORPTION);
                expect(effect!=null && effect.getDuration()>200 && p.getAbsorptionAmount()==8,
                        "positive absorption must be spent before the timer expires");
                p.setAbsorptionAmount(0);
                StateSync.send(p);
            });
            case 26 -> {
                if(wait<6 || mc.player.getAbsorptionAmount()!=0) return false;
                // AbsorptionMobEffect.applyEffectTick drops the effect on the server at zero.
                if(mc.player.hasEffect(MobEffects.ABSORPTION)) return false;
                snap("absorb_spent");
            }
            case 27 -> {
                work=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    p.removeEffect(MobEffects.ABSORPTION);
                    armor(p);
                });
            }
            case 28 -> {
                if(wait<6 || Trauma.max(mc.player,5)<1000 || mc.player.getAbsorptionAmount()<1 ||
                        mc.player.getInventory().armor.stream().anyMatch(ItemStack::isEmpty)) return false;
                snap("armored");
            }
            case 29 -> work=server.submit(()->immerse(server.getPlayerList().getPlayer(id),true));
            case 30 -> {
                expect(wait<40,"no submerged state air="+mc.player.getAirSupply());
                if(wait<4 || !mc.player.isUnderWater() || mc.player.getAirSupply()>60) return false;
                snap("low_air");
            }
            case 31 -> work=server.submit(()->immerse(server.getPlayerList().getPlayer(id),false));
            case 32 -> {
                if(wait<8 || mc.player.getAirSupply()<mc.player.getMaxAirSupply()) return false;
                snap("air_restored");
            }
            case 33 -> KeyMapping.click(ClientKeys.STATUS.getKey());
            case 34 -> {
                expect(wait<40,"status key");
                if(wait<3 || mc.screen==null) return false;
                expect(mc.screen.getClass().getSimpleName().equals("StatusScreen"),"status screen");
                snap("status");
            }
            case 35 -> {
                String open=Component.translatable("hud.the_ancient_souls.defense.open").getString();
                var button=mc.screen.children().stream().filter(AbstractButton.class::isInstance)
                        .map(AbstractButton.class::cast).filter(b->b.getMessage().getString().equals(open))
                        .findFirst().orElseThrow(()->new AssertionError("defense button "+open));
                expect(mc.screen.mouseClicked(button.getX()+button.getWidth()/2,button.getY()+button.getHeight()/2,0),
                        "defense click");
            }
            case 36 -> {
                if(wait<3) return false;
                expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("DefenseDetailsScreen"),"defense page");
                snap("defense");
            }
            case 37 -> {
                mc.screen.keyPressed(256,0,0);
                expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("StatusScreen"),"back to H");
                mc.screen.onClose();
                work=server.submit(()->cavern(server.getPlayerList().getPlayer(id)));
            }
            case 38 -> {
                if(wait<18 || mc.player.getBlockY()<200 || mc.player.level().canSeeSky(mc.player.blockPosition())) return false;
                snap("cavern");
            }
            case 39 -> {
                mc.options.guiScale().set(2);
                mc.getWindow().setWindowed(1280,720);
                mc.resizeDisplay();
                work=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    var horse=EntityType.HORSE.create(p.serverLevel());
                    horse.setNoAi(true);
                    horse.setTamed(true);
                    horse.moveTo(p.getX(),p.getY(),p.getZ(),0,0);
                    expect(p.serverLevel().addFreshEntity(horse) && p.startRiding(horse,true),"mount horse");
                });
            }
            case 40 -> {
                if(wait<10 || mc.getWindow().getGuiScaledWidth()!=640 || !mc.player.isPassenger()) return false;
                snap("ride");
            }
            case 41 -> {
                System.out.println("TAS_HUD_ISLAND_OK fixed island, chat, air, cavern, ride, armor, actual HP, H details, pulse 0/1/2/3");
                System.out.println("TAS_HUD53_OK heartbeat, northeast source, 40t deadline, duplicate suppression, escalation, scoped clear");
                System.out.println("TAS_HUD52_OK urgent priority, unrelated clear, expiration, H/J conflict and restore");
                System.out.println("TAS_HUD47_OK ordinary, boss exclusion, 3 bars, 2 scales, pin range/turn/remove, effects, guard, expiry, left arm max souls");
                return true;
            }
        }
        wait=0;
        step++;
        return false;
    }

    private static Component danger() {
        return hunter("spotted",41);
    }
    private static Component hunter(String type,int id) {
        return Component.translatable("hunt.the_ancient_souls."+type,Component.translatable("entity.the_ancient_souls.sunmane"),
                Component.translatable("listen.the_ancient_souls.ne"),170000000+id);
    }

    private static void checkBindingConflict() {
        var prior=ClientKeys.JOURNAL.getKey();
        try {
            ClientKeys.JOURNAL.setKey(ClientKeys.STATUS.getKey());
            KeyMapping.resetMapping();
            KeyMapping.click(ClientKeys.STATUS.getKey());
            expect(!ClientKeys.consume(ClientKeys.JOURNAL) && ClientKeys.consume(ClientKeys.STATUS)
                    && !ClientKeys.consume(ClientKeys.STATUS),"remapped H/J must have exactly one winner");
        } finally {
            ClientKeys.JOURNAL.setKey(prior);
            KeyMapping.resetMapping();
        }
        KeyMapping.click(prior);
        expect(ClientKeys.consume(ClientKeys.JOURNAL) && !ClientKeys.consume(ClientKeys.STATUS),"J after restore");
    }

    private static void prepare(ServerPlayer p) {
        var level=p.serverLevel();
        p.setGameMode(GameType.SURVIVAL);
        level.setDayTime(6000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
        level.setWeatherParameters(6000,0,false,false);
        var center=p.chunkPosition().getBlockAt(8,192,8);
        for(int x=-6;x<=6;x++) for(int z=-6;z<=6;z++)
            level.setBlockAndUpdate(center.offset(x,-1,z),Blocks.STONE_BRICKS.defaultBlockState());
        var at=center.getBottomCenter();
        p.teleportTo(level,at.x,at.y,at.z,0,10);
        p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
        p.giveExperienceLevels(38);
        PlayerState.setSouls(p,12345);
        var v=PlayerState.vitals(p);
        v.putInt("thirst",30);
        v.putInt("parasites",60);
        v.putFloat("stamina",49);
        v.putFloat("water",12);
        v.putLong("pain_relief",level.getGameTime()+400);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,600));
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,600));
        StateSync.send(p);
        var cow=EntityType.COW.create(level);
        cow.setNoAi(true);
        cow.moveTo(at.x,at.y,at.z+5,180,0);
        cow.setHealth(cow.getMaxHealth()*.6f);
        expect(level.addFreshEntity(cow),"cow");
    }

    private static void armor(ServerPlayer p) {
        PlayerState.setSkill(p,"defense",32);
        for(var type:List.of(EquipmentTemplate.HEAVY_HELMET,EquipmentTemplate.HEAVY_CHESTPLATE,
                EquipmentTemplate.HEAVY_LEGGINGS,EquipmentTemplate.HEAVY_BOOTS)) {
            var core=type.options(0).stream().filter(c->PartGrades.key(c).equals("royal")).findFirst().orElseThrow().copy();
            CustomData.update(DataComponents.CUSTOM_DATA,core,data->{
                var growth=new CompoundTag();
                growth.putInt("specialty",3);
                data.put("the_ancient_souls:honing",growth);
            });
            var piece=type.assemble(List.of(core,Materials.HARD_HORN.toStack(),Materials.AETHER_CRYSTAL.toStack()));
            expect(piece.getItem() instanceof ArmorItem,"assemble "+type);
            p.setItemSlot(((ArmorItem)piece.getItem()).getEquipmentSlot(),piece);
        }
        Potential.permanent(p,0); // initialize the isolated player's growth ledger
        PlayerState.permanent(p).getCompound("potential").putIntArray("parts",new int[]{0,0,0,0,0,1100});
        var data=PlayerState.vitals(p);
        data.putFloat("hp_head",2);
        data.putFloat("hp_chest",3);
        data.putFloat("hp_left_arm",0);
        data.putFloat("hp_right_leg",1031);
        data.putFloat("stamina",7);
        data.putFloat("water",3);
        data.putFloat("temperature",34);
        p.getFoodData().setFoodLevel(4);
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,1200,1));
        p.setAbsorptionAmount(8);
        Trauma.reconcile(p);
        StateSync.send(p);
    }

    private static void immerse(ServerPlayer p,boolean flooded) {
        var level=p.serverLevel();
        var feet=p.blockPosition();
        if(flooded) {
            for(var side:net.minecraft.core.Direction.Plane.HORIZONTAL)
                for(int y=0;y<=1;y++) level.setBlockAndUpdate(feet.relative(side).above(y),Blocks.GLASS.defaultBlockState());
            level.setBlockAndUpdate(feet.above(2),Blocks.STONE.defaultBlockState());
        }
        for(int y=0;y<=1;y++) level.setBlockAndUpdate(feet.above(y),(flooded?Blocks.WATER:Blocks.AIR).defaultBlockState());
        if(flooded) p.setAirSupply(45);
    }

    // A separate, dim stone room in the same loaded chunk. No changes to the resource pack or gamma.
    private static void cavern(ServerPlayer p) {
        var level=p.serverLevel();
        var origin=p.chunkPosition().getBlockAt(8,202,8);
        for(int x=-5;x<=5;x++) for(int y=-1;y<=5;y++) for(int z=-5;z<=5;z++) {
            if(Math.abs(x)<5 && Math.abs(z)<5 && y!=-1 && y!=5) continue;
            var rock=(x+2*y+3*z)%7==0?Blocks.DEEPSLATE_IRON_ORE:Blocks.DEEPSLATE;
            level.setBlockAndUpdate(origin.offset(x,y,z),rock.defaultBlockState());
        }
        level.setBlockAndUpdate(origin.offset(3,0,4),Blocks.SOUL_LANTERN.defaultBlockState());
        var at=origin.getBottomCenter();
        p.teleportTo(level,at.x,at.y,at.z,0,7);
    }

    private static void boss(ServerPlayer p) {
        var level=p.serverLevel();
        var boss=EntityType.WITHER.create(level);
        boss.setNoAi(true);
        boss.moveTo(p.getX()+5,p.getY(),p.getZ(),90,0);
        expect(level.addFreshEntity(boss),"wither");
        p.teleportTo(level,p.getX(),p.getY(),p.getZ(),-90,0);
        var kite=EquipmentTemplate.SHIELD;
        var parts=new ArrayList<ItemStack>();
        for(int i=0;i<kite.size();i++) parts.add(kite.options(i).getFirst().copy());
        var shield=kite.assemble(parts);
        expect(!shield.isEmpty() && EquipmentTemplate.forStack(shield)==kite,"assemble kite shield");
        p.setItemInHand(InteractionHand.OFF_HAND,shield);
        PlayerState.vitals(p).putFloat("stamina",42);
        StateSync.send(p);
        for(var type:new EntityType<?>[]{EntityType.WARDEN,EntityType.ENDER_DRAGON}) {
            var bar=new ServerBossEvent(type.getDescription(),BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.PROGRESS);
            bar.setProgress(.68f);
            bar.addPlayer(p);
            bars.add(bar);
        }
    }

    private static void snap(String name) {
        shot=name;
        photo=new CompletableFuture<>();
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (photo==null || photo.isDone()) return;
        var mc=Minecraft.getInstance();
        if(mc.getOverlay()!=null) return;
        try {
            if (!shot.equals("status") && !shot.equals("defense")) {
                int level=switch (shot) {
                    case "guard_alarm" -> 3;
                    case "steps" -> 2;
                    case "low_pulse" -> 1;
                    default -> 0;
                };
                int offset=HudWarnings.heartOffset(.5f);
                expect(HudWarnings.dangerLevel()==level && Math.abs(offset)<=level,"danger "+shot+" "+offset);
                if(Math.abs(offset)<Math.min(level,2)) return;
                System.out.println("TAS_HUD47_PULSE "+shot+" level="+level+" offset="+offset);
            }
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                if(!shot.equals("status") && !shot.equals("defense")) checkIsland(mc,image);
                var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
                String file="hud47_"+mc.getLanguageManager().getSelected()+"_"+shot+".png";
                image.writeToFile(dir.resolve(file));
                System.out.println("TAS_HUD47 "+file);
                photo.complete(null);
            }
        } catch (Exception | AssertionError error) { photo.completeExceptionally(error); }
    }

    private static void checkIsland(Minecraft mc,com.mojang.blaze3d.platform.NativeImage image) throws ReflectiveOperationException {
        var banner=HudLayout.lastBox(Slot.SEASON);
        int w=mc.getWindow().getGuiScaledWidth(),h=mc.getWindow().getGuiScaledHeight();
        var island=HudLayout.lastBox(Slot.ISLAND);
        expect(HudLayout.wasDrawn(Slot.ISLAND) && island.equals(HudLayout.defaults(Slot.ISLAND,w,h))
                && island.w()==225 && island.h()==65,"island "+island+" in "+shot);
        if(w==320) {
            if(smallIsland==null) smallIsland=island;
            expect(island.equals(smallIsland),"island jumped in "+shot);
        }
        for(var removed:List.of(Slot.TEMP,Slot.SOUL,Slot.BODY))
            expect(!HudLayout.wasDrawn(removed),"duplicate "+removed);
        var boxes=new ArrayList<Box>();
        if (HudLayout.lastBossBottom()>0) {
            var boss=HudLayout.lastBossRegion();
            expect(banner.y()==2 && banner.y()+banner.h()<=boss.y(),"compass priority "+banner+" boss="+boss);
            boxes.add(boss);
        }
        boxes.addAll(HudLayout.lastEffects());
        boxes.addAll(HudLayout.lastVanillaEffects());
        if(shot.equals("ordinary") || shot.startsWith("guard_"))
            expect(HudLayout.lastVanillaEffects().size()>=2,"potion effects");
        if(shot.equals("chat")) {
            int top=HudLayout.lastVitalRow().chatTop();
            expect(top>=island.y()+island.h() && top<h,"chat top "+top);
        }
        for(var slot:HudLayout.slots()) if(HudLayout.wasDrawn(slot)) boxes.add(HudLayout.lastBox(slot));
        for(int i=0;i<boxes.size();i++) {
            var a=boxes.get(i);
            expect(a.x()>=0 && a.y()>=0 && a.x()+a.w()<=w && a.y()+a.h()<=h,"outside "+a);
            for(int j=0;j<i;j++) {
                var b=boxes.get(j);
                expect(a.x()+a.w()<=b.x() || b.x()+b.w()<=a.x() || a.y()+a.h()<=b.y() || b.y()+b.h()<=a.y(),
                        "hud overlap "+a+" / "+b+" in "+shot);
            }
        }
        if(shot.equals("ordinary") || shot.startsWith("guard_") || shot.equals("wide") || shot.equals("left_max") || shot.equals("steps"))
            expect(HudLayout.wasDrawn(Slot.TARGET)!=shot.startsWith("guard_"),"target state");
        if (shot.equals("ordinary") || shot.equals("guard_boss")) {
            int marker=HudLayout.lastMarkerX(px,pz);
            int center=banner.x()+banner.w()/2;
            expect(marker>=0 && (shot.equals("ordinary")?marker<center-10:Math.abs(marker-center)<=1),"marker "+marker+" center="+center);
        }
        if(HudLayout.wasDrawn(Slot.TARGET)) {
            var target=HudLayout.lastBox(Slot.TARGET);
            expect(target.y()>=banner.y()+banner.h(),"target position "+target);
        }
        var sample=readouts(mc.player);
        int scale=image.getWidth()/w;
        // Reference widths below are precomputed from the fixture, not taken from the renderer.
        switch(shot) {
            case "ordinary" -> lifeBar(image,scale,island,sample,48,48,0,170,0);
            case "absorb_full" -> lifeBar(image,scale,island,sample,48,48,16,128,42);
            case "absorb_hurt" -> lifeBar(image,scale,island,sample,39,48,8,118,25);
            case "absorb_spent" -> lifeBar(image,scale,island,sample,39,48,0,138,0);
            case "armored" -> lifeBar(image,scale,island,sample,1050,1148,8,154,2);
        }
        // All four short meters are sampled from the actual frame, including depleted states.
        resourceBar(image,scale,island,53,27,ENERGY,dev.theancientsouls.combat.Combat.stamina(mc.player),100);
        resourceBar(image,scale,island,115,27,FOOD,mc.player.getFoodData().getFoodLevel(),20);
        resourceBar(image,scale,island,177,27,WATER,dev.theancientsouls.survival.Survival.water(mc.player),20);
        int air=100*mc.player.getAirSupply()/mc.player.getMaxAirSupply();
        resourceBar(image,scale,island,177,41,AIR,air,100);
        System.out.println("TAS_HUD47_BOXES "+shot+" "+boxes);
    }

    // The five palette entries are the highlights, body and shadows from the art specification.
    private static final int EDGE=0x100d0b;
    private static final int[] HEALTH={0xff8172,0xf44332,0xd71922,0xa60b18,0x740915};
    private static final int[] GOLD={0xfff48a,0xffdc37,0xffbf12,0xe78a08,0xa14d05};
    private static final int[] EMPTY={0x171316,0x211e21,0x302d30,0x49413c,0x655c53};
    private static final int[] ENERGY={0x9af550,0x5cde30,0x35bf28,0x218620,0x145417};
    private static final int[] FOOD={0xffb462,0xee7f2c,0xc4521b,0x913214,0x5b2015};
    private static final int[] WATER={0x84cfff,0x438ff9,0x2364d8,0x1745a8,0x132665};
    private static final int[] AIR={0x8af7ef,0x39e5e2,0x12c7d6,0x077eaa,0x064b6b};
    private static java.util.BitSet previousDigits;

    private static void lifeBar(com.mojang.blaze3d.platform.NativeImage image,int scale,Box island,Life actual,
                                int hp,int max,int absorption,int red,int gold) {
        expect(actual.equals(new Life(hp,max,absorption)),"life fixture "+shot+" "+actual);
        String ratio=hp+"/"+max;
        var digits=checkBar(image,scale,island,53,13,HEALTH,red,gold,ratio,false);
        if(shot.equals("absorb_full") || shot.equals("absorb_spent"))
            expect(digits.equals(previousDigits),"absorption changed the real HP label "+ratio);
        previousDigits=digits;
        System.out.println("TAS_HUD47_LIFE "+shot+" "+ratio+" +"+absorption+" red="+red+" gold="+gold
                +" unfilled="+(170-red-gold));
    }

    private static void resourceBar(com.mojang.blaze3d.platform.NativeImage image,int scale,Box island,
                                    int x,int y,int[] ink,double value,int capacity) {
        int units=(int)Math.round(46*value/capacity);
        if(value>0 && value<capacity) units=Math.clamp(units,1,45);
        long tenths=Math.round(10*value);
        String amount=tenths%10==0?Long.toString(tenths/10):tenths/10+"."+tenths%10;
        if(value>0 && value<1) amount="<1";
        else if(value<capacity && tenths==10L*capacity) amount="<"+capacity;
        String label=ink==AIR?amount+"%":amount+"/"+capacity;
        checkBar(image,scale,island,x,y,ink,units,0,label,ink==AIR && value<=20);
    }

    // Every column has the same horizontal bevel, including former tick and highlight positions.
    private static final int[] SHADES={0,1,2,2,2,2,2,3,4};

    private static java.util.BitSet checkBar(com.mojang.blaze3d.platform.NativeImage image,int scale,Box island,
                                             int ox,int oy,int[] ink,int fill,int gold,String label,boolean lowAir) {
        boolean life=ink==HEALTH;
        int w=life?172:48;
        int width=Math.min(Minecraft.getInstance().font.width(label),w-(lowAir?16:4)),left=(w-width)/2;
        var digits=new java.util.BitSet(11*w);
        var outline=new java.util.BitSet(11*w);
        int corners=0,warning=0;
        for(int x=0;x<w;x++) {
            int[] palette=x<=fill?ink:x<=fill+gold?GOLD:EMPTY;
            for(int y=0;y<11;y++) {
                int rgba=image.getPixelRGBA((island.x()+ox+x)*scale+scale/2,(island.y()+oy+y)*scale+scale/2);
                int pixel=Integer.reverseBytes(rgba)>>>8;
                boolean side=x==0 || x==w-1, cap=y==0 || y==10;
                if(side && cap) {
                    if(!matches(pixel,EDGE)) corners++;
                    continue;
                }
                int color=side || cap ? EDGE : palette[SHADES[y-1]];
                if(matches(pixel,color)) continue;
                if(!side && !cap) {
                    if(x>=left-1 && x<=left+width && matches(pixel,EDGE)) {
                        outline.set(y*w+x);
                        continue;
                    }
                    if(x>=left && x<left+width && y>=2 && y<=8 &&
                            (matches(pixel,0xffffff) || !life && (matches(pixel,0xffe2ac) || matches(pixel,0xffaa61)))) {
                        digits.set(y*w+x);
                        continue;
                    }
                    if(lowAir && x>=40 && x<=46) {
                        if(matches(pixel,0xff975b)) { warning++; continue; }
                        if(matches(pixel,0x111321)) continue;
                    }
                }
                throw new AssertionError(shot+" bar "+ox+","+oy+" "+label+" at "+x+","+y
                        +" expected "+Integer.toHexString(color)+" got "+Integer.toHexString(pixel));
            }
        }
        expect(corners>0 && digits.cardinality()>=width && outline.cardinality()>=width,
                shot+" corners, label or outline "+label+" "+corners+"/"+digits.cardinality()+"/"+outline.cardinality());
        if(lowAir) expect(warning>0,"missing low oxygen !");
        if(life) {
            // Exactly one outline around the glyphs. No independent symbols, repeated numbers or side labels.
            var contour=new java.util.BitSet();
            for(int i=digits.nextSetBit(0);i>=0;i=digits.nextSetBit(i+1)) {
                contour.set(i-1); contour.set(i+1); contour.set(i-w); contour.set(i+w);
            }
            contour.andNot(digits);
            expect(outline.equals(contour),"heart label outline "+shot+" "+label);
        }
        return digits;
    }

    private static boolean matches(int rgb,int expected) {
        return Math.abs((rgb>>16)-(expected>>16))<=4 && Math.abs((rgb>>8&255)-(expected>>8&255))<=4
                && Math.abs((rgb&255)-(expected&255))<=4;
    }

    // Test the internal renderer sample without exporting a client API solely for the harness.
    private static double value(Object snapshot,String name) throws ReflectiveOperationException {
        var method=snapshot.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return ((Number)method.invoke(snapshot)).doubleValue();
    }

    private record Life(double hp,double max,float absorption) {}

    private static Life readouts(Player p) throws ReflectiveOperationException {
        var read=Class.forName("dev.theancientsouls.clienthud.VitalSnapshot").getDeclaredMethod("read",Player.class);
        read.setAccessible(true);
        var v=read.invoke(null,p);
        double hp=0,max=0;
        for(int i=0;i<Trauma.count();i++) {
            max+=Trauma.max(p,i);
            hp+=Math.clamp(Trauma.hp(p,i),0f,Trauma.max(p,i));
        }
        expect(value(v,"health")==hp && value(v,"maximum")==max && value(v,"absorption")==p.getAbsorptionAmount(),
                "actual parts "+hp+"/"+max);
        int air=Math.clamp(100L*p.getAirSupply()/p.getMaxAirSupply(),0,100);
        expect(value(v,"oxygen")==air && (shot.equals("low_air") ? air>0 && air<20 : air==100),"oxygen "+air);
        expect(value(v,"food")==p.getFoodData().getFoodLevel()
                && value(v,"water")==dev.theancientsouls.survival.Survival.water(p)
                && value(v,"stamina")==dev.theancientsouls.combat.Combat.stamina(p)
                && value(v,"souls")==PlayerState.souls(p),"survival counters");
        var data=PlayerState.vitals(p);
        expect(value(v,"temperature")== (data.contains("temperature") ? data.getFloat("temperature") : 37f),"temperature");
        double armor=value(v,"armor"),tough=value(v,"toughness");
        boolean equipped=shot.equals("armored") || shot.equals("low_air") || shot.equals("air_restored")
                || shot.equals("cavern") || shot.equals("ride");
        expect(armor==(equipped?41:0) && tough==(equipped?28:0),"armor "+armor+"/"+tough+" in "+shot);
        if (shot.equals("armored"))
            expect(hp>1000 && max>hp && Trauma.hp(p,2)==0 && p.getAbsorptionAmount()>0
                    && value(v,"water")<5 && value(v,"food")<5,"injury and low supply fixture");
        System.out.println("TAS_HUD47_SAMPLE "+shot+" hp="+hp+"/"+max+" armor="+armor+"/"+tough
                +" oxygen="+air+" souls="+value(v,"souls")+" food="+value(v,"food")+" water="+value(v,"water")
                +" stamina="+value(v,"stamina")+" temp="+value(v,"temperature")+" absorption="+value(v,"absorption"));
        return new Life(hp,max,p.getAbsorptionAmount());
    }
}
