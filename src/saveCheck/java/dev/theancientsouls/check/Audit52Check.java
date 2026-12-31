package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.KeyCaps;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.potential.Potential;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Hidden client. Exercise the actual registered mappings, populated buttons and return targets. */
final class Audit52Check {
    private static final String J = "journal.the_ancient_souls.", H = "hud.the_ancient_souls.";
    private static final List<String> ENTRIES = List.of("routes","guide","map","bestiary","memorials",
            "pressure","calendar","events","balance","workshop","layout");
    private static final List<String> SCREENS = List.of("OpeningRoutesScreen","GuideScreen","ParchmentScreen",
            "BestiaryScreen","MemorialScreen","PressureScreen","AlmanacScreen","EventStatusScreen",
            "BalanceScreen","WorkshopScreen","HudEditor");
    private static int step, wait, age, tab;
    private static Screen body, journal;
    private static String draft;
    private static CompletableFuture<Void> pending;
    private static InputConstants.Key original;

    private static List<Button> buttons(Screen screen) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible).toList();
    }
    private static Button find(Screen screen,String key) {
        return buttons(screen).stream().filter(b->b.getMessage().getContents() instanceof TranslatableContents tr
                && tr.getKey().equals(key)).findFirst().orElseThrow(()->new AssertionError("missing "+key+" on "+screen));
    }
    private static void click(Screen screen,String key) {
        var button=find(screen,key);
        int x=button.getX()+button.getWidth()/2,y=button.getY()+button.getHeight()/2;
        expect(button.active && screen.mouseClicked(x,y,0),"click failed "+key);
        screen.mouseReleased(x,y,0);
    }
    private static void inspect(Screen screen, boolean disjoint) {
        var controls=buttons(screen);
        for (var a : controls) {
            expect(a.getX()>=0 && a.getRight()<=screen.width && a.getY()>=0 && a.getBottom()<=screen.height,
                    "outside "+screen+" "+a.getMessage());
            if (disjoint) for (var b : controls) if (a!=b)
                expect(a.getRight()<=b.getX() || b.getRight()<=a.getX() || a.getBottom()<=b.getY()
                        || b.getBottom()<=a.getY(),"overlap "+a.getMessage()+"/"+b.getMessage());
        }
    }
    private static void shot(Minecraft mc,String id) {
        var done=new CompletableFuture<Void>();
        pending=done;
        String name="audit52_"+id+"_"+mc.getLanguageManager().getSelected()+".png";
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                done.complete(null);
            else done.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }
    private static void rebind(InputConstants.Key key) {
        ClientKeys.JOURNAL.setKey(key);
        KeyMapping.resetMapping();
    }
    private static void inspectCatalog(Minecraft mc) {
        var rows=new java.util.ArrayList<String>();
        var registry=BuiltInRegistries.ITEM;
        for(var id:registry.keySet().stream().sorted().toList()) {
            if(!id.getNamespace().equals("the_ancient_souls")) continue;
            ItemStack stack=registry.get(id).getDefaultInstance();
            String title=stack.getHoverName().getString();
            expect(!title.isBlank() && !title.equals(stack.getDescriptionId()),"missing name "+id);
            var lines=Screen.getTooltipFromItem(mc,stack).stream().map(Component::getString).toList();
            for(String line:lines) expect(!line.contains("{key:") && !line.matches(".*%([0-9]+\\$)?s.*"),
                    "raw tooltip token "+id+" "+line);
            rows.add(id.getPath()+"\t"+title+"\t"+String.join(" | ",lines).replace('\n',' '));
        }
        expect(rows.size()>=690,"registry incomplete "+rows.size());
        String locale=mc.getLanguageManager().getSelected();
        try {
            java.nio.file.Files.write(mc.gameDirectory.toPath().resolve("audit52_items_"+locale+".tsv"),rows);
        } catch(java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        System.out.println("TAS_AUDIT52_ITEMS "+rows.size()+" "+locale);
    }
    public static boolean tick(Minecraft mc) {
        if (mc.player==null || mc.getOverlay()!=null) return false;
        expect(++age<1400,"audit52 timeout "+step+" "+mc.screen);
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if (++wait < (step==0 ? 24 : 6)) return false;
        Screen screen=mc.screen;
        if (step==1 && (screen!=null || !mc.player.getInventory().getItem(0).is(Potential.CRYSTAL.get()))) return false;
        wait=0;
        System.out.println("TAS_AUDIT52 step="+step+" "+(screen==null?"world":screen.getClass().getSimpleName()));
        if (step>=10 && step<10+2*ENTRIES.size()) {
            int index=(step-10)/2;
            if ((step++ & 1)==0) {
                expect(screen==journal,"return from "+(index-1));
                click(screen,J+ENTRIES.get(index));
            } else {
                expect(screen!=null && screen.getClass().getSimpleName().equals(SCREENS.get(index)),"route "+ENTRIES.get(index));
                if (index==5) {
                    var progress=(dev.theancientsouls.clienthud.PressureScreen)screen;
                    var strip=buttons(screen).stream().filter(b->b.getHeight()==16).toList();
                    expect(strip.size()==6,"incomplete stage strip");
                    for(int i=0;i<strip.size();i++) {
                        var b=strip.get(i);
                        for(int x:new int[]{b.getX(),b.getRight()-1}) {
                            expect(screen.mouseClicked(x,b.getY()+1,0) && progress.selectedStage()==i,"stage "+i+" at "+x);
                            screen.mouseReleased(x,b.getY()+1,0);
                        }
                        expect(!screen.mouseClicked(b.getRight(),b.getY()+1,0),"gap selects stage "+i);
                    }
                    expect(!Component.translatable("ui.the_ancient_souls.pressure.choose").getString().contains("{key:"),"raw key tokens");
                }
                if (index==9 && tab<2) {
                    click(screen,"workshop.the_ancient_souls."+(tab++==0 ? "weights" : "runes"));
                    step--;
                    return false;
                }
                if (index==5 || index==1 || index==10 || index==9) shot(mc,ENTRIES.get(index));
                if (!screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0)) screen.onClose();
            }
            return false;
        }
        switch(step++) {
            case 0 -> {
                var server=mc.getSingleplayerServer();
                var id=mc.player.getUUID();
                expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign world");
                pending=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    p.setGameMode(GameType.SURVIVAL);
                    p.getInventory().setItem(0,Potential.CRYSTAL.toStack());
                });
            }
            case 1 -> {
                inspectCatalog(mc);
                KeyMapping.click(ClientKeys.STATUS.getKey());
            }
            case 2 -> {
                expect(screen!=null && screen.getClass().getSimpleName().equals("StatusScreen"),"H mapping");
                body=screen;
                inspect(screen,true);
                shot(mc,"body");
            }
            case 3 -> click(body,H+"growth.open");
            case 4 -> click(body,H+"growth.choose");
            case 5 -> {
                var confirm=find(body,H+"growth.confirm");
                draft=confirm.getMessage().getString();
                body.resize(mc,body.width,body.height);
                expect(draft.equals(find(body,H+"growth.confirm").getMessage().getString()),"resize lost draft");
                click(body,J+"title");
            }
            case 6 -> {
                expect(screen.getClass().getSimpleName().equals("JournalScreen"),"nested journal");
                expect(screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0),"Esc from J");
            }
            case 7 -> {
                expect(screen==body && draft.equals(find(body,H+"growth.confirm").getMessage().getString()),"draft lost on return");
                shot(mc,"growth");
                body.onClose();
            }
            case 8 -> {
                expect(screen==null,"H did not close");
                original=ClientKeys.JOURNAL.getKey();
                String before=ClientKeys.journal().getString();
                var binding=Component.translatable("tooltip.the_ancient_souls.gear_swap",
                        Component.keybind("key.sneak"),Component.keybind("key.use"));
                expect(binding.getString().contains(ClientKeys.use().getString()),"server keybind ignored");
                rebind(InputConstants.UNKNOWN);
                String unbound=ClientKeys.journal().getString();
                expect(!unbound.isBlank() && !unbound.equals(before),"unbound key");
                rebind(InputConstants.Type.MOUSE.getOrCreate(4));
                String side=ClientKeys.journal().getString();
                expect(!side.equals(unbound) && !side.equals(before) && !KeyCaps.spoken(side).contains(side),"mouse 5");
                rebind(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_Y));
                String after=ClientKeys.journal().getString();
                expect(!after.equals(before) && !after.equalsIgnoreCase("y"),"rebound journal cap "+after);
                KeyMapping.click(ClientKeys.JOURNAL.getKey());
            }
            case 9 -> {
                expect(screen!=null && screen.getClass().getSimpleName().equals("JournalScreen"),"rebound J");
                journal=screen;
                inspect(screen,true);
                shot(mc,"journal");
            }
            case 32 -> {
                expect(screen==journal,"layout return");
                expect(screen.keyPressed(GLFW.GLFW_KEY_Y,0,0),"rebound close");
                rebind(original);
            }
            case 33 -> {
                expect(screen==null,"root did not close");
                mc.setScreen(new ItemsView());
            }
            case 34 -> shot(mc,"icons");
            case 35 -> {
                screen.onClose();
                System.out.println("TAS_AUDIT52_OK entries=11 resize=true return=true rebind=true size="+screen.width+"x"+screen.height);
                return true;
            }
            default -> throw new AssertionError("audit52 "+step);
        }
        return false;
    }

    private static final class ItemsView extends Screen {
        final ItemStack spear=Equipment.create("spear","bronze");
        final List<ItemStack> icons=List.of(("plant_fiber stone_blank short_grip long_shaft bone_short_grip bone_long_shaft "
                +"field_javelin modular_spear immortal_compass core_flint_shield core_dark_steel_shield core_netherite_shield "
                +"core_copper_shield core_bronze_shield copper_dagger_blade bronze_dagger_blade "
                +"radish_seeds pea_seeds tomato_seeds maize_seeds onion_seeds oat_seeds cabbage_seeds leek_seeds "
                +"fang_pendant prism_pendant blood_pendant cyclops_pendant radish_broth maize_stew pumpkin_soup hunter_stew").split(" "))
                .stream().map(id->BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls",id)).getDefaultInstance()).toList();

        ItemsView() {
            super(Component.empty());
            expect(!spear.isEmpty() && icons.stream().noneMatch(ItemStack::isEmpty),"missing item fixture");
        }
        @Override public void render(GuiGraphics g,int x,int y,float partial) {
            g.fill(0,0,width,height,0xff253040);
            int l=width/2-144, t=height/2-106;
            for(int i=0;i<icons.size();i++) {
                int px=l+(i%8)*18,py=t+i/8*18;
                g.fill(px,py,px+17,py+17,0xff8b8b8b);
                g.renderItem(icons.get(i),px+1,py+1);
            }
            g.drawString(font,Component.translatable("key.the_ancient_souls.journal").append("  ").append(ClientKeys.journal()),l,t+83,0xffffffff);
            g.drawString(font,KeyCaps.chord(KeyCaps.fixed("shift"),KeyCaps.fixed("left")),l,t+101,0xffffffff);
            g.drawString(font,KeyCaps.chord(KeyCaps.fixed("ctrl"),KeyCaps.fixed("wheel")),l,t+119,0xffffffff);
            g.renderItem(spear,l+105,t+85);
            g.renderTooltip(font,spear,l+136,t+17);
        }
    }
}
