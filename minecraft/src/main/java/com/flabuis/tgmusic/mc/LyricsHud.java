package com.flabuis.tgmusic.mc;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;

/**
 * The lyrics in front of the player's eyes.
 * The current line flies in from below with a little pop, the old one floats up and fades,
 * and the line fills with white as it is being sung. The next line waits underneath, dim.
 * A small card with the song name slides in at the top-left when the track changes.
 * In "world" mode the lines hang in the world instead (see {@link WorldLyrics}).
 */
public final class LyricsHud implements HudElement {
    /** "screen" (lines over the screen), "world" (3D, pinned in the world) or "hidden". */
    public static volatile String mode = "screen";

    private final WorldLyrics world = new WorldLyrics();

    private static final long FLY_MS = 380;
    private static final long TOAST_MS = 4500;

    private static final int SUNG = 0xFFFFFF;
    private static final int UNSUNG = 0xA8A8A8;

    // Animation state (render thread only).
    private String lineKey = "";
    private String currentText = "";
    private String previousText = "";
    private long changedAt;

    private String toastFor = "";
    private long toastAt;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        Cover.update();
        if (!Link.connected) {
            world.reset();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        long now = System.nanoTime() / 1_000_000L;

        Link.Track track = Link.track;
        if (track != null && !track.id().equals(toastFor)) {
            toastFor = track.id();
            toastAt = now;
        }
        String m = mode;
        if (m.equals("hidden")) {
            world.reset();
            return;
        }
        if (track != null) toast(g, font, track, now);

        Link.Lyrics lyrics = Link.lyrics;
        Link.Playback pb = Link.playback;
        if (m.equals("world")) {
            lineKey = "";
            world.extract(g, font, track, lyrics, pb, now);
            return;
        }
        world.reset();
        if (track == null || lyrics == null || pb == null) return;
        if (!lyrics.id().equals(track.id()) || !lyrics.status().equals("synced") || lyrics.lines().length == 0) return;

        long pos = pb.now();
        long[] times = lyrics.times();
        int idx = -1;
        for (int i = 0; i < times.length; i++) {
            if (times[i] <= pos) idx = i;
            else break;
        }

        String text = idx >= 0 ? clean(lyrics.lines()[idx]) : "";
        String key = track.id() + "#" + idx;
        if (!key.equals(lineKey)) {
            // A new line: what was on screen becomes the one floating away.
            previousText = key.startsWith(track.id() + "#") && lineKey.startsWith(track.id() + "#") ? currentText : "";
            currentText = text;
            lineKey = key;
            changedAt = now;
        }

        float t = (now - changedAt) / (float) FLY_MS;
        float dim = pb.playing() ? 1f : 0.55f;
        int cx = g.guiWidth() / 2;
        int baseY = Math.max(28, (int) (g.guiHeight() * 0.2f));

        // Line floating away.
        if (!previousText.isEmpty() && t < 1) {
            float k = Draw.easeOutCubic(t);
            line(g, font, previousText, cx, baseY - Math.round(k * 18), scaleFor(font, previousText, g) * (1 - 0.15f * k),
                    Draw.alpha(SUNG, (1 - k) * 0.8f * dim), -1, 0);
        }

        // Current line with its karaoke fill.
        if (!currentText.isEmpty()) {
            long start = times[idx];
            long end = idx + 1 < times.length ? times[idx + 1] : Math.max(start + 4000, pb.durationMs());
            // The fill runs a bit ahead of the line's end, like a singer finishing the phrase.
            float progress = Draw.clamp01((pos - start) / (float) Math.max(400, (end - start) * 0.85f));
            float pop = Draw.easeOutBack(t);
            float scale = scaleFor(font, currentText, g) * (0.75f + 0.25f * pop);
            float a = Draw.easeOutCubic(t * 1.4f) * dim;
            int y = baseY + Math.round((1 - Draw.easeOutCubic(t)) * 16);
            line(g, font, currentText, cx, y, scale, Draw.alpha(UNSUNG, a), Draw.alpha(SUNG, a), progress);
        } else if (idx >= 0 || (times.length > 0 && times[0] - pos < 5000)) {
            // A pause in the song: little notes instead of an empty spot.
            float a = (0.45f + 0.25f * (float) Math.sin(now / 300.0)) * Draw.easeOutCubic(t) * dim;
            line(g, font, "♪  ♪  ♪", cx, baseY, 1.3f, Draw.alpha(SUNG, a), -1, 0);
        }

        // Next line, small and dim, so you know what's coming.
        if (idx + 1 < lyrics.lines().length) {
            String next = clean(lyrics.lines()[idx + 1]);
            if (!next.isEmpty()) {
                float a = 0.45f * Draw.easeOutCubic(t) * dim;
                int y = baseY + Math.round(16 * scaleFor(font, currentText, g)) + 6;
                line(g, font, next, cx, y, Math.min(1f, scaleFor(font, next, g)), Draw.alpha(UNSUNG, a), -1, 0);
            }
        }
    }

    /** Big, but never wider than the screen. */
    private static float scaleFor(Font font, String text, GuiGraphicsExtractor g) {
        int w = Math.max(1, font.width(text));
        float max = (g.guiWidth() - 24) / (float) w;
        return Math.max(0.6f, Math.min(1.6f, max));
    }

    /**
     * One line centered at cx. [fillColor] >= 0 draws the sung part on top:
     * the first [progress] share of the letters in a brighter color.
     */
    private static void line(GuiGraphicsExtractor g, Font font, String text, int cx, int y, float scale,
                             int color, int fillColor, float progress) {
        if ((color >>> 24) < 4) return;
        int w = font.width(text);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, y);
        pose.scale(scale, scale);
        int x = -w / 2;
        // Soft dark plate behind the line, so it reads on snow and in the Nether alike.
        int plateA = Math.round(((color >>> 24) / 255f) * 0x48);
        if (plateA > 2) Draw.box(g, x - 5, -3, x + w + 5, font.lineHeight + 2, plateA << 24);
        g.text(font, text, x, 0, color, true);
        if (fillColor != -1 && progress > 0) {
            int n = Math.round(text.length() * progress);
            if (n > 0) g.text(font, text.substring(0, Math.min(n, text.length())), x, 0, fillColor, true);
        }
        pose.popMatrix();
    }

    private static String clean(String s) {
        return s == null ? "" : s.strip();
    }

    /** "Now playing" card that slides in from the left and away again. */
    private void toast(GuiGraphicsExtractor g, Font font, Link.Track track, long now) {
        long age = now - toastAt;
        if (age > TOAST_MS) return;
        float in = Draw.easeOutBack(age / 400f);
        float out = age > TOAST_MS - 400 ? Draw.easeOutCubic((age - (TOAST_MS - 400)) / 400f) : 0;
        String title = trim(font, track.title(), 150);
        String artist = trim(font, track.artist(), 150);
        int w = 26 + Math.max(font.width(title), font.width(artist)) + 8;
        int h = 24;
        int x = Math.round(-w + (w + 6) * in - (w + 6) * out);
        int y = 6;
        int bg = Draw.mix(track.color(), 0x000000, 0.55f);
        Draw.box(g, x, y, x + w, y + h, 0xD0000000 | bg);
        Identifier cover = Cover.get();
        if (cover != null) {
            g.blit(GuiPipeline.TEXTURED, cover, x + 4, y + 4, 0f, 0f, 16, 16, 64, 64, 64, 64);
        } else {
            g.fill(x + 4, y + 4, x + 20, y + 20, 0xFF000000 | Draw.mix(track.color(), 0xFFFFFF, 0.25f));
            g.centeredText(font, "♪", x + 12, y + 8, 0xFFFFFFFF);
        }
        g.text(font, title, x + 24, y + 4, 0xFFFFFFFF, true);
        g.text(font, artist, x + 24, y + 14, 0xFFB8B8B8, false);
    }

    static String trim(Font font, String s, int max) {
        if (font.width(s) <= max) return s;
        return font.plainSubstrByWidth(s, max - font.width("…")) + "…";
    }
}
