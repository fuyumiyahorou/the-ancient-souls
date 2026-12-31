package dev.theancientsouls.clienthud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Vanilla frame and input with two lines when a wide font would scroll a short caption. */
final class ReadingButton extends Button {
    private Tooltip overflow;
    ReadingButton(int x, int y, int width, int height, Component text, OnPress action) {
        super(x, y, width, height, text, action, DEFAULT_NARRATION);
    }

    @Override public void renderString(GuiGraphics g, Font font, int color) {
        int available = getWidth() - 6;
        int center = getX() + getWidth() / 2;
        if (font.width(getMessage()) > available) {
            var lines = font.split(getMessage(), available);
            if (lines.size() == 2 && getHeight() >= 2*font.lineHeight+2) {
                if (overflow!=null && getTooltip()==overflow) setTooltip(null);
                for (int i = 0; i < 2; ++i)
                    g.drawString(font, lines.get(i), center - font.width(lines.get(i)) / 2,
                            getY() + getHeight()/2 + (i-1)*font.lineHeight, color);
                return;
            }
            if (getTooltip()==null) setTooltip(overflow=Tooltip.create(getMessage()));
        } else if (overflow!=null && getTooltip()==overflow) setTooltip(null);
        Panels.centered(g, font, getMessage().getString(), center, getY() + (getHeight() - 8) / 2, available, color);
    }

    @Override public void setMessage(Component message) {
        if (overflow!=null && getTooltip()==overflow) setTooltip(null);
        super.setMessage(message);
    }
}
