package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.KeyCaps;
import dev.theancientsouls.clienthud.HudConfig;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.HudLayout.Slot;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Run only inside SaveCheck's isolated build/save-check profile. Native rebinds save options.txt. */
final class ControlsCheck {
    private static final KeyMapping[] KEYS = {ClientKeys.STATUS, ClientKeys.PACK, ClientKeys.HEAVY, ClientKeys.DODGE, ClientKeys.MAP,
            ClientKeys.BESTIARY, ClientKeys.JOURNAL, dev.theancientsouls.accessories.BeltWheel.KEY};
    // P is bound to vanilla social interactions. The native conflict badge changes its caption.
    private static final int[] CODES = {GLFW.GLFW_KEY_O, GLFW.GLFW_KEY_F9, GLFW.GLFW_KEY_U, GLFW.GLFW_KEY_Y, GLFW.GLFW_KEY_I,
            GLFW.GLFW_KEY_F6, GLFW.GLFW_KEY_F7, GLFW.GLFW_KEY_F8};
    private static final String LANG = Boolean.getBoolean("tas.uiEnglish") ? "en" : "zh";
    private static final Button[] changes = new Button[KEYS.length];
    private static int step, waits;
    private static HudConfig.Parts original;
    private static boolean edges;
    private static CompletableFuture<Void> pending;
    private static String capture;

    static boolean tick(Minecraft mc) {
        if (mc.getOverlay()!=null || mc.player.tickCount<30) return false;
        expect(++waits<240,"controls stalled at "+step+" "+mc.screen);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        switch (step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                NeoForge.EVENT_BUS.addListener(ControlsCheck::frame);
                NeoForge.EVENT_BUS.addListener(ControlsCheck::pixels);
                original=HudConfig.PARTS.get();
                edges=HudConfig.THERMAL_EDGES.get();
                interactionLabels(mc);
                bindScreen(mc);
                shot("defaults");
            }
            case 1 -> {
                var screen=(KeyBindsScreen)mc.screen;
                for (int i=0;i<KEYS.length;i++) {
                    changes[i].onPress();
                    expect(screen.selectedKey==KEYS[i],"wrong row "+i);
                    int code=CODES[i];
                    expect(screen.keyPressed(code,0,0) && screen.keyReleased(code,0,0)
                            && KEYS[i].matches(code,0),"failed rebind "+i);
                }
                Component[] names={ClientKeys.status(),ClientKeys.pack(),ClientKeys.heavy(),ClientKeys.dodge(),ClientKeys.map(),
                        ClientKeys.bestiary(),ClientKeys.journal(),KeyCaps.key(dev.theancientsouls.accessories.BeltWheel.KEY)};
                for(int i=0;i<KEYS.length;i++) {
                    String bound=InputConstants.Type.KEYSYM.getOrCreate(CODES[i]).getDisplayName().getString();
                    expect(KeyCaps.spoken(names[i].getString()).trim().equalsIgnoreCase(bound) && changes[i].getMessage().getString().equals(bound)
                            && Component.keybind(KEYS[i].getName()).getString().equals(bound),"stale key label "+i
                            +" expected="+bound+" native="+changes[i].getMessage().getString()+" spoken="
                            +KeyCaps.spoken(names[i].getString())+" bind="+Component.keybind(KEYS[i].getName()).getString());
                }
                shot("rebound");
            }
            case 2 -> {
                mc.setScreen(null);
                KeyMapping.click(ClientKeys.STATUS.getKey());
            }
            case 3 -> {
                if (mc.screen==null) return false;
                expect(mc.screen.getClass().getSimpleName().equals("StatusScreen"),"rebound status did not open");
                shot("panel");
            }
            case 4 -> {
                expect(mc.screen.keyPressed(CODES[0],0,0) && mc.screen==null,"rebound status did not close");
                restore(mc);
                HudConfig.PARTS.set(HudConfig.Parts.ALWAYS);
                HudConfig.THERMAL_EDGES.set(true);
                shot("healthy");
            }
            case 5 -> {
                HudConfig.PARTS.set(HudConfig.Parts.INJURED);
                shot("healthy_legacy");
            }
            case 6 -> {
                // Exercise emergency reminders after the ordinary spawn hint has expired.
                if (mc.player.tickCount<302) { waits=0; return false; }
                ClientKeys.STATUS.setKey(InputConstants.Type.MOUSE.getOrCreate(3));
                KeyMapping.resetMapping();
                injury(mc,33.5f);
            }
            case 7 -> {
                if (Trauma.hp(mc.player,0)!=4 || Trauma.hp(mc.player,4)!=0) return false;
                expect(Trauma.max(mc.player,0)==12 && Trauma.severe(mc.player,0,4) && !Trauma.severe(0,4)
                                && !Trauma.severe(mc.player,1,Trauma.hp(mc.player,1)),
                        "dynamic severity boundary");
                if (Trauma.reliefTicks(mc.player)==0) return false;
                shot("cold");
            }
            case 8 -> {
                ClientKeys.STATUS.setKey(InputConstants.UNKNOWN);
                KeyMapping.resetMapping();
                injury(mc,41f);
            }
            case 9 -> {
                if (PlayerState.vitals(mc.player).getFloat("temperature")<40) return false;
                shot("hot");
            }
            case 10 -> {
                HudConfig.PARTS.set(HudConfig.Parts.OFF);
                HudConfig.THERMAL_EDGES.set(false);
                shot("edges_off");
            }
            case 11 -> {
                restore(mc);
                HudConfig.PARTS.set(original);
                HudConfig.THERMAL_EDGES.set(edges);
                var container=ModList.get().getModContainerById("the_ancient_souls").orElseThrow();
                var factory=IConfigScreenFactory.getForMod(container.getModInfo()).orElseThrow();
                mc.setScreen(factory.createScreen(container,new KeyBindsScreen(null,mc.options)));
                shot("config");
            }
            case 12 -> {
                cycleSettings(mc);
                mc.screen.onClose();
            }
            case 13 -> {
                if (!(mc.screen instanceof KeyBindsScreen)) return false;
                expect(HudConfig.PARTS.get()==original && HudConfig.THERMAL_EDGES.get()==edges,"config not restored");
                mc.setScreen(null);
                ClientKeys.STATUS.setKey(InputConstants.Type.MOUSE.getOrCreate(3));
                ClientKeys.PACK.setKey(InputConstants.Type.MOUSE.getOrCreate(4));
                KeyMapping.resetMapping();
                KeyMapping.click(ClientKeys.STATUS.getKey());
            }
            case 14 -> {
                if (mc.screen==null) return false;
                var status=mc.screen;
                int x=(status.width-304)/2, y=(status.height-230)/2;
                expect(status.getClass().getSimpleName().equals("StatusScreen") && !status.mouseClicked(0,0,4)
                        && status.mouseClicked(x+125,y+211,0),"mouse status/journal open");
                var journal=mc.screen;
                expect(journal instanceof dev.theancientsouls.clienthud.JournalScreen
                        && journal.mouseClicked(x+224,y+86,0),"mouse almanac open");
                expect(mc.screen.getClass().getSimpleName().equals("AlmanacScreen")
                        && !mc.screen.mouseClicked(0,0,3) && mc.screen.mouseClicked(x+248,y+211,0)
                        && mc.screen==journal && journal.mouseClicked(x+224,y+211,0) && mc.screen==status,"mouse almanac back");
                expect(status.mouseClicked(x+45,y+211,0) && mc.screen.getClass().getSimpleName().equals("GuideScreen")
                        && !mc.screen.mouseClicked(0,0,3) && mc.screen instanceof dev.theancientsouls.clienthud.GuideScreen,"guide ignores body binding");
                mc.screen.onClose();
                expect(mc.screen==status && status.mouseClicked(0,0,3) && mc.screen==null,"mouse guide return/close");
                KeyMapping.click(ClientKeys.STATUS.getKey());
            }
            case 15 -> {
                if (mc.screen==null) return false;
                expect(mc.screen.mouseClicked(0,0,3) && mc.screen==null,"mouse status close");
                KeyMapping.click(ClientKeys.PACK.getKey());
            }
            case 16 -> {
                if (mc.screen==null) return false;
                var pack=mc.screen;
                expect(pack instanceof dev.theancientsouls.accessories.BackpackScreen,"wrong screen "+pack);
                var menu=mc.player.containerMenu;
                var carried=menu.getCarried().copy();
                // A container may consume an unrelated side button through vanilla mouse handling.
                // It must not close, replace the menu, or change the carried stack.
                pack.mouseClicked(0,0,3);
                expect(mc.screen==pack && mc.player.containerMenu==menu
                        && net.minecraft.world.item.ItemStack.matches(carried,menu.getCarried()),"unrelated side button changed pack");
                expect(pack.mouseClicked(0,0,4) && mc.screen==null
                        && mc.player.containerMenu==mc.player.inventoryMenu,"bound side button did not close pack");
                restore(mc);
                System.out.println("TAS_CONTROLS_OK "+LANG+" native="+KEYS.length+" rebound="+CODES.length+" restored=true modes=3 thresholds=true config=true mouse=4");
                return true;
            }
        }
        waits=0;
        step++;
        return false;
    }

    private static void cycleSettings(Minecraft mc) {
        for (var child:mc.screen.children()) if (child instanceof Button b && b.visible)
            expect(b.getX()>=0 && b.getX()+b.getWidth()<=mc.screen.width,"clipped config footer "+b.getMessage());
        var list=mc.screen.children().stream().filter(OptionsList.class::isInstance)
                .map(OptionsList.class::cast).findFirst().orElseThrow();
        int tested=0;
        for (Object row:list.children().toArray()) {
            for (var entry:((ContainerEventHandler)row).children()) {
                if (!(entry instanceof CycleButton<?> button)) continue;
                var start=button.getValue();
                if (start instanceof HudConfig.Parts) {
                    for (int i=0;i<3;i++) {
                        button.onPress();
                        var mode=(HudConfig.Parts)button.getValue();
                        expect((mode==start)==(i==2) && !mode.getTranslatedName().getString().contains(".configuration."),
                                "invalid mode cycle "+mode);
                    }
                    tested|=1;
                } else if (start instanceof Boolean) {
                    button.onPress();
                    expect(!button.getValue().equals(start),"temperature switch did not change");
                    button.onPress();
                    tested|=2;
                }
            }
        }
        expect(tested==3,"missing config widgets");
    }

    private static void restore(Minecraft mc) {
        for (var key:KEYS) key.setToDefault();
        KeyMapping.resetMapping();
        mc.options.save();
    }

    private static void interactionLabels(Minecraft mc) {
        var sneak=mc.options.keyShift;
        var use=mc.options.keyUse;
        var first=sneak.getKey();
        var second=use.getKey();
        try {
            sneak.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F6));
            use.setKey(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F7));
            KeyMapping.resetMapping();
            var lines=Screen.getTooltipFromItem(mc,Trauma.BANDAGE.toStack());
            expect(lines.stream().map(Component::getString).map(KeyCaps::spoken).anyMatch(s->s.contains("F6") && s.contains("F7")),
                    "bandage labels did not follow use and sneak "+lines);
        } finally {
            sneak.setKey(first);
            use.setKey(second);
            KeyMapping.resetMapping();
        }
    }

    private static void bindScreen(Minecraft mc) {
        var screen=new KeyBindsScreen(null,mc.options);
        mc.setScreen(screen);
        var list=screen.children().stream().filter(KeyBindsList.class::isInstance)
                .map(KeyBindsList.class::cast).findFirst().orElseThrow();
        expect(list.getRowLeft()>=0 && list.getRowRight()<=screen.width,"clipped native controls");
        var ordered=mc.options.keyMappings.clone();
        Arrays.sort(ordered);
        expect(!Component.translatable(ClientKeys.CATEGORY).getString().equals(ClientKeys.CATEGORY),"missing key category");
        String group=null;
        int row=0, seen=0;
        for(var key:ordered) {
            if (!key.getCategory().equals(group)) {
                group=key.getCategory();
                expect(list.children().get(row) instanceof KeyBindsList.CategoryEntry,"missing native category");
                if (group.equals(ClientKeys.CATEGORY)) list.setScrollAmount(Math.max(0,row*20-14));
                row++;
            }
            var entry=list.children().get(row++);
            if (!group.equals(ClientKeys.CATEGORY)) continue;
            if (key.getName().equals("key.the_ancient_souls.inventory_sort")
                    || key.getName().equals("key.the_ancient_souls.inventory_transfer")) {
                expect(key.getKeyConflictContext()==KeyConflictContext.GUI && key.isDefault(),"inventory context "+key.getName());
                continue;
            }
            int index=Arrays.asList(KEYS).indexOf(key);
            expect(index>=0 && changes[index]==null && key.isDefault()
                    && key.getKeyConflictContext()==KeyConflictContext.IN_GAME,"unexpected binding "+key.getName());
            for (var other:ordered) if (key!=other)
                expect(!key.same(other),"default conflict "+key.getName()+" and "+other.getName());
            changes[index]=(Button)entry.children().getFirst();
            expect(mc.font.width(key.getDisplayName())<=list.getRowWidth()-136,"binding name overlaps button "+key.getName());
            expect(changes[index].getMessage().getString().equals(key.getTranslatedKeyMessage().getString()),"wrong key row");
            seen++;
        }
        expect(seen==KEYS.length,"missing native bindings");
    }

    private static void injury(Minecraft mc,float temperature) {
        var server=mc.getSingleplayerServer();
        var uuid=mc.player.getUUID();
        pending=server.submit(()->{
            var p=server.getPlayerList().getPlayer(uuid);
            var state=PlayerState.vitals(p);
            PlayerState.permanent(p).getCompound("potential").putIntArray("parts",new int[]{4,2,0,0,0,0});
            state.putFloat("hp_head",4);
            state.putFloat("hp_chest",Trauma.max(p,1)*.4f);
            state.putFloat("hp_left_leg",0);
            state.putFloat("temperature",temperature);
            state.putLong("pain_relief",p.level().getGameTime()+400);
        });
    }

    private static void shot(String name) {
        capture=name;
        pending=new CompletableFuture<>();
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        var completion=pending;
        try {
            Screenshot.grab(mc.gameDirectory,"controls_"+LANG+"_"+capture+".png",mc.getMainRenderTarget(),message -> {
                if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                    completion.complete(null);
                else completion.completeExceptionally(new IllegalStateException(message.getString()));
            });
        } catch (RuntimeException | AssertionError failure) {
            completion.completeExceptionally(failure);
        } finally {
            capture=null;
        }
    }

    private static void pixels(ScreenshotEvent event) {
        if (capture==null) return;
        var image=event.getImage();
        expect(image.getWidth()==640 && image.getHeight()==480,"wrong controls frame");
        int scale=640/Minecraft.getInstance().getWindow().getGuiScaledWidth();
        boolean healthy=capture.equals("healthy") || capture.equals("healthy_legacy");
        if (!healthy && !java.util.List.of("cold","hot","edges_off").contains(capture)) return;
        var box=HudLayout.lastBox(Slot.ISLAND);
        expect(HudLayout.wasDrawn(Slot.ISLAND) && box!=null && box.w()>=225 && box.h()>=65
                && box.x()>=0 && box.y()>=0 && box.x()+box.w()<=640/scale && box.y()+box.h()<=480/scale,
                "island missing or offscreen "+box);
        for (var slot:new Slot[]{Slot.BODY,Slot.TEMP,Slot.SOUL})
            expect(!HudLayout.wasDrawn(slot),"legacy layer still displayed "+slot);
        // Read the actual six-part figure in the island, even for legacy INJURED and OFF profiles.
        int green=0, red=0, amber=0, warning=0, cross=0;
        for (int x=0;x<36*scale;x++) for(int y=0;y<65*scale;y++) {
            int abgr=image.getPixelRGBA(box.x()*scale+x,box.y()*scale+y)&0xffffff;
            if (abgr==0x7ad882) green++;
            if (y<16*scale && abgr==0x4159ff) red++;
            // The font shader shades FFF9EB to FCF6E8. The leg cross uses unshaded fills.
            if (y<16*scale && (abgr&255)>=250 && (abgr>>8&255)>=244 && (abgr>>8&255)<=249
                    && (abgr>>16)>=230 && (abgr>>16)<=235) {
                expect(x/scale==17 && (y/scale>=5 && y/scale<=9 || y/scale==11),"unexpected warning glyph "+x+","+y);
                warning++;
            }
            if (x>=10*scale && x<26*scale && y>=17*scale && y<41*scale && abgr==0x45bcff) amber++;
            if (x>=19*scale && x<28*scale && y>=42*scale && abgr==0xebf9ff) {
                int dx=Math.abs(x/scale-23), dy=Math.abs(y/scale-53);
                expect(dx==dy && dx<=2,"unexpected disabled mark "+x+","+y);
                cross++;
            }
        }
        int unit=scale*scale;
        if (healthy) {
            // Every interior pixel must be plain green except the top highlight and right bevel.
            for (int[] part:new int[][]{{10,0,16,16},{10,17,16,24},{27,17,8,24},{1,17,8,24},{19,42,9,23},{9,42,9,23}}) {
                for (int x=scale;x<(part[2]-1)*scale;x++) for (int y=scale;y<(part[3]-1)*scale;y++) {
                    int expected=x/scale==part[2]-2?0x548037:y/scale==1?0x8df2b2:0x7ad882;
                    int actual=image.getPixelRGBA((box.x()+part[0])*scale+x,(box.y()+part[1])*scale+y)&0xffffff;
                    if (actual!=expected) expect(false,"unexpected body detail "+capture+" "+Arrays.toString(part)
                            +" at "+x+","+y+" color "+Integer.toHexString(actual));
                }
            }
            expect(green>=892*unit && warning==0 && cross==0,"healthy figure missing "+capture+" "+green);
        }
        else expect(red>=25*unit && amber==104*unit && warning==6*unit && cross==9*unit,
                "head warning, chest at 40% or disabled left leg missing "+capture+" "+box
                        +" red="+red+" amber="+amber+" warning="+warning+" cross="+cross);
        System.out.println("TAS_CONTROLS_FRAME "+capture+" green="+green+" red="+red+" amber="+amber
                +" warning="+warning+" cross="+cross);
    }
}
