package com.radiomod.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.radiomod.Config;
import com.radiomod.Dx3Theme;
import com.radiomod.menu.Dx3Menu;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class DabArtworkView {
    private static final DateTimeFormatter CACHE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);
    private byte[] current;
    private ResourceLocation texture;
    private int width, height;

    boolean draw(GuiGraphics graphics, Dx3Menu menu, int x, int y, int size) {
        var artwork = menu.getDabArtwork();
        byte[] image = artwork.mot().length > 0 ? artwork.mot() : artwork.logo();
        return drawImage(graphics, image, x, y, size, size);
    }

    boolean drawImage(GuiGraphics graphics, byte[] image, int x, int y, int maxWidth, int maxHeight) {
        if (image != current) {
            close();
            current = image;
            if (image.length != 0) {
                try {
                    // Minecraft's NativeImage reader accepts PNG only. MOT slides are sent as JPEG.
                    var decoded = ImageIO.read(new ByteArrayInputStream(image));
                    if (decoded == null) return false;
                    width = decoded.getWidth();
                    height = decoded.getHeight();
                    var pixels = new NativeImage(width, height, false);
                    int[] argb = decoded.getRGB(0, 0, width, height, null, 0, width);
                    for (int row = 0; row < height; row++) {
                        for (int column = 0; column < width; column++) {
                            int color = argb[row * width + column];
                            pixels.setPixelRGBA(column, row, (color & 0xFF00FF00)
                                    | (color & 0xFF0000) >>> 16 | (color & 0xFF) << 16);
                        }
                    }
                    texture = Minecraft.getInstance().getTextureManager().register("dab_artwork",
                            new DynamicTexture(pixels));
                } catch (IOException ignored) {
                    return false;
                }
            }
        }
        if (texture == null) return false;
        double scale = Math.min((double) maxWidth / width, (double) maxHeight / height);
        float w = (float) (width * scale), h = (float) (height * scale);
        graphics.pose().pushPose();
        graphics.pose().translate(x + (maxWidth - w) / 2f, y + (maxHeight - h) / 2f, 0);
        graphics.pose().scale(w / width, h / height, 1);
        graphics.blit(texture, 0, 0, 0, 0, width, height, width, height);
        graphics.pose().popPose();
        return true;
    }

    void close() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(texture);
        current = null;
        texture = null;
    }

    static String cacheLabel(Dx3Menu menu) {
        long millis = menu.getDabArtwork().cachedAtMillis();
        return millis < 0 ? "" : "From Cache: "
                + CACHE_TIME.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    static boolean openSlideshow(Screen parent, Dx3Menu menu) {
        if (menu.getDabArtwork().mot().length == 0) return false;
        Minecraft client = Minecraft.getInstance();
        client.setScreen(new Screen(Component.literal("DAB slideshow")) {
            private final DabArtworkView slideshow = new DabArtworkView();

            @Override protected void init() {
                addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
                        .bounds(width / 2 - 45, height - 31, 90, 20).build());
            }

            @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                super.render(graphics, mouseX, mouseY, partialTick);
                graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
                if (!slideshow.drawImage(graphics, menu.getDabArtwork().mot(), 12, 24, width - 24, height - 76)) {
                    graphics.drawCenteredString(font, "Slideshow unavailable", width / 2, height / 2, 0xBCCDE0);
                }
                graphics.drawCenteredString(font, cacheLabel(menu), width / 2, height - 47, 0xBCCDE0);
            }

            @Override public void removed() { slideshow.close(); }
            @Override public void onClose() { client.setScreen(parent); }
            @Override public boolean isPauseScreen() { return false; }
        });
        return true;
    }

    private static Component listViewLabel() {
        return Component.literal("List view: " + (Config.DX3_COMPACT_LIST.get() ? "Compact" : "Normal"));
    }

    private static Component themeLabel() {
        return Component.literal("Theme: " + Config.DX3_THEME.get().label());
    }

    static void openSettings(Screen parent, Dx3Menu menu) {
        boolean dx3 = parent instanceof Dx3Screen;
        Minecraft client = Minecraft.getInstance();
        client.setScreen(new Screen(Component.literal(dx3 ? "DX3 settings" : "DAB artwork settings")) {
            @Override protected void init() {
                int x = width / 2 - 95, y = height / 2;
                if (dx3) {
                    addRenderableWidget(new Dx3Button(listViewLabel(), button -> {
                        Config.DX3_COMPACT_LIST.set(!Config.DX3_COMPACT_LIST.get());
                        Config.DX3_COMPACT_LIST.save();
                        button.setMessage(listViewLabel());
                    }, x, y - 34, 190, 20, () -> false));
                    addRenderableWidget(new Dx3Button(themeLabel(), button -> {
                        var themes = Dx3Theme.values();
                        var next = themes[(Config.DX3_THEME.get().ordinal() + 1) % themes.length];
                        Config.DX3_THEME.set(next);
                        Config.DX3_THEME.save();
                        button.setMessage(themeLabel());
                    }, x, y - 8, 190, 20, () -> true));
                }
                int clearY = dx3 ? y + 18 : y - 10;
                addRenderableWidget(Button.builder(Component.literal("Clear saved SPI logos"), button -> {
                    if (client.gameMode == null) return;
                    client.gameMode.handleInventoryButtonClick(menu.containerId, Dx3Menu.RESET_SPI_CACHE);
                    button.setMessage(Component.literal("SPI cache cleared"));
                    button.active = false;
                }).bounds(x, clearY, 190, 20).build());
                addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
                        .bounds(x, clearY + 28, 190, 20).build());
            }

            @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                super.render(graphics, mouseX, mouseY, partialTick);
                graphics.drawCenteredString(font, title, width / 2, height / 2 - 52,
                        dx3 ? Config.DX3_THEME.get().accent() : 0xFFFFFF);
                if (!dx3) graphics.drawCenteredString(font, "Radios of this type share stored logos.",
                        width / 2, height / 2 - 29, 0xBCCDE0);
            }

            @Override public void onClose() { client.setScreen(parent); }
            @Override public boolean isPauseScreen() { return false; }
        });
    }
}
