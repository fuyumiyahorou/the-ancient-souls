package dev.theancientsouls.clienthud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Shared styling for client screens. All sprites resolve through the player's current resource pack. */
public final class Panels {
    private static final java.util.regex.Pattern VALUE=java.util.regex.Pattern.compile("[-+0-9.,% /:×°]+");
    public static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    public static final ResourceLocation SLOT = ResourceLocation.withDefaultNamespace("container/slot");
    public static final int GOLD = 0xffdc85, AQUA = 0x91edff, MUTED = 0xcacaca;
    public static final int GREEN = 0xb2ffac, RED = 0xff9988;

    private Panels() {}

    /** A recessed vanilla-style gauge. Keep a pixel free until the threshold is actually met. */
    public static void meter(GuiGraphics g, int x, int y, int width, int height, double fraction, int color) {
        if (width <= 0 || height <= 0) return;
        int pad = height >= 3 && width >= 3 ? 1 : 0;
        if (pad != 0) g.fill(x, y, x + width, y + height, 0xff131313);
        int inner = width - pad * 2;
        int start = x + pad, top = y + pad, end = y + height - pad;
        g.fill(start, top, start + inner, end, 0xff484848);
        if (!(fraction > 0)) return;
        int pixels = fraction >= 1 ? inner : Math.clamp(Math.round(fraction * inner), 1, Math.max(1, inner - 1));
        g.fill(start, top, start + pixels, end, color | 0xff000000);
        if (end - top >= 3) g.fill(start, top, start + pixels, top + 1, 0x42ffffff);
    }

    /** Draw discrete ranks. Distribute rounding error so the last pip ends exactly at width. */
    public static void pips(GuiGraphics g, int x, int y, int width, int height, int filled, int total, int color) {
        if (total <= 0 || width <= 0 || height <= 0) return;
        if (total > width / 2) {
            meter(g, x, y, width, height, (double) filled / total, color);
            return;
        }
        for (int i = 0; i < total; i++) {
            int left = (width + 1) * i / total;
            int right = (width + 1) * (i + 1) / total - 1;
            meter(g, x + left, y, right - left, height, i < filled ? 1 : 0, color);
        }
    }

    public static void inset(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x+w, y+h, 0xff202020);
        g.fill(x, y, x+w, y+1, 0xff111111);
        g.fill(x, y+h-1, x+w, y+h, 0xff555555);
    }

    public static void label(GuiGraphics g, Font font, String text, int x, int y, int width, int color) {
        label(g, font, text, x, y, width, color, true);
    }

    // Preserve digit-bearing values. For prose, never stretch a long name into an illegible sliver.
    public static void label(GuiGraphics g, Font font, String text, int x, int y, int width, int color, boolean shadow) {
        if (width <= 0 || text.isEmpty()) return;
        int length = font.width(text);
        if (length <= width) {
            g.drawString(font, text, x, y, color, shadow);
            return;
        }
        int limit=width*100/85;
        if (length>limit && !VALUE.matcher(text).matches()) {
            String suffix="…";
            if (font.width(suffix)>width) return;
            text=font.plainSubstrByWidth(text,limit-font.width(suffix))+suffix;
            length=font.width(text);
        }
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(Math.min(1f,(float)width / length), 1, 1);
        g.drawString(font, text, 0, 0, color, shadow);
        pose.popPose();
    }

    public static void centered(GuiGraphics g, Font font, String text, int centerX, int y, int width, int color) {
        centered(g, font, text, centerX, y, width, color, true);
    }

    public static void centered(GuiGraphics g, Font font, String text, int centerX, int y, int width, int color, boolean shadow) {
        label(g, font, text, centerX - Math.min(width, font.width(text)) / 2, y, width, color, shadow);
    }
}
