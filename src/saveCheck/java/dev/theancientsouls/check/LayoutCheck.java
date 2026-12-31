package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.NativeImage;
import dev.theancientsouls.clienthud.HudConfig;
import dev.theancientsouls.clienthud.HudEditor;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.HudLayout.Box;
import dev.theancientsouls.clienthud.HudLayout.Slot;
import dev.theancientsouls.clientmap.MapRelief;
import dev.theancientsouls.clientmap.MapSurvey;
import java.io.IOException;
import java.nio.file.Files;
import java.util.EnumMap;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.client.gui.widget.ModListWidget;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Only in the isolated layoutui profile. Traverse the installed Mods menu and its native options. */
final class LayoutCheck {
    private LayoutCheck() {}
    private static final String MOD="the_ancient_souls";
    private static final String ENTRY=MOD+".configuration.editLayout";
    private static final String PREFIX="hud."+MOD+".layout.";
    private static final EnumMap<Slot,HudLayout.Point> ORIGINAL=new EnumMap<>(Slot.class);
    private static int step,waited,originalScale;
    private static Screen settings;
    private static Box enlarged;
    private static boolean minimap;
    private static Box moved,island;
    private static int mapOffset;
    private static HudLayout.VitalRow before;
    private static String capture;
    private static int mapFrames;
    private static Box mapBox;
    private static double originalChatWidth;
    private static boolean singleAfterExpiry;
    private static CompletableFuture<Void> pending;

    static boolean tick(Minecraft mc) {
        if (mc.getOverlay()!=null || mc.player.tickCount<30) return false;
        if (++waited>=300) {
            if (step>=18) HudConfig.MINIMAP.set(minimap);
            if (step>=22 && step<=28) mc.options.chatWidth().set(originalChatWidth);
            throw new IllegalStateException("layout stalled at "+step+" "+mc.screen+" capture="+capture);
        }
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        switch (step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                // Match the reported survival HUD viewport in this isolated profile.
                if (Boolean.getBoolean("tas.mapWide") && (mc.getWindow().getGuiScaledWidth()!=640 ||
                        mc.getWindow().getGuiScaledHeight()!=374)) {
                    if (waited==1 || waited%20==0) mc.getWindow().setWindowed(1280,748);
                    return false;
                }
                for (var slot:Slot.values()) ORIGINAL.put(slot,current(slot));
                originalScale=HudConfig.ISLAND_SCALE.get();
                minimap=HudConfig.MINIMAP.get();
                NeoForge.EVENT_BUS.addListener(LayoutCheck::frame);
                mc.setScreen(new ModListScreen(null));
            }
            case 1 -> {
                var mods=(ModListScreen)mc.screen;
                var list=mods.children().stream().filter(ModListWidget.class::isInstance).map(ModListWidget.class::cast)
                        .findFirst().orElseThrow();
                var entry=list.children().stream().filter(row->MOD.equals(row.getInfo().getModId())).findFirst().orElseThrow();
                mods.setSelected(entry);
                button(mods,"fml.menu.mods.config").onPress();
            }
            case 2 -> {
                if (mc.screen==null || mc.screen instanceof ModListScreen) return false;
                hoverSettings(mc);
                toggle(mc.screen);
                hoverSettings(mc);
                expect(HudConfig.MINIMAP.get()!=minimap,"native minimap toggle did not change");
                shot(mc,"config");
            }
            case 3 -> edit(mc.screen);
            case 4 -> {
                var editor=(HudEditor)mc.screen;
                click(editor,"reset");
                verify(editor);
                shot(mc,"default");
                if (Boolean.getBoolean("tas.mapWide")) step=29;
            }
            case 30 -> {
                var editor=(HudEditor)mc.screen;
                resize(editor,125);
                shot(mc,"island_125");
            }
            case 31 -> {
                click((HudEditor)mc.screen,"cancel");
                expect(HudConfig.ISLAND_SCALE.get()==originalScale,"cancel saved scale");
                edit(mc.screen);
            }
            case 32 -> {
                var editor=(HudEditor)mc.screen;
                expect(editor.islandScale()==originalScale,"cancel leaked into preview");
                click(editor,"reset");
                resize(editor,75);
                shot(mc,"island_75");
            }
            case 33 -> {
                var editor=(HudEditor)mc.screen;
                resize(editor,150);
                expect(HudLayout.islandScale(320,240,150)==115,"small viewport limit");
                drag(editor,Slot.ISLAND,1,44);
                expect(editor.keyPressed(GLFW.GLFW_KEY_RIGHT,0,0),"scaled nudge");
                verify(editor);
                enlarged=editor.box(Slot.ISLAND);
                expect(enlarged.x()==1,"scaled snap and nudge "+enlarged);
                shot(mc,"island_150");
            }
            case 34 -> click((HudEditor)mc.screen,"save");
            case 35 -> {
                if (!written(current(Slot.ISLAND).x(),0)) return false;
                expect(HudConfig.ISLAND_SCALE.get()==150,"save scale failed");
                settings=mc.screen;
                mc.setScreen(null);
            }
            case 36 -> {
                if (waited<4) return false;
                expect(HudLayout.wasDrawn(Slot.ISLAND) && enlarged.equals(HudLayout.lastBox(Slot.ISLAND)),
                        "live scaled island "+HudLayout.lastBox(Slot.ISLAND)+" expected "+enlarged);
                shot(mc,"live_150");
            }
            case 37 -> {
                mc.setScreen(settings);
                settings=null;
                edit(mc.screen);
            }
            case 38 -> {
                var editor=(HudEditor)mc.screen;
                expect(editor.islandScale()==150 && enlarged.equals(editor.box(Slot.ISLAND)),"saved scale drift");
                click(editor,"reset");
                expect(editor.islandScale()==100,"scale did not reset");
                verify(editor);
                System.out.println("TAS_LAYOUT_SCALE 75..150 preview=true cancel=true disk=true live="+enlarged+" reset=true");
                step=4;
            }
            case 5 -> {
                var editor=(HudEditor)mc.screen;
                // A whole island fits against the screen edge on both test viewports.
                // Dragging snaps, then a keyboard nudge must leave the snapped position.
                drag(editor,Slot.ISLAND,1,35);
                expect(editor.box(Slot.ISLAND).x()==0,"snap missed screen edge "+editor.box(Slot.ISLAND));
                expect(editor.keyPressed(GLFW.GLFW_KEY_RIGHT,0,0),"fine movement missed");
                moved=editor.box(Slot.ISLAND);
                expect(moved.x()==1 && moved.w()==225 && moved.h()==65,"nudge snapped back "+moved);
                drag(editor,Slot.MINIMAP,editor.width*3,-900);
                var map=editor.box(Slot.MINIMAP);
                expect(map.x()+map.w()==editor.width && map.y()==0,"off-screen drag "+map);
                verify(editor);
                mapOffset=map.x()-HudLayout.defaults(Slot.MINIMAP,editor.width,editor.height).x();
                expect(mapOffset!=0 && moved.equals(editor.box(Slot.ISLAND)),"map displaced island or stayed home");
                shot(mc,"moved");
            }
            case 6 -> click((HudEditor)mc.screen,"save");
            case 7 -> {
                var pos=current(Slot.ISLAND);
                var base=HudLayout.defaults(Slot.ISLAND,mc.screen.width,mc.screen.height);
                expect(pos.x()==moved.x()-base.x() && pos.y()==moved.y()-base.y()
                        && current(Slot.MINIMAP).x()==mapOffset,"offsets not committed");
                if (!written(pos.x(),mapOffset)) return false;
                edit(mc.screen);
            }
            case 8 -> {
                var editor=(HudEditor)mc.screen;
                expect(moved.equals(editor.box(Slot.ISLAND)),"reopen drift "+editor.box(Slot.ISLAND));
                verify(editor);
                click(editor,"reset");
                click(editor,"cancel");
            }
            case 9 -> {
                expect(current(Slot.MINIMAP).x()==mapOffset,"cancel wrote defaults");
                edit(mc.screen);
            }
            case 10 -> {
                var editor=(HudEditor)mc.screen;
                click(editor,"reset");
                click(editor,"save");
            }
            case 11 -> {
                if (!written(0,0)) return false;
                expect(HudConfig.ISLAND_SCALE.get()==100,"default scale not persisted");
                for (var slot:HudLayout.slots()) expect(current(slot).equals(new HudLayout.Point(0,0)),"not reset "+slot);
                for (var slot:java.util.List.of(Slot.TEMP,Slot.SOUL,Slot.BODY,Slot.EVENT))
                    expect(current(slot).equals(ORIGINAL.get(slot)),"reset overwrote legacy "+slot);
                toggle(mc.screen);
                expect(HudConfig.MINIMAP.get()==minimap,"minimap restore failed");
                mc.screen.onClose();
            }
            case 12 -> {
                for (var slot:HudLayout.slots()) {
                    var p=ORIGINAL.get(slot);
                    String key=slot.name().toLowerCase(Locale.ROOT);
                    HudConfig.dx(key).set(p.x());
                    HudConfig.dy(key).set(p.y());
                }
                HudConfig.ISLAND_SCALE.set(originalScale);
                HudConfig.SPEC.save();
                mc.setScreen(null);
            }
            case 13 -> {
                before=HudLayout.lastVitalRow();
                if (mc.screen!=null || before==null || before.chatTop()!=mc.getWindow().getGuiScaledHeight()) return false;
                expect(before.y()==before.baseline(),"gauge baseline before chat "+before);
                island=HudLayout.lastBox(Slot.ISLAND);
                expect(island!=null && island.w()==225 && island.h()==65 && HudLayout.wasDrawn(Slot.ISLAND),
                        "missing island "+island);
                expect(HudLayout.wasDrawn(Slot.SEASON),"no compass");
                clear(HudLayout.lastBox(Slot.SEASON),new java.util.ArrayList<>(java.util.List.of(island)),"compass");
                checkColumns();
                shot(mc,"before_chat");
            }
            case 14 -> {
                var server=mc.getSingleplayerServer();
                var player=mc.player.getUUID();
                pending=server.submit(()->{
                    server.getPlayerList().getPlayer(player).sendSystemMessage(
                            Component.translatable(PREFIX+"title").append("\n").append(Component.translatable(PREFIX+"help")));
                });
            }
            case 15 -> {
                var row=HudLayout.lastVitalRow();
                if (row==null || row.chatTop()==before.chatTop()) return false;
                stable(mc,row);
                System.out.println("TAS_LAYOUT_CHAT before="+before+" active="+row+" margin="+HudLayout.chatMargin());
                shot(mc,"chat");
            }
            case 16 -> {
                if (waited==40) {
                    var server=mc.getSingleplayerServer();
                    var id=mc.player.getUUID();
                    pending=server.submit(()->{
                        server.getPlayerList().getPlayer(id).sendSystemMessage(Component.translatable(PREFIX+"title"));
                    });
                    return false;
                }
                var row=HudLayout.lastVitalRow();
                if (!singleAfterExpiry && waited>150 && row!=null && row.chatTop()==before.chatTop()-HudLayout.chatMargin()+2-13) {
                    stable(mc,row);
                    singleAfterExpiry=true;
                    shot(mc,"chat1");
                    return false;
                }
                if (row==null || row.chatTop()!=before.chatTop()) return false;
                expect(singleAfterExpiry,"earlier lines did not expire independently");
                expect(row.y()==row.baseline() && row.x()==before.x(),"gauge drift after chat "+row);
                shot(mc,"after_chat");
            }
            case 17 -> {
                if (!MapSurvey.ready() || !MapSurvey.explored(mc.player.getBlockX(),mc.player.getBlockZ())) return false;
                HudConfig.MINIMAP.set(true);
            }
            case 18 -> {
                if (waited<10 || mc.screen!=null || !MapSurvey.ready()) return false;
                shot(mc,"minimap_on");
            }
            case 19 -> HudConfig.MINIMAP.set(false);
            case 20 -> {
                if (waited<3 || mc.screen!=null) return false;
                shot(mc,"minimap_off");
            }
            case 21 -> {
                originalChatWidth=mc.options.chatWidth().get();
                mc.options.chatWidth().set(208.5/280); // vanilla 40 + floor(280 * option)
                HudConfig.MINIMAP.set(true);
                var server=mc.getSingleplayerServer();
                var id=mc.player.getUUID();
                pending=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,300,0,false,false,true));
                    var lines=Component.translatable(PREFIX+"title");
                    for (var key:new String[]{"season","island","target","challenge","combat","minimap"})
                        lines.append("\n").append(Component.translatable(PREFIX+key));
                    p.sendSystemMessage(lines);
                });
            }
            case 22,24 -> {
                if (waited<6 || !mc.player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) return false;
                int width=step==22 ? 248 : 320;
                var row=HudLayout.lastVitalRow();
                if (row==null || row.chatTop()==before.chatTop()) return false;
                crowded(mc,row,width);
                shot(mc,"chat7_"+width);
            }
            case 23 -> mc.options.chatWidth().set(1.0);
            case 25 -> {
                mc.gui.getChat().addMessage(Component.literal("HUD link").withStyle(style->style.withClickEvent(
                        new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND,"/hud"))));
                mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen(""));
            }
            case 26 -> {
                if (waited<4) return false;
                stable(mc,HudLayout.lastVitalRow());
                var chat=mc.gui.getChat();
                int y=mc.getWindow().getGuiScaledHeight()-HudLayout.chatMargin()-4;
                var hit=chat.getClickedComponentStyleAt(7,y);
                expect(chat.isChatFocused() && hit!=null && hit.getClickEvent()!=null &&
                        "/hud".equals(hit.getClickEvent().getValue()),"chat link hit at "+y);
                if (HudLayout.chatMargin()>45)
                    expect(chat.getClickedComponentStyleAt(7,mc.getWindow().getGuiScaledHeight()-44)==null,"stale chat hitbox");
                shot(mc,"chat_focus");
            }
            case 27 -> {
                mc.screen.onClose();
                mc.gui.getChat().clearMessages(false);
                mc.options.chatWidth().set(originalChatWidth);
                HudConfig.MINIMAP.set(minimap);
                HudConfig.ISLAND_SCALE.set(originalScale);
                HudConfig.SPEC.save();
                var server=mc.getSingleplayerServer();
                var id=mc.player.getUUID();
                pending=server.submit(()->{
                    server.getPlayerList().getPlayer(id).removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                });
            }
            case 28 -> {
                if (mc.player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) || waited<3) return false;
                var row=HudLayout.lastVitalRow();
                expect(row!=null && row.chatTop()==before.chatTop() && row.y()==row.baseline(),"chat clear failed "+row);
                expect(HudConfig.MINIMAP.get()==minimap && mc.options.chatWidth().get()==originalChatWidth,
                        "settings not restored after live comparison");
                System.out.println("TAS_LAYOUT_OK logical="+mc.getWindow().getGuiScaledWidth()+"x"
                        +mc.getWindow().getGuiScaledHeight()+" slots="+HudLayout.slots().size()+" mods=true snap=true nudge=true clamp=true"
                        +" island="+moved+" disk=true cancel=true reset=true minimap=true restored=true chat=true mapPixels=true"
                        +" chat1=true chat7=true hit=true expiry=true clear=true");
                return true;
            }
        }
        waited=0;
        step++;
        return false;
    }

    private static void resize(HudEditor editor,int target) {
        int from=editor.islandScale();
        String key=target>from?"scale_up":"scale_down";
        for(int i=0;i<Math.abs(target-from);i+=5) {
            click(editor,key);
            int requested=from+Integer.signum(target-from)*(i+5);
            var b=editor.box(Slot.ISLAND);
            expect(editor.islandScale()==requested && b.w()==Math.ceilDiv(225*requested,100)
                    && b.h()==Math.ceilDiv(65*requested,100),"scale "+requested+" "+b);
            verify(editor);
        }
        expect(HudConfig.ISLAND_SCALE.get()==originalScale,"preview changed config");
    }


    private static void stable(Minecraft mc,HudLayout.VitalRow row) {
        expect(row!=null && row.x()==before.x() && row.y()==before.y() && row.y()==row.baseline() &&
                island.equals(HudLayout.lastBox(Slot.ISLAND)) && HudLayout.wasDrawn(Slot.ISLAND),
                "chat moved survival HUD "+row+" "+HudLayout.lastBox(Slot.ISLAND));
        for (var slot:java.util.List.of(Slot.TEMP,Slot.SOUL,Slot.BODY,Slot.EVENT))
            expect(!HudLayout.wasDrawn(slot) && HudLayout.lastBox(slot).w()==0,"legacy HUD visible "+slot);
        int right=mc.gui.getChat().getWidth()+8, bottom=mc.getWindow().getGuiScaledHeight()-HudLayout.chatMargin()+2;
        expect(right<=island.x() || bottom<=island.y() || row.chatTop()>=island.y()+island.h(),"chat overlaps "+island);
    }

    private static void checkColumns() {
        for (int w:new int[]{320,321,400,480,639,640,641,854,960,1920}) {
            for (int h:new int[]{240,270,374,540}) {
                var areas=new java.util.ArrayList<Box>();
                clear(new Box(w/2-11,h/2-11,22,22),areas,"reticle");
                var island=HudLayout.island(w,h);
                var compass=HudLayout.defaults(Slot.SEASON,w,h);
                var boss=HudLayout.bossRegion(w,h);
                clear(island,areas,"island");
                clear(compass,areas,"compass");
                clear(boss,areas,"boss");
                expect(boss.x()>=0 && boss.x()+boss.w()<=w && boss.y()>=compass.y()+compass.h()
                        && boss.y()+boss.h()<=h-29 && boss.h()==Math.ceilDiv(h/3-12,19)*19,
                        "boss capacity "+w+"x"+h+" "+boss);
            }
        }
    }

    private static void crowded(Minecraft mc,HudLayout.VitalRow row,int width) {
        int w=mc.getWindow().getGuiScaledWidth(),h=mc.getWindow().getGuiScaledHeight();
        stable(mc,row);
        expect(mc.gui.getChat().getWidth()==width && row.chatTop()==h-HudLayout.chatMargin()+2-67 && mc.screen==null,
                "seven-line chat width="+mc.gui.getChat().getWidth()+" row="+row);
        expect(mc.player.getActiveEffects().stream().filter(e->e.showIcon() && !e.getEffect().value().isBeneficial()).count()==1,
                "expected one harmful icon");
        var areas=new java.util.ArrayList<Box>();
        areas.add(new Box(0,row.chatTop(),width+8,67));
        expect(!HudLayout.lastVanillaEffects().isEmpty(),"missing vanilla effect bounds");
        for(var icon:HudLayout.lastVanillaEffects()) clear(icon,areas,"vanilla effect");
        for(var icon:HudLayout.lastEffects()) clear(icon,areas,"survival effect");
        clear(new Box(w/2-11,h/2-11,22,22),areas,"reticle");
        for (var slot:HudLayout.slots()) if (HudLayout.wasDrawn(slot)) clear(HudLayout.lastBox(slot),areas,slot.name());
        System.out.println("TAS_LAYOUT_CHAT7 width="+width+" row="+row+" island="+HudLayout.lastBox(Slot.ISLAND)
                +" effects=1 checkedSlots="+HudLayout.slots().size());
    }

    private static void clear(Box b,java.util.List<Box> areas,String name) {
        for (var c:areas)
            expect(b.x()+b.w()<=c.x() || c.x()+c.w()<=b.x() || b.y()+b.h()<=c.y() || c.y()+c.h()<=b.y(),
                    "crowded "+name+" "+b+" overlaps "+c);
        areas.add(b);
    }

    // Exercise the native label tooltips even when the hidden client has no mouse focus.
    private static void hoverSettings(Minecraft mc) {
        var screen=mc.screen;
        var list=screen.children().stream().filter(OptionsList.class::isInstance)
                .map(OptionsList.class::cast).findFirst().orElseThrow();
        var g=new net.minecraft.client.gui.GuiGraphics(mc,mc.renderBuffers().bufferSource());
        int labels=0;
        boolean found=false;
        list.render(g,-1,-1,0);
        for (Object row:list.children().toArray()) for (var item:((ContainerEventHandler)row).children()) {
            if (!(item instanceof net.minecraft.client.gui.components.AbstractWidget widget)) continue;
            var tip=widget.getTooltip();
            if (widget instanceof net.minecraft.client.gui.components.StringWidget label) {
                labels++;
                expect(tip!=null,"missing label tooltip "+label.getMessage().getString());
                if (label.getMessage().getString().equals(Component.translatable(MOD+".configuration.layout").getString())) {
                    found=true;
                    if (screen.width==640 && screen.height==374) {
                        for (int[] hit:new int[][]{{172,294},{235,299}}) {
                            int x=hit[0],y=hit[1];
                            list.render(g,x,y,0);
                            expect(label.isHovered(),"reported position missed layout label: "+x+","+y+" "+label.getRectangle());
                            System.out.println("TAS_LAYOUT_HOVER "+x+","+y+" minimap="+HudConfig.MINIMAP.get());
                            screen.setTooltipForNextRenderPass(tip,
                                    net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner.INSTANCE,false);
                        }
                    }
                }
            }
            if (tip!=null) expect(!tip.toCharSequence(mc).isEmpty(),"empty tooltip for "+widget.getMessage().getString());
        }
        g.flush();
        expect(found && labels>=11,"layout label missing from "+labels+" config rows");
        System.out.println("TAS_LAYOUT_LABELS "+labels+" minimap="+HudConfig.MINIMAP.get());
    }

    private static void toggle(Screen screen) {
        var list=screen.children().stream().filter(OptionsList.class::isInstance)
                .map(OptionsList.class::cast).findFirst().orElseThrow();
        boolean before=HudConfig.MINIMAP.get();
        for (Object row:list.children().toArray()) for (var item:((ContainerEventHandler)row).children()) {
            if (item instanceof CycleButton<?> button && button.getValue() instanceof Boolean) {
                button.onPress();
                if (before!=HudConfig.MINIMAP.get()) return;
                button.onPress();
            }
        }
        throw new IllegalStateException("missing minimap setting");
    }

    private static void edit(Screen screen) {
        var list=screen.children().stream().filter(OptionsList.class::isInstance)
                .map(OptionsList.class::cast).findFirst().orElseThrow();
        for (Object row:list.children().toArray()) for (var item:((ContainerEventHandler)row).children()) {
            if (item instanceof Button b && matches(b,ENTRY)) {
                b.onPress();
                return;
            }
        }
        throw new IllegalStateException("HUD editor not registered");
    }

    private static boolean matches(Button b,String key) {
        var translated=Component.translatable(key).getString();
        return !translated.equals(key) && b.visible && b.active && b.getMessage().getString().equals(translated);
    }

    private static Button button(Screen screen,String key) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->matches(b,key)).findFirst().orElseThrow(()->new IllegalStateException("missing button "+key));
    }

    private static void click(HudEditor editor,String key) {
        var b=button(editor,PREFIX+key);
        int x=b.getX()+b.getWidth()/2,y=b.getY()+b.getHeight()/2;
        expect(editor.mouseClicked(x,y,0),"ignored button "+key);
        editor.mouseReleased(x,y,0);
    }

    private static void drag(HudEditor editor,Slot slot,int x,int y) {
        var b=editor.box(slot);
        int dx=b.w()/2,dy=b.h()/2;
        expect(editor.mouseClicked(b.x()+dx,b.y()+dy,0) && editor.mouseDragged(x+dx,y+dy,0,x-b.x(),y-b.y())
                && editor.mouseReleased(x+dx,y+dy,0),"ignored drag "+slot);
    }

    private static HudLayout.Point current(Slot slot) {
        var key=slot.name().toLowerCase(Locale.ROOT);
        return new HudLayout.Point(HudConfig.dx(key).get(),HudConfig.dy(key).get());
    }

    private static boolean written(int islandX,int map) {
        var file=FMLPaths.CONFIGDIR.get().resolve(MOD+"-client.toml");
        try {
            if (!Files.isRegularFile(file)) return false;
            var text=Files.readString(file);
            return value(text,"islandScale",HudConfig.ISLAND_SCALE.get()) && value(text,"islandX",islandX) && value(text,"minimapX",map)
                    && value(text,"bodyX",ORIGINAL.get(Slot.BODY).x());
        } catch (IOException e) {
            throw new IllegalStateException("could not inspect "+file,e);
        }
    }

    private static boolean value(String text,String name,int n) {
        return Pattern.compile("(?m)^\\s*"+name+"\\s*=\\s*"+n+"\\s*$").matcher(text).find();
    }

    private static void verify(HudEditor editor) {
        for (var slot:HudLayout.slots()) {
            var b=editor.box(slot);
            expect(b.x()>=0 && b.y()>=0 && b.x()+b.w()<=editor.width && b.y()+b.h()<=editor.height-25,
                    "out of range "+slot+b);
            for (var other:HudLayout.slots()) if (other.ordinal()>slot.ordinal()) {
                var c=editor.box(other);
                expect(b.x()+b.w()<=c.x() || c.x()+c.w()<=b.x() || b.y()+b.h()<=c.y() || c.y()+c.h()<=b.y(),
                        "overlap "+slot+b+" "+other+c);
            }
        }
    }

    private static void shot(Minecraft mc,String name) {
        capture="layout_"+(Boolean.getBoolean("tas.uiEnglish")?"en":"zh")+"_"+mc.getWindow().getWidth()+"_"+name;
        mapFrames=0;
        pending=new CompletableFuture<>();
    }

    private static int rgb(NativeImage image,Box b,int x,int y,double scale) {
        int pixel=image.getPixelRGBA((int)((b.x()+x+0.5)*scale),(int)((b.y()+y+0.5)*scale));
        return Integer.reverseBytes(pixel)>>>8;
    }

    private static boolean mapPixels(Minecraft mc,NativeImage image,boolean enabled) {
        var b=HudLayout.lastBox(Slot.MINIMAP);
        double scale=mc.getWindow().getGuiScale();
        expect(b!=null && b.x()>=0 && b.y()>=0 && b.w()==54 && b.h()==54
                && (b.x()+b.w())*scale<=image.getWidth() && (b.y()+b.h())*scale<=image.getHeight(),"map bounds "+b);
        if (enabled) mapBox=b;
        else expect(b.equals(mapBox),"map region moved during switch "+mapBox+" -> "+b);
        int border=0,terrain=0,matched=0;
        for (int i=3;i<=50;i++) {
            if (rgb(image,b,i,3,scale)==0x432516) border++;
            if (rgb(image,b,i,50,scale)==0x432516) border++;
        }
        // Compare the actual 1:1 projected relief, excluding the player arrow and the paper frame.
        for (int dx=-21;dx<=21;dx++) for (int dz=-21;dz<=21;dz++) {
            if (Math.abs(dx)<=6 && Math.abs(dz)<=6) continue;
            int x=mc.player.getBlockX()+dx,z=mc.player.getBlockZ()+dz;
            if (!MapSurvey.explored(x,z) || MapSurvey.rgb(x,z)<=1) continue;
            terrain++;
            int expected=MapRelief.shade(MapSurvey.rgb(x,z),MapSurvey.height(x,z),
                    MapSurvey.height(x,z-1),MapSurvey.height(x-1,z));
            if (rgb(image,b,27+dx,27+dz,scale)==expected) matched++;
        }
        if (terrain<256 || (enabled && matched<terrain/2)) return false;
        expect(enabled ? border>=90 : border<8 && matched<terrain/10,
                "minimap switch "+enabled+" border="+border+" matched="+matched+"/"+terrain);
        System.out.println("TAS_LAYOUT_MINIMAP enabled="+enabled+" box="+b+" border="+border+" matched="+matched+"/"+terrain);
        return true;
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        var completion=pending;
        if (capture.contains("_minimap_")) {
            if (++mapFrames%4!=0 || mc.screen!=null || !MapSurvey.ready()) return;
            try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                boolean enabled=capture.endsWith("_on");
                expect(HudConfig.MINIMAP.get()==enabled,"minimap setting changed before render");
                if (!mapPixels(mc,image,enabled)) return;
                var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
                image.writeToFile(dir.resolve(capture+".png"));
                capture=null;
                completion.complete(null);
            } catch (IOException|RuntimeException|AssertionError failure) {
                capture=null;
                HudConfig.MINIMAP.set(minimap);
                completion.completeExceptionally(failure);
            }
            return;
        }
        Screenshot.grab(mc.gameDirectory,capture+".png",mc.getMainRenderTarget(),msg -> {
            if (msg.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                completion.complete(null);
            else completion.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        capture=null;
    }
}
