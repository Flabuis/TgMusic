package com.flabuis.tgmusic.mc;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * TgMusic Lyrics: lyrics of the song playing in TgMusic (PC) in front of your eyes,
 * plus a mini player on K. J switches the lyrics: on screen, 3D in the world, hidden. Talks to TgMusic over 127.0.0.1, nothing leaves the PC.
 */
public final class TgMusicClient implements ClientModInitializer {
    public static final String ID = "tgmusic";

    public static KeyMapping openKey;
    public static KeyMapping lyricsKey;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.tgmusic.player", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, category));
        lyricsKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.tgmusic.lyrics", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, category));

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "lyrics"), new LyricsHud());

        ClientTickEvents.END_CLIENT_TICK.register(TgMusicClient::tick);
        Link.start();
    }

    private static void tick(Minecraft mc) {
        while (openKey.consumeClick()) {
            if (mc.gui.screen() == null) mc.gui.setScreen(new MiniPlayerScreen());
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
                mc.gui.hud.setOverlayMessage(net.minecraft.network.chat.Component.literal(switch (next) {
                    case "world" -> "Текст: 3D в мире";
                    case "hidden" -> "Текст: спрятан";
                    default -> "Текст: на экране";
                }), false);
            }
        }
    }
}
