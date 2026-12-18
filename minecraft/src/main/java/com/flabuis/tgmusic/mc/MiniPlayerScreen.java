package com.flabuis.tgmusic.mc;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Mini player that slides up from the bottom of the screen: cover, song, progress bar
 * (click to jump) and previous / play-pause / next. The game keeps running behind it.
 * Keys while it is open: Space = pause, ← / → = previous / next, K or Esc = close.
 */
public final class MiniPlayerScreen extends Screen {
    private static final long SLIDE_MS = 260;
    private static final int H = 58;
    private static final int COVER = 42;

    private final long openedAt = now();
    private long closingAt = -1;
    private boolean closed;

    // Layout of the last frame, for clicks.
    private int px, py, pw;
    private int barX0, barX1, barY;
    private int btnY;
    private final int[] btnX = new int[3];

    public MiniPlayerScreen() {
        super(Component.literal("TgMusic"));
    }

    private static long now() {
        return System.nanoTime() / 1_000_000L;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No blur and no dark veil: only a soft shade at the bottom under the panel. */
    @Override
    public void extractBackground(GuiGraphicsExtractor g) {
        float k = shown();
        int a = Math.round(0x70 * k);
        if (a > 0) g.fillGradient(0, height - 100, width, height, 0, a << 24);
    }

    /** 0 = hidden below the screen, 1 = fully up. */
    private float shown() {
        if (closingAt >= 0) return 1 - Draw.easeOutCubic((now() - closingAt) / (float) (SLIDE_MS * 0.8f));
        return Draw.easeOutBack((now() - openedAt) / (float) SLIDE_MS);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        Cover.update();
        float k = shown();
        if (closingAt >= 0 && k <= 0.001f) {
            finishClose();
            return;
        }
        Font font = this.font;
        int mx = g.mouseX();
        int my = g.mouseY();

        pw = Math.min(330, width - 16);
        px = (width - pw) / 2;
        py = height - 8 - H + Math.round((1 - k) * (H + 16));

        Link.Track track = Link.track;
        Link.Playback pb = Link.playback;
        int base = track != null ? track.color() : 0x303036;
        int bg = Draw.mix(base, 0x000000, 0.6f);
        int accent = Draw.mix(base, 0xFFFFFF, 0.55f);

        // Panel with a thin lighter rim on top.
        Draw.box(g, px, py, px + pw, py + H, 0xE8000000 | bg);
        g.fill(px + 2, py, px + pw - 2, py + 1, 0x60000000 | Draw.mix(base, 0xFFFFFF, 0.4f));

        int cx = px + 8;
        int cy = py + (H - COVER) / 2;
        Identifier cover = Cover.get();
        if (track != null && cover != null) {
            g.blit(GuiPipeline.TEXTURED, cover, cx, cy, 0f, 0f, COVER, COVER, 64, 64, 64, 64);
        } else {
            g.fill(cx, cy, cx + COVER, cy + COVER, 0xFF000000 | Draw.mix(base, 0xFFFFFF, 0.15f));
            g.centeredText(font, "♪", cx + COVER / 2, cy + COVER / 2 - 4, 0xFFFFFFFF);
        }

        int tx = cx + COVER + 8;
        int right = px + pw - 8;

        if (!Link.connected) {
            g.text(font, "TgMusic не запущен", tx, py + 14, 0xFFFFFFFF, true);
            g.text(font, LyricsHud.trim(font, "Открой TgMusic на ПК, подключусь сам", right - tx), tx, py + 28, 0xFFB0B0B0, false);
            return;
        }
        if (track == null) {
            g.text(font, "Ничего не играет", tx, py + 14, 0xFFFFFFFF, true);
            g.text(font, LyricsHud.trim(font, "Включи трек в TgMusic", right - tx), tx, py + 28, 0xFFB0B0B0, false);
            return;
        }

        // Buttons on the right of the title row: ⏮ ⏯ ⏭.
        int bs = 16;
        btnY = py + 7;
        btnX[2] = right - bs;
        btnX[1] = btnX[2] - bs - 4;
        btnX[0] = btnX[1] - bs - 4;
        boolean playing = pb != null && pb.playing();
        for (int i = 0; i < 3; i++) {
            int bx = btnX[i];
            boolean hover = mx >= bx && mx < bx + bs && my >= btnY && my < btnY + bs;
            if (i == 1) Draw.box(g, bx, btnY, bx + bs, btnY + bs, hover ? 0xFFFFFFFF : 0xE0000000 | accent);
            else if (hover) Draw.box(g, bx, btnY, bx + bs, btnY + bs, 0x40FFFFFF);
            int ic = i == 1 ? 0xFF000000 | bg : 0xFFFFFFFF;
            switch (i) {
                case 0 -> Draw.previous(g, bx + 4, btnY + 4, 8, ic);
                case 1 -> {
                    if (playing) Draw.pause(g, bx + 4, btnY + 4, 8, ic);
                    else Draw.play(g, bx + 5, btnY + 4, 7, 8, ic);
                }
                default -> Draw.next(g, bx + 4, btnY + 4, 8, ic);
            }
        }

        int textMax = btnX[0] - 6 - tx;
        g.text(font, LyricsHud.trim(font, track.title(), textMax), tx, py + 8, 0xFFFFFFFF, true);
        g.text(font, LyricsHud.trim(font, track.artist(), textMax), tx, py + 19, 0xFFB8B8B8, false);

        // Progress bar, click anywhere on it to jump.
        long dur = pb != null && pb.durationMs() > 0 ? pb.durationMs() : track.durationMs();
        long pos = pb != null ? pb.now() : 0;
        barX0 = tx;
        barX1 = right;
        barY = py + 35;
        float p = dur > 0 ? Draw.clamp01(pos / (float) dur) : 0;
        boolean barHover = mx >= barX0 && mx <= barX1 && my >= barY - 3 && my <= barY + 5;
        int filled = barX0 + Math.round((barX1 - barX0) * p);
        g.fill(barX0, barY, barX1, barY + 2, 0x50FFFFFF);
        g.fill(barX0, barY, filled, barY + 2, 0xFF000000 | accent);
        if (barHover) {
            g.fill(filled - 1, barY - 2, filled + 2, barY + 4, 0xFFFFFFFF);
            long at = (long) (dur * Draw.clamp01((mx - barX0) / (float) (barX1 - barX0)));
            g.centeredText(font, Draw.time(at), mx, barY - 11, 0xFFFFFFFF);
        }
        g.text(font, Draw.time(pos), barX0, barY + 6, 0xFFB0B0B0, false);
        String total = Draw.time(dur);
        g.text(font, total, barX1 - font.width(total), barY + 6, 0xFFB0B0B0, false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (!e.isLeftMouse() || closingAt >= 0 || Link.track == null) return true;
        double mx = e.x();
        double my = e.y();
        for (int i = 0; i < 3; i++) {
            if (mx >= btnX[i] && mx < btnX[i] + 16 && my >= btnY && my < btnY + 16) {
                switch (i) {
                    case 0 -> Link.previous();
                    case 1 -> Link.toggle();
                    default -> Link.next();
                }
                return true;
            }
        }
        if (mx >= barX0 && mx <= barX1 && my >= barY - 3 && my <= barY + 5) {
            Link.Playback pb = Link.playback;
            long dur = pb != null && pb.durationMs() > 0 ? pb.durationMs() : Link.track.durationMs();
            if (dur > 0) Link.seek((long) (dur * Draw.clamp01((float) ((mx - barX0) / (barX1 - barX0)))));
            return true;
        }
        // A click outside the panel closes it, like tapping away on a phone.
        if (my < py) onClose();
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        int key = e.key();
        if (TgMusicClient.openKey.matches(e) || key == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (key == InputConstants.KEY_SPACE) {
            Link.toggle();
            return true;
        }
        if (key == InputConstants.KEY_RIGHT) {
            Link.next();
            return true;
        }
        if (key == InputConstants.KEY_LEFT) {
            Link.previous();
            return true;
        }
        return super.keyPressed(e);
    }

    /** Slide down first, then really close. */
    @Override
    public void onClose() {
        if (closingAt < 0) closingAt = now();
    }

    private void finishClose() {
        if (closed) return;
        closed = true;
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.gui.screen() == this) mc.gui.setScreen(null);
        });
    }
}
