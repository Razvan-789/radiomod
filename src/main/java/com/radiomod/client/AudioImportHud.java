package com.radiomod.client;

import com.radiomod.network.SyncAudioImportPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

public final class AudioImportHud {
    private static SyncAudioImportPayload current;
    private static long dismissAt;

    private AudioImportHud() { }

    public static void update(SyncAudioImportPayload payload) {
        current = payload;
        dismissAt = payload.active() ? Long.MAX_VALUE : System.currentTimeMillis() + 5000;
    }

    public static void clear() { current = null; }

    public static int render(GuiGraphics graphics, Minecraft minecraft, int y) {
        if (current == null || System.currentTimeMillis() >= dismissAt) return y;
        int width = Math.min(174, graphics.guiWidth() - 16);
        int x = graphics.guiWidth() - width - 8;
        var font = minecraft.font;
        int percent = current.percentage();
        graphics.fill(x, y, x + width, y + 34, 0xED17212E);
        graphics.drawString(font, "AUDIO LIBRARY", x + 7, y + 5, 0xFFCBD6EF, false);
        if (percent >= 0) {
            String amount = percent + "%";
            graphics.drawString(font, amount, x + width - 7 - font.width(amount), y + 5, 0xFFFFFFFF, false);
        }
        graphics.drawString(font, font.plainSubstrByWidth(current.status(), width - 14),
                x + 7, y + 16, 0xFFFFFFFF, false);
        int track = width - 14;
        graphics.fill(x + 7, y + 28, x + 7 + track, y + 30, 0xFF394357);
        if (percent >= 0) {
            graphics.fill(x + 7, y + 28, x + 7 + track * Math.clamp(percent, 0, 100) / 100, y + 30, 0xFF9A8AFF);
        } else if (current.active()) {
            int length = track / 4;
            int slide = (int) (System.currentTimeMillis() / 12 % Math.max(1, track - length));
            graphics.fill(x + 7 + slide, y + 28, x + 7 + slide + length, y + 30, 0xFF9A8AFF);
        }
        return y + 39;
    }
}
