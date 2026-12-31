package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.GearTooltip;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.enchant.Enchanting.text;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RuneTooltip {
    private RuneTooltip() {}

    static String shortName(Holder<Enchantment> key) {
        String name = key.value().description().getString();
        String prefix = RuneTiers.label(key).getString()+" · ";
        return name.startsWith(prefix) ? name.substring(prefix.length()) : name;
    }

    static int color(String tier) {
        return switch (tier) {
            case RuneTiers.ADVANCED -> 0x91edff;
            case RuneTiers.PINNACLE -> 0xffdc85;
            default -> 0xffffff;
        };
    }

    static Component detail(Holder<Enchantment> key, EnchantmentGrid.Piece piece) {
        var shape = Component.translatable("workshop."+MOD_ID+"."+piece.name().toLowerCase(Locale.ROOT));
        return text("tier.detail",RuneTiers.label(key),shape,piece.cells.length,Enchanting.cap(key));
    }

    @SubscribeEvent
    public static void describe(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var values = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        if (values.isEmpty()) return;
        var lines = event.getToolTip();
        var layout = Enchanting.isPart(stack) ? EnchantmentGrid.layout(stack,values) : null;
        for (var entry : values.entrySet()) {
            var key = entry.getKey();
            int index = lines.indexOf(Enchantment.getFullname(key,entry.getIntValue()));
            if (index<0) continue; // Respect hidden tooltips.
            var piece = EnchantmentGrid.existing(key,layout==null ? 0 : layout.getOrDefault(key,0));
            lines.add(index+1,detail(key,piece).copy().withStyle(ChatFormatting.GRAY));
        }
    }

    // NeoForge wraps lines after ItemTooltipEvent. Scroll the final measured components,
    // including other mods' lines, only when a gear tooltip no longer fits on screen.
    private static ItemStack hovered = ItemStack.EMPTY;
    private static int start, last, mouseX, mouseY, screenWidth, screenHeight;
    private static boolean scrolling, expanded;

    @SubscribeEvent public static void frame(ScreenEvent.Render.Pre event) {
        if (!scrolling) hovered=ItemStack.EMPTY;
        scrolling=false;
    }

    @SubscribeEvent public static void scroll(ScreenEvent.MouseScrolled.Pre event) {
        if (!scrolling || !Screen.hasControlDown() || event.getScrollDeltaY()==0
                || Math.abs(event.getMouseX()-mouseX)>2 || Math.abs(event.getMouseY()-mouseY)>2) return;
        start=Math.clamp(start-(int)Math.signum(event.getScrollDeltaY())*3,0,last);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tallTooltip(RenderTooltipEvent.Pre event) {
        var stack=event.getItemStack();
        if (!GearTooltip.applies(stack)) return;
        var lines=event.getComponents();
        int total=0;
        for (var line:lines) total+=line.getHeight();
        if (total+18<=event.getScreenHeight()) {
            hovered=ItemStack.EMPTY;
            return;
        }
        var g=event.getGraphics();
        var font=event.getFont();
        int room=event.getScreenHeight()-32;
        if (room<20 || lines.isEmpty()) return;
        last=lines.size();
        int remaining=room;
        while (last>0 && lines.get(last-1).getHeight()<=remaining)
            remaining-=lines.get(--last).getHeight();
        if (last==lines.size()) return;
        if (!ItemStack.matches(hovered,stack) || expanded!=Screen.hasShiftDown()
                || screenWidth!=event.getScreenWidth() || screenHeight!=event.getScreenHeight()
                || Math.abs(event.getX()-mouseX)>2 || Math.abs(event.getY()-mouseY)>2) {
            hovered=stack.copy();
            screenWidth=event.getScreenWidth();
            screenHeight=event.getScreenHeight();
            expanded=Screen.hasShiftDown();
            start=0;
        }
        start=Math.min(start,last);
        int end=start, height=0, width=0;
        while (end<lines.size() && height+lines.get(end).getHeight()<=room) {
            var line=lines.get(end++);
            height+=line.getHeight();
            width=Math.max(width,line.getWidth(font));
        }
        if (end==start) return;
        var footer=text("tier.scroll",start+1,end,lines.size());
        width=Math.max(width,font.width(footer));
        mouseX=event.getX();
        mouseY=event.getY();
        scrolling=true;
        var pos=event.getTooltipPositioner().positionTooltip(event.getScreenWidth(),event.getScreenHeight(),
                mouseX,mouseY,width,height+14);
        int x=Math.clamp(pos.x(),6,Math.max(6,event.getScreenWidth()-width-6));
        int y=Math.clamp(pos.y(),6,event.getScreenHeight()-height-20);
        event.setCanceled(true);
        g.pose().pushPose();
        TooltipRenderUtil.renderTooltipBackground(g,x,y,width,height+14,400);
        g.pose().translate(0,0,400);
        for (int i=start;i<end;i++) {
            var line=lines.get(i);
            line.renderText(font,x,y,g.pose().last().pose(),g.bufferSource());
            line.renderImage(font,x,y,g);
            y+=line.getHeight();
        }
        g.drawString(font,footer,x,y+3,0x91edff);
        g.pose().popPose();
    }
}
