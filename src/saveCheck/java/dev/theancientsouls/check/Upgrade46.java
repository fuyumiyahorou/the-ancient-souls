package dev.theancientsouls.check;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.clientmap.ParchmentScreen;
import java.nio.file.Files;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.remains.MemorialPage;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Run three separate JVMs. The first uses the unmodified 0.45.1 jar. Nothing in this
 * outer class links against 0.46-only types. Only the actual game writes gates and graves. */
final class Upgrade46 {
    private static final String KEY="tas_save_check:upgrade46";
    private static final boolean OLD="0.45.1".equals(System.getProperty("tas.expectedRelease"));
    private static final boolean AUDIT=Boolean.getBoolean("tas.fieldAudit");
    private static final long BOOK1=Long.MIN_VALUE|((1L<<42)-1);
    private static final long BOOK2=(1L<<47)|0xffffL;
    private static final String CAMP="Camp 451", WEST="City A", EAST="City B";
    private static CompletableFuture<Void> work;
    private static int stage, age;
    private static AbyssFixture.City a,b;
    private static BlockPos camp,grave;
    private static UUID world;
    private static int rgb,height;
    private static boolean checked;
    private static void next(int n) {
        System.out.println("TAS_UPGRADE46 step="+stage+" to="+n+" ticks="+age);
        stage=n;
        age=0;
    }

    static boolean tick(Minecraft mc,boolean reopen) {
        if (work!=null) {
            if (!work.isDone()) return false;
            work.join();
            work=null;
        }
        if (stage==99) return true;
        expect(++age<2400,"upgrade timeout "+stage+" "+mc.player.blockPosition()+" "+mc.screen);
        if (!OLD && !checked) {
            expect("0.46.0".equals(System.getProperty("tas.expectedRelease")) && reopen,"expected upgraded save");
            // The original surface pixel must be fetched from the disk cache.
            MapSurvey.samplingForTest(false);
            checked=true;
        }
        if (!mc.player.isAlive() || mc.player.tickCount<14) return false;
        if (mc.screen!=null && !(mc.screen instanceof ParchmentScreen && (stage==15 || stage==25))) return false;
        if (stage==4 || stage==14 || stage==24) {
            if (mc.level.dimension()!=AbyssGates.ABYSS || !MapSurvey.ready()) return false;
            var site=stage==24?b:a;
            if (mc.player.blockPosition().distSqr(site.entry())>16) return false;
            if (age<15) return false;
            var pins=MapSurvey.pins();
            if (stage==4 || stage==24 && !AUDIT) {
                expect(pins.isEmpty(),"cross-city pin at first visit "+pins);
                var at=site.entry().east(6);
                expect(MapSurvey.savePin(0,at.getX(),at.getZ(),3,stage==4?WEST:EAST),"dark pin refused");
            }
            var expected=stage==24?EAST:WEST;
            var all=MapSurvey.pins();
            expect(all.size()==1 && all.getFirst().name().equals(expected) &&
                    all.getFirst().x()==site.entry().getX()+6 && all.getFirst().z()==site.entry().getZ(),"wrong dark pin "+all);
            expect(!MapSurvey.explored(site.entry().getX(),site.entry().getZ()) &&
                    MapSurvey.stats().regions()==0 && MapSurvey.stats().textures()==0,"dark terrain loaded");
            next(stage+1);
            if (!OLD) ParchmentScreen.open(null);
            return false;
        }
        if (stage==15 || stage==25) {
            var marks=MapMarkers.visible();
            if (stage==15 && marks.isEmpty() || age<35 || !Upgraded.visited(mc.player)) return false;
            if (stage==15) {
                expect(marks.size()==1 && marks.getFirst().kind()==1 &&
                        new BlockPos(marks.getFirst().x(),marks.getFirst().y(),marks.getFirst().z()).equals(grave),
                        "A has wrong grave "+marks);
            } else expect(marks.isEmpty(),"B leaked A's grave "+marks);
            if (!Upgraded.picture(mc)) return false;
            System.out.println("TAS_UPGRADE46_DARK city="+(stage==15?"A":"B")+" pins="+MapSurvey.pins()+" markers="+marks);
            next(stage+1);
        }
        if (stage==7 || stage==11) {
            if (mc.level.dimension()!=Level.OVERWORLD || !MapSurvey.ready() || PlayerState.mapWorld(mc.player)==null) return false;
            if (stage==7) camp=mc.player.blockPosition();
            int x=camp.getX(),z=camp.getZ();
            if (!MapSurvey.explored(x,z)) return false;
            if (stage==7) {
                world=PlayerState.mapWorld(mc.player);
                rgb=MapSurvey.rgb(x,z);
                height=MapSurvey.height(x,z);
                expect(MapSurvey.savePin(0,x,z,1,CAMP),"camp pin creation");
            }
            expect(world.equals(PlayerState.mapWorld(mc.player)) && MapSurvey.rgb(x,z)==rgb && MapSurvey.height(x,z)==height
                    && MapSurvey.pins().size()==1 && CAMP.equals(MapSurvey.pins().getFirst().name())
                    && MapSurvey.pins().getFirst().x()==x && MapSurvey.pins().getFirst().z()==z,"camp identity or terrain changed");
            System.out.println("TAS_UPGRADE46_CACHE world="+world+" pos="+camp+" rgb="+rgb+" height="+height+" old="+OLD);
            next(stage+1);
        }
        if (stage==12 || stage==8 || stage==27) {
            if (age<20 || ArmorSets.inspect(mc.player).count("iron")!=2 || Potential.spent(mc.player)!=3) return false;
            verifyGear(mc.player);
            if (stage==12 && !Upgraded.personal(mc)) return false;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        var dimension=mc.level.dimension();
        work=server.submit(()->{
            var p=server.getPlayerList().getPlayer(id);
            if (p==null || !p.isAlive() || p.isChangingDimension() || p.level().dimension()!=dimension) return;
            expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign world");
            serverStep(p);
        });
        return false;
    }

    private static void verifyGear(Player p) {
        var state=PlayerState.permanent(p);
        expect(state.getLong("guide")==BOOK1 && state.getLong("guide_extra")==BOOK2,"legacy bits altered");
        expect(Potential.stage(p)==1 && Potential.permanent(p,0)==1 && Potential.permanent(p,5)==2 && Potential.spent(p)==3,
                "potential lost");
        expect(ArmorSets.inspect(p).count("iron")==2
                && EquipmentTemplate.forStack(p.getItemBySlot(EquipmentSlot.HEAD))==EquipmentTemplate.HELMET
                && EquipmentTemplate.forStack(p.getItemBySlot(EquipmentSlot.FEET))==EquipmentTemplate.HEAVY_BOOTS,
                "mixed armour lost");
    }

    private static void verifyGrave(ServerPlayer p) {
        var page=MemorialPage.read(p,0);
        expect(page.total()==1,"expected one grave "+page);
        var row=page.entries().getFirst();
        expect(row.position()!=null && row.state()==MemorialPage.State.PENDING && row.items()>0 && row.souls()==37 &&
                row.dimension().equals(AbyssGates.ABYSS.location().toString()) && a.door.anchor().equals(row.entrance())
                && (grave==null || grave.equals(row.position())),"grave v2 "+row);
        grave=row.position();
    }

    private static void serverStep(ServerPlayer p) {
        var main=p.serverLevel().getServer().overworld();
        var state=PlayerState.permanent(p);
        switch (stage) {
            case 0 -> {
                if (OLD) {
                    expect(!state.contains(KEY) && !AUDIT,"seed must be new");
                    next(1);
                } else next(10);
            }
            case 1 -> {
                if (!AbyssFixture.tick(p,false)) return;
                var h=state.getCompound("the_ancient_souls:abyss_check");
                a=AbyssFixture.restore(main,h.getLong("A"));
                b=AbyssFixture.restore(main,h.getLong("B"));
                a.origin=BlockPos.of(h.getLong("Origin"));
                next(2);
            }
            case 2,12 -> {
                if (p.getPersistentData().getLong("the_ancient_souls:abyss_arrival")>main.getGameTime()) return;
                AbyssFixture.stand(p,a);
                if (!main.isPositionEntityTicking(a.door.anchor())) return;
                if (!OLD) Upgraded.admission(p,a);
                AbyssFixture.enter(p,a);
                next(stage+1);
            }
            case 3,13 -> { if (AbyssFixture.arrived(p,a)) next(stage+1); }
            case 5 -> {
                expect(p.onGround() && p.level().dimension()==AbyssGates.ABYSS,"death location");
                p.getInventory().clearContent();
                p.getInventory().setItem(8,new ItemStack(Items.DIAMOND,7));
                PlayerState.setSouls(p,37);
                p.kill();
                expect(!p.isAlive(),"seed death");
                next(6);
            }
            case 6 -> {
                if (p.serverLevel()!=main || p.tickCount<30 || !p.onGround()) return;
                verifyGrave(p);
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,24000,4,false,false));
                PlayerState.setSkill(p,"defense",20);
                PlayerState.setPerk(p,"potential",1);
                state.putLong("guide",BOOK1);
                state.putLong("guide_extra",BOOK2);
                Potential.spent(p);
                state.getCompound("potential").putIntArray("parts",new int[]{1,0,0,0,0,2});
                p.setItemSlot(EquipmentSlot.HEAD,EquipmentTemplate.HELMET.assemble(
                        List.of(Fittings.core("iron_helmet"),new ItemStack(Items.STICK),Materials.PLANT_FIBER.toStack())));
                p.setItemSlot(EquipmentSlot.FEET,EquipmentTemplate.HEAVY_BOOTS.assemble(
                        List.of(Fittings.core("iron_boots"),new ItemStack(Items.STICK),Materials.PLANT_FIBER.toStack())));
                verifyGear(p);
                next(7);
            }
            case 8 -> {
                var mark=new CompoundTag();
                mark.putUUID("World",world);
                mark.putLong("Camp",camp.asLong());
                mark.putInt("Rgb",rgb);
                mark.putInt("Height",height);
                mark.putLong("Grave",grave.asLong());
                mark.putLong("A",a.key());
                mark.putLong("B",b.key());
                mark.putLong("Origin",a.origin.asLong());
                state.put(KEY,mark);
                expect(!state.contains("guide_phase2") && !state.contains("bestiary"),"foreign seed features");
                System.out.println("TAS_UPGRADE46_SEED_OK version=0.45.1 A="+a.key()+" B="+b.key()+" grave="+grave);
                next(99);
            }
            case 10 -> {
                var mark=state.getCompound(KEY);
                expect(mark.hasUUID("World") && mark.getBoolean("Adopted")==AUDIT,"seed phase mismatch");
                world=mark.getUUID("World");
                camp=BlockPos.of(mark.getLong("Camp"));
                rgb=mark.getInt("Rgb");
                height=mark.getInt("Height");
                grave=BlockPos.of(mark.getLong("Grave"));
                a=AbyssFixture.restore(main,mark.getLong("A"));
                b=AbyssFixture.restore(main,mark.getLong("B"));
                a.origin=BlockPos.of(mark.getLong("Origin"));
                if (AUDIT) expect(Upgraded.visited(p),"third volume progress lost");
                expect(a.won()==1 && a.ready() && b.mask()==(AUDIT?7:1) && b.won()==0 && a.number()!=b.number(),"city progress changed");
                verifyGear(p);
                verifyGrave(p);
                next(11);
            }
            case 16 -> {
                verifyGrave(p);
                AbyssFixture.position(p,a.exit());
                next(17);
            }
            case 17 -> {
                if (!AbyssFixture.returned(p,a)) return;
                AbyssFixture.stand(p,b);
                next(22);
            }
            case 22 -> {
                if (p.getPersistentData().getLong("the_ancient_souls:abyss_arrival")>main.getGameTime()) return;
                if (!AUDIT && !AbyssFixture.insert(p,b,1,2)) return;
                AbyssFixture.enter(p,b);
                next(23);
            }
            case 23 -> { if (AbyssFixture.arrived(p,b)) next(24); }
            case 26 -> {
                verifyGrave(p);
                AbyssFixture.position(p,b.exit());
                next(27);
            }
            case 27 -> {
                if (!AbyssFixture.returned(p,b)) return;
                verifyGear(p);
                verifyGrave(p);
                expect(a.ready() && a.won()==1 && b.ready() && b.won()==0,"lost independent city states");
                state.getCompound(KEY).putBoolean("Adopted",true);
                System.out.println("TAS_UPGRADE46_OK audit="+AUDIT+" guide="+state.getLong("guide")
                        +" extra="+state.getLong("guide_extra")+" phase2="+state.getLong("guide_phase2")
                        +" graveV2="+grave+" armor=2 potential=3 cities=2");
                next(99);
            }
            default -> throw new IllegalStateException("unexpected stage "+stage);
        }
    }

    private static final class Upgraded {
        private static CompletableFuture<Void> capture;
        private static int frames;
        private static boolean listener;
        static boolean picture(Minecraft mc) {
            if (!(mc.screen instanceof ParchmentScreen map) || mc.getOverlay()!=null) return false;
            if (capture==null) {
                expect(map.mouseScrolled(map.screenX(map.centerX()),map.screenY(map.centerZ()),0,1)
                        && map.zoom()==4,"dark map zoom");
                frames=0;
                capture=new CompletableFuture<>();
                if (!listener) {
                    NeoForge.EVENT_BUS.addListener(Upgraded::frame);
                    listener=true;
                }
                return false;
            }
            if (!capture.isDone()) return false;
            capture.join();
            map.onClose();
            capture=null;
            return true;
        }
        private static void frame(RenderFrameEvent.Post event) {
            var mc=Minecraft.getInstance();
            if (capture==null || capture.isDone() || !(mc.screen instanceof ParchmentScreen map)
                    || mc.getOverlay()!=null || ++frames<3) return;
            try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                var language=mc.getLanguageManager().getSelected();
                var file="upgrade46_"+language+"_abyss_"+(stage==15?"a":"b")+".png";
                image.writeToFile(Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots")).resolve(file));
                var pin=MapSurvey.pins().getFirst();
                int px=map.screenX(mc.player.getBlockX()),py=map.screenY(mc.player.getBlockZ());
                int sx=map.screenX(pin.x()),sy=map.screenY(pin.z());
                double scale=mc.getWindow().getGuiScale();
                int total=0,black=0,player=0,mark=0;
                for (int y=map.mapY()+6;y<map.mapY()+map.mapHeight()-6;y++)
                    for (int x=map.mapX()+6;x<map.mapX()+map.mapWidth()-6;x++) {
                        if (x<map.mapX()+40 && y<map.mapY()+40) continue;
                        boolean ink=(image.getPixelRGBA((int)((x+.5)*scale),(int)((y+.5)*scale))&0xffffff)!=0;
                        if (Math.abs(px-x)<=13 && Math.abs(py-y)<=13) {
                            if (ink) player++;
                        } else if (Math.abs(sx-x)<=9 && Math.abs(sy-y)<=9) {
                            if (ink) mark++;
                        } else if (stage!=15 || Math.abs(map.screenX(grave.getX())-x)>9
                                || Math.abs(map.screenY(grave.getZ())-y)>9) {
                            total++;
                            if (!ink) black++;
                        }
                    }
                System.out.println("TAS_UPGRADE46_PIXELS file="+file+" black="+black+"/"+total+" player="+player+" pin="+mark);
                expect(total>1000 && black==total && player>0 && mark>0,"terrain or missing ink in "+file);
                capture.complete(null);
            } catch (java.io.IOException|RuntimeException|AssertionError e) {
                capture.completeExceptionally(e);
            }
        }
        private static boolean requested;
        static boolean personal(Minecraft mc) {
            if (!requested) {
                dev.theancientsouls.bestiary.BestiarySync.request();
                requested=true;
                return false;
            }
            if (!dev.theancientsouls.bestiary.BestiarySync.ready()) return false;
            expect(dev.theancientsouls.bestiary.Bestiary.entries().stream()
                    .allMatch(e->dev.theancientsouls.bestiary.BestiarySync.kills(e.id())==0),"retroactive bestiary");
            return true;
        }
        static boolean visited(Player p) {
            return dev.theancientsouls.guide.Milestone.DARK_MAP.done(p)
                    && dev.theancientsouls.guide.Milestone.GATE.done(p);
        }
        static void admission(ServerPlayer p,AbyssFixture.City site) {
            expect(AbyssGates.mayEnter(p,site.door.anchor()),"no legacy route to grave");
        }
    }
}

