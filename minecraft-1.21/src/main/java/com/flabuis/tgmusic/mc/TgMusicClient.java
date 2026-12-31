package com.flabuis.tgmusic.mc;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * TgMusic Lyrics: lyrics of the song playing in TgMusic (PC) in front of your eyes,
 * plus a mini player on K. J switches the lyrics: on screen, 3D in the world, hidden.
 * Talks to TgMusic over 127.0.0.1, nothing leaves the PC.
 *
 * This is the mod for Minecraft 1.21 and 1.21.1. The one for 26.4 is in ../minecraft, Link.java is shared.
 */
public final class TgMusicClient implements ClientModInitializer {
    private static final String CATEGORY = "key.category.tgmusic.main";

    public static KeyMapping openKey;
    public static KeyMapping lyricsKey;

    @Override
    public void onInitializeClient() {
        openKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.tgmusic.player", InputConstants.Type.KEYSYM, InputConstants.KEY_K, CATEGORY));
        lyricsKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.tgmusic.lyrics", InputConstants.Type.KEYSYM, InputConstants.KEY_J, CATEGORY));

        LyricsHud hud = new LyricsHud();
        HudRenderCallback.EVENT.register((g, delta) -> hud.render(g));
        WorldRenderEvents.START.register(WorldLyrics::camera);

        ClientTickEvents.END_CLIENT_TICK.register(TgMusicClient::tick);
        Link.start();
    }

    private static void tick(Minecraft mc) {
        while (openKey.consumeClick()) {
            if (mc.screen == null) mc.setScreen(new MiniPlayerScreen());
        }
        while (lyricsKey.consumeClick()) {
            // On screen -> 3D in the world -> hidden -> on screen.
            String next = switch (LyricsHud.mode) {
                case "screen" -> "world";
                case "world" -> "hidden";
                default -> "screen";
            };
            LyricsHud.mode = next;
            Link.mode(next);
            if (mc.player != null) {
                mc.gui.setOverlayMessage(Component.literal(switch (next) {
                    case "world" -> "Текст: 3D в мире";
                    case "hidden" -> "Текст: спрятан";
                    default -> "Текст: на экране";
                }), false);
            }
        }
    }
}
