package com.flabuis.tgmusic.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Connection to TgMusic on this PC: 127.0.0.1:47815, one JSON object per line.
 * Reconnects on its own, so it doesn't matter what starts first, the game or TgMusic.
 * Everything here is written by the network thread and read by the render thread,
 * so each piece of state is an immutable record swapped in one go.
 */
public final class Link {
    public static final int PORT = 47815;

    public record Track(String id, String title, String artist, long durationMs, int color) {}

    /** status: "loading", "none", "synced" or "plain". For synced, times[i] is when lines[i] starts. */
    public record Lyrics(String id, String status, long[] times, String[] lines) {}

    public record Playback(String id, boolean playing, long positionMs, long durationMs, long atNanos) {
        /** Position right now: counted forward from the last message while playing. */
        public long now() {
            if (!playing) return positionMs;
            long p = positionMs + (System.nanoTime() - atNanos) / 1_000_000L;
            return durationMs > 0 ? Math.min(p, durationMs) : p;
        }
    }

    public static volatile boolean connected;
    public static volatile Track track;
    public static volatile Lyrics lyrics;
    public static volatile Playback playback;

    /** A new cover waiting to be uploaded on the render thread; empty array = no cover. */
    public static volatile byte[] pendingCover;

    private static volatile BufferedWriter out;
    private static Thread thread;

    private Link() {}

    public static synchronized void start() {
        if (thread != null) return;
        thread = new Thread(Link::loop, "TgMusic link");
        thread.setDaemon(true);
        thread.start();
    }

    private static void loop() {
        while (true) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), PORT), 1000);
                s.setTcpNoDelay(true);
                out = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                connected = true;
                String line;
                while ((line = in.readLine()) != null) {
                    try {
                        handle(JsonParser.parseString(line).getAsJsonObject());
                    } catch (RuntimeException e) {
                        // one broken message is not a reason to drop the connection
                    }
                }
            } catch (Exception e) {
                // TgMusic is not running yet, or it was closed
            }
            boolean was = connected;
            connected = false;
            out = null;
            if (was) clear();
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static void clear() {
        track = null;
        lyrics = null;
        playback = null;
        pendingCover = new byte[0];
    }

    private static void handle(JsonObject o) {
        switch (str(o, "type")) {
            case "track" -> {
                Track t = new Track(str(o, "id"), str(o, "title"), str(o, "artist"),
                        num(o, "durationMs"), (int) num(o, "color"));
                Track old = track;
                track = t;
                String cover = str(o, "cover");
                if (!cover.isEmpty()) {
                    pendingCover = Base64.getDecoder().decode(cover);
                } else if (old == null || !old.id().equals(t.id())) {
                    pendingCover = new byte[0];
                }
            }
            case "lyrics" -> {
                String status = str(o, "status");
                long[] times = new long[0];
                String[] lines = new String[0];
                if (status.equals("synced") && o.has("lines")) {
                    JsonArray arr = o.getAsJsonArray("lines");
                    times = new long[arr.size()];
                    lines = new String[arr.size()];
                    for (int i = 0; i < arr.size(); i++) {
                        JsonArray l = arr.get(i).getAsJsonArray();
                        times[i] = l.get(0).getAsLong();
                        lines[i] = l.get(1).getAsString();
                    }
                } else if (status.equals("plain")) {
                    lines = str(o, "plain").split("\n");
                }
                lyrics = new Lyrics(str(o, "id"), status, times, lines);
            }
            case "state" -> playback = new Playback(str(o, "id"), o.has("playing") && o.get("playing").getAsBoolean(),
                    num(o, "positionMs"), num(o, "durationMs"), System.nanoTime());
            case "stop" -> clear();
            case "config" -> {
                String m = str(o, "mode");
                if (m.equals("screen") || m.equals("world") || m.equals("hidden")) LyricsHud.mode = m;
            }
            default -> {
            }
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static long num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsLong();
    }

    // ----- commands to TgMusic -----

    public static void toggle() {
        Playback p = playback;
        // Show the change right away, TgMusic confirms a moment later.
        if (p != null) playback = new Playback(p.id(), !p.playing(), p.now(), p.durationMs(), System.nanoTime());
        send("{\"cmd\":\"toggle\"}");
    }

    public static void next() {
        send("{\"cmd\":\"next\"}");
    }

    public static void previous() {
        send("{\"cmd\":\"prev\"}");
    }

    public static void seek(long ms) {
        Playback p = playback;
        if (p != null) playback = new Playback(p.id(), p.playing(), ms, p.durationMs(), System.nanoTime());
        send("{\"cmd\":\"seek\",\"ms\":" + ms + "}");
    }

    /** Tells TgMusic the lyrics mode picked with J, so its setting stays the same. */
    public static void mode(String value) {
        send("{\"cmd\":\"mode\",\"value\":\"" + value + "\"}");
    }

    private static void send(String json) {
        BufferedWriter w = out;
        if (w == null) return;
        // Off the render thread: a stuck socket must never freeze the game.
        Thread.ofVirtual().start(() -> {
            synchronized (Link.class) {
                try {
                    w.write(json);
                    w.write('\n');
                    w.flush();
                } catch (Exception e) {
                    // connection is gone, the loop will notice
                }
            }
        });
    }
}
