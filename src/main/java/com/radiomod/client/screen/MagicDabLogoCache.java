package com.radiomod.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

final class MagicDabLogoCache {
    private static final Map<String, Logo> TEXTURES = new LinkedHashMap<>(32, .75f, true);
    private record Logo(byte[] png, ResourceLocation texture, int width, int height) {}
    private MagicDabLogoCache() {}

    static boolean draw(GuiGraphics g, String id, byte[] png, int x, int y, int size) {
        if (id.isBlank() || png == null) return false;
        Logo logo = TEXTURES.get(id);
        if (logo == null || logo.png() != png) {
            var manager = Minecraft.getInstance().getTextureManager();
            try {
                var image = NativeImage.read(new ByteArrayInputStream(png));
                if (image.getWidth() > 128 || image.getHeight() > 128) {
                    image.close();
                    return false;
                }
                var texture = manager.register("magic_dab_logo", new DynamicTexture(image));
                if (logo != null) manager.release(logo.texture());
                logo = new Logo(png, texture, image.getWidth(), image.getHeight());
                TEXTURES.put(id, logo);
                if (TEXTURES.size() > 48) manager.release(TEXTURES.remove(TEXTURES.keySet().iterator().next()).texture());
            } catch (IOException ignored) {
                return false;
            }
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / (float) logo.width(), size / (float) logo.height(), 1);
        g.blit(logo.texture(), 0, 0, 0, 0, logo.width(), logo.height(), logo.width(), logo.height());
        g.pose().popPose();
        return true;
    }
}
