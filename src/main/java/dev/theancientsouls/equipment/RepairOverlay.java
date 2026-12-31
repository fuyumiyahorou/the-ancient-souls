package dev.theancientsouls.equipment;

import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.equipment.AnvilRepairs.Quote;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;

/** A compact extension above the vanilla anvil. At 320x240 the top margin is 37 pixels. */
public final class RepairOverlay {
    private static final int WIDTH = 176, HEIGHT = 33, GAP = 2;
    private final AnvilMenu menu;
    private final Font font;
    private final int x, y, hintWidth;
    private final Button next;
    private Quote shown;
    private Component role;
    private ItemStack checked = ItemStack.EMPTY;
    private boolean whole;

    public RepairOverlay(AnvilMenu menu, Font font, int left, int top, Component inventoryTitle) {
        this.menu = menu;
        this.font = font;
        x = left;
        y = top - HEIGHT - GAP;
        // Inventory starts at 8. Reserve a 4 px gap, 2 px of fee backing and the 10 px right margin.
        hintWidth = WIDTH - 8 - font.width(inventoryTitle) - 4 - 2 - 10;
        next = Button.builder(Component.empty(), b -> cycle())
            .bounds(x + 132, y + 6, 38, 20).tooltip(Tooltip.create(text("next"))).build();
        next.visible = false;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("repair.the_ancient_souls." + key, args);
    }

    public Button button() { return next; }

    public boolean contains(double mouseX, double mouseY) {
        return shown != null && mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + HEIGHT + GAP;
    }

    private void cycle() {
        var client = Minecraft.getInstance();
        if (client.gameMode == null || client.player == null || client.player.containerMenu != menu
                || !menu.getCarried().isEmpty() || shown == null || shown.index() != RepairSelection.selected(menu)) return;
        List<Quote> choices = RepairSelection.options(menu);
        for (int i = 0; i < choices.size() && choices.size() > 1; i++) {
            if (choices.get(i) == shown) {
                int target = choices.get((i + 1) % choices.size()).index();
                client.gameMode.handleInventoryButtonClick(menu.containerId, RepairSelection.BUTTON + target);
                return;
            }
        }
    }

    private void refresh(ItemStack input) {
        var selected = RepairSelection.selected(menu);
        var choices = RepairSelection.options(menu);
        for (int i = 0; i < choices.size(); i++) {
            var quote = choices.get(i);
            if (quote.index() != selected) continue;
            if (quote != shown) {
                shown = quote;
                role = EquipmentTemplate.partName(input, quote.index());
                next.setMessage(Component.literal((i + 1) + "/" + choices.size() + (choices.size() > 1 ? " >" : "")));
            }
            next.visible = true;
            next.active = choices.size() > 1 && menu.getCarried().isEmpty();
            return;
        }
        shown = null;
        next.visible = false;
    }

    public void draw(GuiGraphics graphics) {
        var input = menu.getSlot(0).getItem();
        var supply = menu.getSlot(1).getItem();
        refresh(input);
        if (shown == null) {
            if (!AnvilRepairs.accepts(input) || (!supply.isEmpty() && !RepairSelection.repairPair(input, supply))) return;
            // No matching quote. Distinguish pristine gear from a mismatched material once per input.
            if (!ItemStack.matches(input, checked)) {
                checked = input.copy();
                whole = AnvilRepairs.options(input, ItemStack.EMPTY).isEmpty();
            }
            hint(graphics, text(whole ? "full" : "wrong"), whole ? Panels.GREEN : Panels.RED);
            return;
        }
        graphics.blitSprite(Panels.PANEL, x, y, WIDTH, HEIGHT);
        graphics.blitSprite(Panels.SLOT, x + 6, y + 7, 18, 18);
        graphics.renderItem(shown.part(), x + 7, y + 8);
        graphics.renderItemDecorations(font, shown.part(), x + 7, y + 8);
        int gain=shown.after()-shown.before();
        int gainWidth=gain>0 ? Math.min(33,font.width("+"+gain)) : 0;
        Panels.label(graphics, font, role.getString(), x + 29, y + 4, 75-gainWidth, Panels.GOLD);
        if (gain>0) Panels.label(graphics,font,"+"+gain,x+107-gainWidth,y+4,gainWidth,Panels.GREEN);
        int barX=x+29, barY=y+14;
        int after=shown.after()==shown.max()?76:Math.clamp(Math.round(76.0*shown.after()/shown.max()),1,75);
        Panels.meter(graphics,barX,barY,78,4,(double)shown.after()/shown.max(),0xffa4db75);
        // Blue is retained durability, green is the gain quoted for this part only.
        if (shown.before()>0) {
            int old=Math.clamp(Math.round(76.0*shown.before()/shown.max()),1,gain>0 ? Math.max(1,after-1) : after);
            graphics.fill(barX+1,barY+1,barX+1+old,barY+3,0xff77c5e5);
        }
        Panels.label(graphics, font, durability(shown), x + 29, y + 19, 78,
            shown.units() > 0 ? Panels.GREEN : shown.before() == 0 ? Panels.RED : Panels.MUTED);
        graphics.blitSprite(Panels.SLOT, x + 109, y + 7, 18, 18);
        graphics.renderItem(shown.material(), x + 110, y + 8);
        if (shown.units() > 0) {
            graphics.renderItemDecorations(font, shown.material(), x + 110, y + 8, Integer.toString(shown.units()));
            if (menu.getSlot(2).hasItem()) hint(graphics, text("free"), Panels.GREEN);
        } else {
            hint(graphics, text("supply", shown.material().getHoverName()), Panels.AQUA);
        }
    }

    private static String durability(Quote quote) {
        String change = quote.units() > 0 ? "→" + quote.after() : "";
        return quote.before() + change + "/" + quote.max();
    }

    /** The inventory title shares this row. Shorten the wording, never the experience amount. */
    public MutableComponent feeLabel(MutableComponent label) {
        int cost = menu.getCost();
        var input = menu.getSlot(0).getItem();
        var supply = menu.getSlot(1).getItem();
        if (cost == 1 && AnvilRepairs.accepts(input)
                && (supply.isEmpty() || RepairSelection.repairPair(input, supply))) {
            label = Component.translatable("repair.the_ancient_souls.rename", cost);
        }
        if (font.width(label) <= hintWidth) return label;
        var compact = Component.translatable("runes.the_ancient_souls.ui.price", cost);
        return font.width(compact) <= hintWidth ? compact : Component.literal(Integer.toString(cost));
    }

    /** Share vanilla's cost line only if the anvil is not already displaying a rename fee. */
    private void hint(GuiGraphics graphics, Component text, int color) {
        if (hintWidth < 18 || menu.getCost() > 0 && menu.getSlot(2).hasItem()) return;
        String label = text.getString();
        int right = x + WIDTH - 10;
        int left = right - Math.min(hintWidth, font.width(label));
        int top = y + HEIGHT + GAP + 69;
        graphics.fill(left - 2, top - 2, right + 2, top + 10, 0x7e000000);
        Panels.label(graphics, font, label, left, top, hintWidth, color);
    }

    public void tooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!contains(mouseX, mouseY) || !menu.getCarried().isEmpty()) return;
        if (mouseX < x + 108) {
            var detail=Component.literal(durability(shown));
            if (shown.after()>shown.before()) detail.append("  +"+(shown.after()-shown.before()));
            graphics.renderComponentTooltip(font,List.of(shown.part().getHoverName(),detail),mouseX,mouseY);
        } else if (mouseX < x + 131) {
            var material = shown.material().getHoverName();
            var needed = shown.units() > 0 ? material.copy().append(" × " + shown.units()) : material;
            graphics.renderTooltip(font, text("supply", needed), mouseX, mouseY);
        }
    }
}
