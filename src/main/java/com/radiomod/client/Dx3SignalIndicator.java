package com.radiomod.client;

import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

public final class Dx3SignalIndicator {
    private Dx3SignalIndicator() {}

    public static void draw(GuiGraphics graphics, Font font, double snr, int right, int y) {
        String label = Double.isFinite(snr) ? String.format(Locale.ROOT, "SNR %.1f dB", snr) : "SNR —";
        int color = !Double.isFinite(snr) || snr < 3 ? 0xFFA0AAB2
                : snr < 7 ? 0xFFFF676B : snr <= 11 ? 0xFFFFCF57 : 0xFF72E69B;
        int x = right - font.width(label);
        graphics.fill(x - 9, y + 2, x - 4, y + 5, color);
        graphics.fill(x - 8, y + 1, x - 5, y + 6, color);
        graphics.drawString(font, label, x, y, 0xFFE2ECF3, false);
    }
}
