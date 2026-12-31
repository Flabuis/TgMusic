package com.flabuis.tgmusic.mc;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** Small drawing helpers: easing, colors, a line of lyrics, rounded boxes and the player icons. */
final class Draw {
    static final int SUNG = 0xFFFFFF;
    static final int UNSUNG = 0xA8A8A8;

    private Draw() {}

    static float clamp01(float t) {
        return t < 0 ? 0 : Math.min(t, 1);
    }

    static float easeOutCubic(float t) {
        t = clamp01(t);
        float u = 1 - t;
        return 1 - u * u * u;
    }

    /** Overshoots a little and settles: the "pop" of a line flying in. */
    static float easeOutBack(float t) {
        t = clamp01(t);
        float c1 = 1.70158f;
        float c3 = c1 + 1;
        float u = t - 1;
        return 1 + c3 * u * u * u + c1 * u * u;
    }

    static int alpha(int rgb, float a) {
        return Math.round(clamp01(a) * 255) << 24 | rgb & 0xFFFFFF;
    }

    /** Mixes [rgb] towards [to] by [k] (0..1). */
    static int mix(int rgb, int to, float k) {
        int r = Math.round(((rgb >> 16) & 255) * (1 - k) + ((to >> 16) & 255) * k);
        int g = Math.round(((rgb >> 8) & 255) * (1 - k) + ((to >> 8) & 255) * k);
        int b = Math.round((rgb & 255) * (1 - k) + (to & 255) * k);
        return (r << 16) | (g << 8) | b;
    }

    /**
     * One line of lyrics, centered at x with the top of the letters at y.
     * The first [progress] share of the letters is white over [rgb]: the part already sung.
     * The letters have a thin dark outline, like on a glowing sign: a plain shadow
     * is not enough to read them on snow or against the sky.
     */
    static void lyric(GuiGraphics g, Font font, String text, float x, float y, float scale, int rgb, float a, float progress) {
        int color = alpha(rgb, a);
        if (color >>> 24 < 4) return; // the font takes such a low alpha for "opaque"
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(scale, scale, 1);
        int left = -font.width(text) / 2;
        // Eight copies of the text make the outline and add up, so it has to fade faster than the letters.
        int outline = alpha(0x101014, a * a * 0.8f);
        if (outline >>> 24 >= 4) {
            font.drawInBatch8xOutline(FormattedCharSequence.forward(text, Style.EMPTY), left, 0, color, outline,
                    pose.last().pose(), g.bufferSource(), LightTexture.FULL_BRIGHT);
            g.flush();
        } else {
            g.drawString(font, text, left, 0, color, false);
        }
        int sung = Math.min(text.length(), Math.round(text.length() * progress));
        if (sung > 0) {
            pose.translate(0, 0, 1);
            g.drawString(font, text.substring(0, sung), left, 0, alpha(SUNG, a), false);
        }
        pose.popPose();
    }

    /** A box with 1px cut corners: reads as rounded at Minecraft's pixel size. */
    static void box(GuiGraphics g, int x0, int y0, int x1, int y1, int argb) {
        g.fill(x0 + 1, y0, x1 - 1, y0 + 1, argb);
        g.fill(x0, y0 + 1, x1, y1 - 1, argb);
        g.fill(x0 + 1, y1 - 1, x1 - 1, y1, argb);
    }

    /** Triangle pointing right, [w] wide and [h] tall, top-left at x, y. */
    static void play(GuiGraphics g, int x, int y, int w, int h, int argb) {
        for (int c = 0; c < w; c++) {
            float half = (w - c) * h / (2f * w);
            int top = Math.round(y + h / 2f - half);
            int bottom = Math.round(y + h / 2f + half);
            if (bottom > top) g.fill(x + c, top, x + c + 1, bottom, argb);
        }
    }

    /** Triangle pointing left. */
    static void playLeft(GuiGraphics g, int x, int y, int w, int h, int argb) {
        for (int c = 0; c < w; c++) {
            float half = (c + 1) * h / (2f * w);
            int top = Math.round(y + h / 2f - half);
            int bottom = Math.round(y + h / 2f + half);
            if (bottom > top) g.fill(x + c, top, x + c + 1, bottom, argb);
        }
    }

    static void pause(GuiGraphics g, int x, int y, int h, int argb) {
        g.fill(x, y, x + 3, y + h, argb);
        g.fill(x + 5, y, x + 8, y + h, argb);
    }

    static void next(GuiGraphics g, int x, int y, int h, int argb) {
        play(g, x, y, 6, h, argb);
        g.fill(x + 6, y, x + 8, y + h, argb);
    }

    static void previous(GuiGraphics g, int x, int y, int h, int argb) {
        g.fill(x, y, x + 2, y + h, argb);
        playLeft(g, x + 2, y, 6, h, argb);
    }

    static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }
}
