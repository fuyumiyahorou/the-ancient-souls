package dev.theancientsouls.clienthud;

import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.equipment.LocalArmor;
import java.math.BigDecimal;
import java.math.RoundingMode;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

/** A read-only companion to the treatment and allocation pages. */
final class DefenseDetailsScreen extends Screen {
    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final int WIDTH = 304, HEIGHT = 230;
    private final StatusScreen parent;
    private final LocalPlayer owner;
    private final Row[] rows = new Row[SLOTS.length];
    private int left, top, selected = -1;
    private VitalSnapshot vitals;

    DefenseDetailsScreen(StatusScreen parent, LocalPlayer owner) {
        super(text("title"));
        this.parent = parent;
        this.owner = owner;
    }

    private static Component text(String key, Object... args) {
        return SurvivalHud.label("defense." + key, args);
    }

    @Override protected void init() {
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        for (int i = 0; i < SLOTS.length; i++) {
            rows[i] = addRenderableWidget(new Row(i));
            if (selected < 0 && !owner.getItemBySlot(SLOTS[i]).isEmpty()) selected = i;
        }
        if (selected < 0) selected = 0;
        addRenderableWidget(new ReadingButton(left + 10, top + 5, 60, 17, CommonComponents.GUI_BACK, b -> onClose()));
        refresh();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void tick() {
        if (minecraft.player != owner || !owner.isAlive() || owner.isRemoved()
                || owner.isSpectator() || minecraft.getConnection() == null) minecraft.setScreen(null);
        else refresh();
    }

    private void refresh() {
        vitals = VitalSnapshot.read(owner);
        for (var row : rows) row.refresh();
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static String health(double value) {
        if (value > 0 && value < .01) return "<0.01";
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
    }

    private static String wear(ItemStack stack) {
        int max = stack.getMaxDamage();
        return max <= 0 ? "—" : Math.max(0, max - stack.getDamageValue()) + "/" + max;
    }

    private final class Row extends Button {
        private final int index;
        private final EquipmentSlot slot;
        private ItemStack stack;
        private LocalArmor.Contribution stats;
        private String armor, toughness, resistance, durability, status, frame, lining;
        private boolean warning;

        Row(int i) {
            super(left + 10, top + 58 + i * 22, 284, 20, text(SLOTS[i].getName()),
                    b -> DefenseDetailsScreen.this.selected = i, DEFAULT_NARRATION);
            index = i;
            slot = SLOTS[i];
        }

        void refresh() {
            var current = owner.getItemBySlot(slot);
            var contribution = vitals.contribution(slot);
            if (stats != null && stats.equals(contribution) && ItemStack.matches(stack, current)) return;
            // Only inspect detached components when this slot or its effective protection changed.
            stack = current.copy();
            stats = contribution;
            armor = number((stats.plate() + stats.lining()) * (stats.efficiency() / 100f));
            toughness = number(stats.toughness());
            resistance = number(stats.knockback() * 100) + "%";
            durability = wear(stack);
            frame = lining = null;
            String state = condition();
            warning = !state.equals("active") && !state.equals("empty");
            status = text(state).getString();
            var message = text(slot.getName()).copy().append(" ").append(status);
            if (!stack.isEmpty()) message.append(" ").append(stack.getHoverName())
                    .append(" ").append(text("armor")).append(" " + armor)
                    .append(" ").append(text("toughness")).append(" " + toughness)
                    .append(" ").append(text("kb", resistance))
                    .append(" ").append(text("durability")).append(" " + durability);
            setMessage(message);
        }

        private String condition() {
            if (stack.isEmpty()) return "empty";
            if (GearPolicy.disabled(stack)) return "disabled";
            if (!(stack.getItem() instanceof ArmorItem item) || item.getEquipmentSlot() != slot) return "inactive";
            if (!Fittings.fitted(stack)) {
                if (Equipment.inactive(stack)) return "worn";
                return stats.plate() == 0 && stats.toughness() == 0 && stats.knockback() == 0 ? "inactive" : "active";
            }
            var parts = Equipment.parts(stack);
            if (parts.size() != 3 || ArmorSets.piece(stack).material().isEmpty()) return "invalid";
            frame = wear(parts.get(1));
            lining = wear(parts.get(2));
            if (stats.coreBroken()) return "broken";
            if (Equipment.inactive(parts.get(1))) return stats.liningBroken() ? "both" : "connector";
            return stats.liningBroken() ? "lining" : "active";
        }

        @Override public void renderString(GuiGraphics g, Font f, int color) {
            int x = getX(), y = getY();
            if (selected == index) g.fill(x + 1, y + 1, x + 3, y + 19, 0xffffdc85);
            if (!stack.isEmpty()) g.renderItem(stack, x + 5, y + 2);
            int tint = warning ? Panels.RED : stats.efficiency() < 100 ? Panels.GOLD : color;
            Panels.label(g, f, text(slot.getName()).getString(), x + 23, y + 6, 33, tint);
            columns(g, y + 6, armor, toughness, resistance, durability, stack.isEmpty() ? Panels.MUTED : tint);
        }
    }

    private void columns(GuiGraphics g, int y, String armor, String toughness, String kb, String wear, int color) {
        Panels.centered(g, font, armor, left + 84, y, 34, color);
        Panels.centered(g, font, toughness, left + 133, y, 59, color);
        Panels.centered(g, font, kb, left + 194, y, 56, color);
        Panels.centered(g, font, wear, left + 258, y, 65, color);
    }

    private void details(GuiGraphics g, Row row) {
        Panels.inset(g, left + 10, top + 147, 284, 48);
        if (row.stack.isEmpty()) {
            line(g, text("empty"), 152, 278, Panels.GOLD);
            line(g, text("emptyHint"), 166, 278, 0xffffff);
            line(g, text("hover"), 180, 278, Panels.MUTED);
            return;
        }
        Panels.label(g, font, row.stack.getHoverName().getString(), left + 15, top + 151, 143, Panels.AQUA);
        Panels.label(g, font, row.status, left + 161, top + 151, 129, row.warning ? Panels.RED : Panels.GREEN);
        var c = row.stats;
        line(g, text("plate", c.plate(), c.lining()), 162, 142, 0xffffff);
        Panels.label(g, font, text("kb", row.resistance).getString(), left + 161, top + 162, 129, 0xffffff);
        if (row.frame != null) {
            line(g, text("frameWear", row.frame), 173, 142, Panels.MUTED);
            Panels.label(g, font, text("liningWear", row.lining).getString(), left + 161, top + 173, 129, Panels.MUTED);
            if (c.efficiency() < 100) line(g, text("loss", (100 - c.efficiency()) + "%"), 184, 276, Panels.GOLD);
            else if (!c.coreBroken()) line(g, text("skill"), 184, 276, Panels.GREEN);
        } else if (!row.warning) line(g, text("external"), 178, 276, Panels.MUTED);
    }

    private void line(GuiGraphics g, Component label, int y, int space, int color) {
        Panels.label(g, font, label.getString(), left + 15, top + y, space, color);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        super.renderBackground(g, mx, my, tick);
        g.blitSprite(Panels.PANEL, left, top, WIDTH, HEIGHT);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        if (minecraft.getLastInputType().isKeyboard() && getFocused() instanceof Row focus) selected = focus.index;
        super.render(g, mx, my, tick);
        Panels.centered(g, font, text("armor").getString() + " " + number(vitals.armor()), left + 123, top + 10, 96, Panels.GOLD);
        Panels.centered(g, font, text("toughness").getString() + " " + number(vitals.toughness()), left + 233, top + 10, 122, Panels.AQUA);
        Panels.inset(g, left + 10, top + 25, 284, 17);
        line(g, text("health"), 29, 38, Panels.RED);
        Panels.label(g, font, health(vitals.health()) + "/" + health(vitals.maximum()), left + 54, top + 29, 132, 0xffffff);
        Panels.label(g, font, text("souls").getString(), left + 189, top + 29, 34, Panels.AQUA);
        Panels.label(g, font, Integer.toString(vitals.souls()), left + 225, top + 29, 65, 0xffffff);
        line(g, text("slot"), 46, 48, Panels.MUTED);
        columns(g, top + 46, text("armor").getString(), text("toughness").getString(),
                text("resist").getString(), text("durability").getString(), Panels.MUTED);
        details(g, rows[selected]);
        line(g, text("local"), 200, 276, 0xffffff);
        line(g, text("impact"), 212, 276, Panels.MUTED);
        for (var row : rows) {
            if (!row.stack.isEmpty() && row.isMouseOver(mx, my) && mx < row.getX() + 22)
                g.renderTooltip(font, row.stack, mx, my);
        }
    }
}
