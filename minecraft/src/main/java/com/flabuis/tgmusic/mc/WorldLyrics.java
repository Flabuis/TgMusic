package com.flabuis.tgmusic.mc;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

/**
 * 3D mode: each line appears out of nothing in the world, a few blocks in front of the player,
 * and stays pinned to that spot. At most two lines live at once: when the third one comes,
 * the oldest dissolves. A new line never takes the spot of one still hanging there.
 *
 * Drawn on the HUD: every frame the line's point in the world is projected onto the screen
 * with the camera, and the text is scaled by distance, so it behaves like a sign in the air.
 */
final class WorldLyrics {
    private static final double AHEAD = 3.6;       // blocks in front of the eyes
    private static final double LINE_HEIGHT = 0.32; // height of one text line in the world, blocks
    private static final double MIN_GAP = 1.0;      // two lines never closer than this
    private static final long APPEAR_MS = 480;
    private static final long FADE_MS = 520;

    private static final class Line {
        final String text;
        final Vec3 at;
        final long start;   // song time this line starts, ms
        final long end;     // song time the next one starts
        final long born;
        long dying = -1;

        Line(String text, Vec3 at, long start, long end, long born) {
            this.text = text;
            this.at = at;
            this.start = start;
            this.end = end;
            this.born = born;
        }
    }

    private final List<Line> lines = new ArrayList<>();
    private String key = "";

    /** Drops everything right away (mode switched, left the world). */
    void reset() {
        lines.clear();
        key = "";
    }

    void extract(GuiGraphicsExtractor g, Font font, Link.Track track, Link.Lyrics lyrics, Link.Playback pb, long now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            reset();
            return;
        }
        Camera cam = mc.gameRenderer.mainCamera();
        if (cam == null || !cam.isInitialized()) return;

        boolean synced = track != null && lyrics != null && pb != null && lyrics.id().equals(track.id())
                && lyrics.status().equals("synced") && lyrics.lines().length > 0;
        long pos = pb != null ? pb.now() : 0;

        if (synced) {
            long[] times = lyrics.times();
            int idx = -1;
            for (int i = 0; i < times.length; i++) {
                if (times[i] <= pos) idx = i;
                else break;
            }
            String k = track.id() + "#" + idx;
            if (!k.equals(key)) {
                boolean sameTrack = key.startsWith(track.id() + "#");
                key = k;
                if (!sameTrack) dieAll(now);
                String text = idx >= 0 ? lyrics.lines()[idx].strip() : "";
                if (!text.isEmpty()) {
                    long end = idx + 1 < times.length ? times[idx + 1] : Math.max(times[idx] + 4000, pb.durationMs());
                    spawn(cam, text, times[idx], end, now);
                }
            }
        } else if (!lines.isEmpty() && (track == null || !key.startsWith(track.id() + "#"))) {
            dieAll(now);
            key = "";
        }

        lines.removeIf(l -> l.dying >= 0 && now - l.dying > FADE_MS);
        if (lines.isEmpty()) return;

        Vec3 eye = cam.position();
        Vector3fc fwd = cam.forwardVector();
        Vector3fc up = cam.upVector();
        Vector3fc left = cam.leftVector();
        double fov = Math.toRadians(cam.getFov() > 3.2f ? cam.getFov() : Math.toDegrees(cam.getFov()));
        double f = 1.0 / Math.tan(Math.max(0.1, fov) / 2.0);
        int gw = g.guiWidth();
        int gh = g.guiHeight();
        double aspect = gw / (double) gh;

        // Farther lines first, so a near one is drawn on top.
        List<Line> order = new ArrayList<>(lines);
        order.sort((a, b) -> Double.compare(b.at.distanceToSqr(eye), a.at.distanceToSqr(eye)));
        float dim = pb != null && !pb.playing() ? 0.55f : 1f;
        Line newest = lines.get(lines.size() - 1);

        for (Line l : order) {
            double rx = l.at.x - eye.x, ry = l.at.y - eye.y, rz = l.at.z - eye.z;
            double z = rx * fwd.x() + ry * fwd.y() + rz * fwd.z();
            if (z < 0.3) continue; // behind or inside the head
            double x = rx * left.x() + ry * left.y() + rz * left.z();
            double y = rx * up.x() + ry * up.y() + rz * up.z();
            double ndcX = -x * f / (z * aspect);
            double ndcY = y * f / z;
            if (Math.abs(ndcX) > 1.6 || Math.abs(ndcY) > 1.6) continue;
            float sx = (float) ((ndcX + 1) / 2 * gw);
            float sy = (float) ((1 - ndcY) / 2 * gh);
            // Size from distance: a line is LINE_HEIGHT blocks tall in the world.
            float px = (float) (LINE_HEIGHT * f / z * gh / 2);
            float scale = Math.min(6f, px / font.lineHeight);
            // Up close a line would be wider than the screen: never more than 90% of it.
            scale = Math.min(scale, gw * 0.9f / Math.max(1, font.width(l.text)));
            if (scale < 0.25f) continue;

            float a;
            float s;
            if (l.dying >= 0) {
                float t = Draw.easeOutCubic((now - l.dying) / (float) FADE_MS);
                a = 1 - t;
                s = 1 + 0.18f * t; // swells a little while dissolving
            } else {
                float t = (now - l.born) / (float) APPEAR_MS;
                a = Draw.easeOutCubic(t * 1.3f);
                s = 0.55f + 0.45f * Draw.easeOutBack(t);
            }
            a *= dim;
            if (a <= 0.02f) continue;

            float progress = l == newest && l.dying < 0
                    ? Draw.clamp01((pos - l.start) / (float) Math.max(400, (l.end - l.start) * 0.85f))
                    : 1f;
            draw(g, font, l.text, sx, sy, scale * s, a, progress);
        }
    }

    private void dieAll(long now) {
        for (Line l : lines) if (l.dying < 0) l.dying = now;
    }

    private void spawn(Camera cam, String text, long start, long end, long now) {
        Vec3 eye = cam.position();
        Vector3fc fwd = cam.forwardVector();
        Vector3fc up = cam.upVector();
        Vector3fc left = cam.leftVector();
        // Face in a wall: put the line in front of the block you're looking at, not inside or behind it.
        // The crosshair target already knows the block (it reaches ~4.5 blocks, further than AHEAD).
        double ahead = AHEAD;
        HitResult hit = Minecraft.getInstance().hitResult;
        if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
            double d = hit.getLocation().distanceTo(eye);
            if (d < AHEAD + 0.3) ahead = Math.max(0.8, d - 0.35);
        }
        Vec3 center = eye.add(fwd.x() * ahead, fwd.y() * ahead + 0.25 * ahead / AHEAD, fwd.z() * ahead);

        // Spots to try, in the camera's left/up plane: straight ahead first, then around it.
        double[][] offsets = {
                {0, 0}, {0, 0.75}, {0, -0.75}, {1.8, 0.4}, {-1.8, 0.4},
                {1.8, -0.4}, {-1.8, -0.4}, {0, 1.5}, {2.6, 1.1}, {-2.6, 1.1},
        };
        Vec3 best = center;
        double bestGap = -1;
        for (double[] o : offsets) {
            double k = ahead / AHEAD; // close to a wall: smaller steps around the spot
            Vec3 p = center.add((left.x() * o[0] + up.x() * o[1]) * k, (left.y() * o[0] + up.y() * o[1]) * k, (left.z() * o[0] + up.z() * o[1]) * k);
            double gap = Double.MAX_VALUE;
            for (Line l : lines) if (l.dying < 0) gap = Math.min(gap, l.at.distanceTo(p));
            if (gap >= MIN_GAP * k) {
                best = p;
                break;
            }
            if (gap > bestGap) {
                bestGap = gap;
                best = p;
            }
        }
        lines.add(new Line(text, best, start, end, now));
        // Only two lines hang in the world: the oldest living one dissolves.
        long alive = lines.stream().filter(l -> l.dying < 0).count();
        for (Line l : lines) {
            if (alive <= 2) break;
            if (l.dying < 0) {
                l.dying = now;
                alive--;
            }
        }
    }

    private static void draw(GuiGraphicsExtractor g, Font font, String text, float x, float y, float scale, float a, float progress) {
        int w = font.width(text);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);
        int lx = -w / 2;
        int ty = -font.lineHeight / 2;
        g.text(font, text, lx, ty, Draw.alpha(0xA8A8A8, a), true);
        if (progress > 0) {
            int n = Math.min(text.length(), Math.round(text.length() * progress));
            if (n > 0) g.text(font, text.substring(0, n), lx, ty, Draw.alpha(0xFFFFFF, a), true);
        }
        pose.popMatrix();
    }
}
