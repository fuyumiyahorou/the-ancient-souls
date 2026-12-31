package dev.theancientsouls.check;

import dev.theancientsouls.enchant.RuneTooltip;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.PartGrades;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.client.ClientHooks;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.equipment.EquipmentTemplate.*;

/** Real stack gathering, wrapping, drawing and Ctrl+wheel. No OS input or persisted controls. */
final class Gear52Check extends Screen {
    private static int step, wait, age;
    private static CompletableFuture<Void> pending;
    private final ItemStack spear=Equipment.create("spear","iron");
    private final ItemStack sword=sample(SWORD);
    private final List<ItemStack> armor=List.of(sample(HELMET),sample(CHESTPLATE),sample(LEGGINGS),sample(BOOTS),
            sample(HEAVY_HELMET),sample(HEAVY_CHESTPLATE),sample(HEAVY_LEGGINGS),sample(HEAVY_BOOTS));
    private ItemStack item=spear;

    private static ItemStack sample(EquipmentTemplate type) {
        var parts=new ArrayList<ItemStack>();
        for (int i=0;i<type.size();++i)
            parts.add(type.options(i).stream().max(Comparator.comparingInt(PartGrades::grade)).orElseThrow());
        var result=type.assemble(parts);
        expect(!result.isEmpty() && EquipmentTemplate.forStack(result)==type,"missing "+type);
        return result;
    }

    private Gear52Check(Minecraft mc) {
        super(Component.literal("Gear"));
        var registry=mc.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (var id:List.of(Enchantments.SHARPNESS,Enchantments.LOOTING,Enchantments.FIRE_ASPECT,
                Enchantments.UNBREAKING,Enchantments.MENDING,Enchantments.KNOCKBACK,Enchantments.SWEEPING_EDGE)) {
            var rune=registry.getHolderOrThrow(id);
            sword.enchant(rune,rune.value().getMaxLevel());
        }
    }

    @Override public void render(GuiGraphics g,int x,int y,float partial) {
        g.fill(0,0,width,height,0xff242d36);
        for (int i=0;i<armor.size();i++) {
            int px=4+(i%4)*19,py=8+(i/4)*19;
            g.fill(px,py,px+18,py+18,0xffacacac);
            g.renderItem(armor.get(i),px+1,py+1);
        }
        g.renderItem(item,61,59);
        g.renderTooltip(font,item,81,62);
    }

    private static Object state(String name) throws ReflectiveOperationException {
        var field=RuneTooltip.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void scroll(Minecraft mc) throws ReflectiveOperationException {
        var mouse=mc.mouseHandler;
        var x=MouseHandler.class.getDeclaredField("xpos");
        var y=MouseHandler.class.getDeclaredField("ypos");
        x.setAccessible(true);
        y.setAccessible(true);
        double oldX=mouse.xpos(),oldY=mouse.ypos();
        var window=mc.getWindow();
        try {
            x.setDouble(mouse,81.25*window.getScreenWidth()/window.getGuiScaledWidth());
            y.setDouble(mouse,62.25*window.getScreenHeight()/window.getGuiScaledHeight());
            TestModifiers.ctrl=true;
            expect(ClientHooks.onScreenMouseScrollPre(mouse,mc.screen,0,-1),"Ctrl+wheel not consumed");
        } finally {
            TestModifiers.ctrl=false;
            x.setDouble(mouse,oldX);
            y.setDouble(mouse,oldY);
        }
    }

    private static void shot(Minecraft mc,String id) {
        var done=new CompletableFuture<Void>();
        pending=done;
        Screenshot.grab(mc.gameDirectory,"gear52_"+id+"_"+mc.getLanguageManager().getSelected()+".png",
                mc.getMainRenderTarget(),msg->{
                    if (msg.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                        done.complete(null);
                    else done.completeExceptionally(new IllegalStateException(msg.getString()));
                });
    }

    static boolean tick(Minecraft mc) {
        if (mc.player==null || mc.getOverlay()!=null || mc.player.tickCount<15) return false;
        expect(++age<600,"gear52 timeout "+step);
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if (++wait<6) return false;
        wait=0;
        if (step==0) {
            if (mc.screen!=null) return false;
            mc.options.guiScale().set(2);
            mc.getWindow().setWindowed(640,480);
            mc.resizeDisplay();
            mc.setScreen(new Gear52Check(mc));
            step++;
            return false;
        }
        var screen=(Gear52Check)mc.screen;
        expect(screen.width==320 && screen.height==240,"expected 320x240");
        try {
            switch (step++) {
                case 1 -> {
                    shot(mc,"spear");
                    screen.item=screen.sword;
                    TestModifiers.shift=true;
                }
                case 2 -> {
                    expect(Screen.hasShiftDown() && (boolean)state("scrolling") && (int)state("start")==0,"no long tip");
                    shot(mc,"top");
                }
                case 3 -> {
                    int before=(int)state("start"),last=(int)state("last");
                    if (before<last) {
                        scroll(mc);
                        expect((int)state("start")==Math.min(last,before+3),"wrong scroll increment");
                        step--;
                        wait=4;
                    } else {
                        expect(last>0,"never scrolled");
                        shot(mc,"end");
                        System.out.println("TAS_GEAR52_SCROLL last="+last);
                        TestModifiers.shift=false;
                        screen.item=screen.armor.get(1);
                    }
                }
                case 4 -> {
                    shot(mc,"light");
                    screen.item=screen.armor.get(5);
                }
                case 5 -> shot(mc,"heavy");
                case 6 -> {
                    screen.onClose();
                    System.out.println("TAS_GEAR52_OK armor=8 size=320x240");
                    return true;
                }
                default -> throw new AssertionError("gear52 unexpected state");
            }
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
        return false;
    }
}
