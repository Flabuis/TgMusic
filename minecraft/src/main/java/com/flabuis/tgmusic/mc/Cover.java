package com.flabuis.tgmusic.mc;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.resources.Identifier;

/**
 * The cover of the playing track as a game texture. TgMusic sends a 64x64 PNG,
 * the same size the game uses for server icons, so the server-icon texture fits it as is.
 * Only touched from the render thread.
 */
public final class Cover {
    private static FaviconTexture texture;
    private static boolean ready;

    private Cover() {}

    /** Uploads a new cover if one came. Call every frame before drawing. */
    public static void update() {
        byte[] png = Link.pendingCover;
        if (png == null) return;
        Link.pendingCover = null;
        try {
            if (texture == null) texture = FaviconTexture.forServer(Minecraft.getInstance().getTextureManager(), "tgmusic-cover");
            if (png.length == 0) {
                texture.clear();
                ready = false;
                return;
            }
            NativeImage img = NativeImage.read(png);
            texture.upload(img);
            ready = true;
        } catch (Exception e) {
            ready = false;
        }
    }

    /** The texture to draw, or null while there is no cover. */
    public static Identifier get() {
        return ready && texture != null ? texture.textureLocation() : null;
    }
}
