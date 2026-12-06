package com.radiomod.client;

import com.radiomod.network.SyncSpectrumPayload;
import com.radiomod.signal.FmPlusMobility;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Client-only rolling symbol illustration driven by server reception measurements. */
public final class SpectrumConstellation {
    private static final int MAX_SAMPLES = 1024;
    private static final Random RANDOM = new Random();
    private static final float[] X = new float[MAX_SAMPLES], Y = new float[MAX_SAMPLES];
    private static final boolean[] WRONG = new boolean[MAX_SAMPLES];
    private static int head, filled, lastFrequency = -1, lastKind = -1, lastBits = -1;
    private static int nextQamSymbol;
    private static long lastUpdate;
    private static boolean pinned;
    private SpectrumConstellation() { }
    public static boolean pinned() { return pinned; }
    public static void togglePinned() { pinned = !pinned; }
    public static boolean supported(SyncSpectrumPayload p) { return p != null && (p.band() == 0 || p.band() == 1); }
    private static boolean plus(SyncSpectrumPayload p) {
        return p.band() == 0 && p.fmPlus().present();
    }
    private static int sampleCount(int bits) {
        return switch (bits) {
            case 6 -> 512;
            case 8 -> MAX_SAMPLES;
            default -> 200;
        };
    }
    public static void update(SyncSpectrumPayload p) {
        if (!supported(p)) { lastFrequency = -1; filled = 0; return; }
        int kind = p.band() == 1 ? 0 : plus(p) ? 2 : 1;
        int bits = kind == 0 ? 2 : kind == 1 ? 1 : p.fmPlus().bits();
        boolean locked = kind == 0 ? p.signalPresent() : kind == 1 ? p.rds().decoded() : p.fmPlus().locked();
        if (p.centerKhz() != lastFrequency || kind != lastKind || bits != lastBits) {
            lastFrequency = p.centerKhz(); lastKind = kind; lastBits = bits; head = filled = 0;
            nextQamSymbol = RANDOM.nextInt(1 << bits);
        }
        long now = System.currentTimeMillis();
        if (now - lastUpdate < 80) return;
        lastUpdate = now;
        double speed = p.speedTenths() / 10.0;
        double signal = (kind == 2 ? p.fmPlus().signalTenths() : p.tunedSignalTenths()) / 10.0;
        double snr = (kind == 2 ? p.fmPlus().snrTenths() : p.snrTenths()) / 10.0;
        double threshold = kind == 0 ? 5 + p.dabCorrection() : kind == 1 ? 4 : p.fmPlus().minimumSnrTenths() / 10.0;
        double minimum = kind == 0 ? 3 + p.dabCorrection() * 3.0 : 0;
        double margin = kind == 1 ? 8 - p.rds().berPercent() * .12
                : Math.min(snr - threshold, (signal - minimum) * .6);
        boolean tiltLost = kind == 2 && !FmPlusMobility.keepsLock(speed, bits);
        double errors = !locked && !tiltLost ? 1 : kind == 1 ? p.rds().berPercent() / 100.0
                : Math.clamp(.02 + .98 / (1 + Math.exp((margin - 3) * .72)), .02, 1);
        double spread = Math.clamp(.035 + Math.max(0, 8 - margin) * .055
                + speed / 84 * .08 - p.multipathTenths() / 10.0 * .008, .03, .85);
        double angle = kind == 2 ? FmPlusMobility.tiltRadians(speed) : Math.clamp(speed / 84, 0, 1) * .48;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        int count = sampleCount(bits);
        for (int i = 0; i < count / 25; i++) {
            boolean wrong = RANDOM.nextDouble() < errors;
            double x, y;
            if (bits <= 2) {
                double phaseOffset = RANDOM.nextGaussian() * spread;
                double phase = wrong ? RANDOM.nextDouble() * Math.PI * 2
                        : bits == 1 ? RANDOM.nextInt(2) * Math.PI + phaseOffset
                        : (RANDOM.nextInt(4) + .5) * Math.PI / 2 + phaseOffset;
                if (kind == 2 && Math.abs(Math.IEEEremainder(phaseOffset + angle, 2 * Math.PI))
                        >= Math.PI / (1 << bits)) wrong = true;
                double radius = Math.clamp(.88 + RANDOM.nextGaussian() * .04, .72, 1.02);
                x = Math.cos(phase) * radius; y = Math.sin(phase) * radius;
            } else {
                int side = 1 << (bits / 2);
                double spacing = FmPlusMobility.qamSpacing(bits);
                double jitter = wrong ? Math.max(.12, spread * .4) : Math.min(.15, spread * spacing * .65);
                int symbol = nextQamSymbol;
                // Odd stride visits each position once before repeating in a power-of-two grid.
                nextQamSymbol = (symbol + 73) & ((1 << bits) - 1);
                double expectedX = -FmPlusMobility.QAM_EXTENT + (symbol % side) * spacing;
                double expectedY = -FmPlusMobility.QAM_EXTENT + (symbol / side) * spacing;
                x = expectedX + RANDOM.nextGaussian() * jitter;
                y = expectedY + RANDOM.nextGaussian() * jitter;
                if (Math.abs(x * cos - y * sin - expectedX) >= spacing / 2
                        || Math.abs(x * sin + y * cos - expectedY) >= spacing / 2) wrong = true;
            }
            X[head] = (float) (x * cos - y * sin); Y[head] = (float) (x * sin + y * cos);
            WRONG[head] = wrong; head = (head + 1) % count; filled = Math.min(count, filled + 1);
        }
    }
    public static void render(GuiGraphics g, Minecraft minecraft, SyncSpectrumPayload p,
                              int x, int y, int width, int height) {
        if (!supported(p)) return;
        boolean isPlus = plus(p);
        int bits = p.band() == 1 ? 2 : isPlus ? p.fmPlus().bits() : 1;
        boolean locked = p.band() == 1 ? p.signalPresent() : isPlus ? p.fmPlus().locked() : p.rds().decoded();
        String name = p.band() == 1 ? "DAB" : isPlus ? "FM+" : "RDS";
        String modulation = bits == 1 ? "BPSK" : bits == 2 ? "QPSK" : (1 << bits) + "-QAM";
        g.fill(x, y, x + width, y + height, 0xE9081423);
        g.fill(x, y, x + width, y + 1, 0xFF75CFFC);
        int cx = x + width / 2, cy = y + height / 2 + 4;
        int radius = Math.max(1, Math.min(width - 12, height - 23) / 2);
        g.fill(cx - radius, cy, cx + radius + 1, cy + 1, 0xFF34485B);
        g.fill(cx, cy - radius, cx + 1, cy + radius + 1, 0xFF34485B);
        if (bits > 2) {
            int side = 1 << (bits / 2);
            double spacing = FmPlusMobility.qamSpacing(bits);
            for (int i = 0; i <= side; i++) {
                int offset = (int) Math.round((-FmPlusMobility.QAM_EXTENT + (i - .5) * spacing) * radius * .85);
                int color = i == side / 2 ? 0xFF465C73 : 0xFF25384B;
                g.fill(cx + offset, cy - radius, cx + offset + 1, cy + radius + 1, color);
                g.fill(cx - radius, cy + offset, cx + radius + 1, cy + offset + 1, color);
            }
        }
        int count = sampleCount(bits);
        int dotSize = bits >= 6 ? 1 : 2;
        for (int i = filled - 1; i >= 0; i--) {
            int index = (head - 1 - i + count) % count;
            int px = cx + Math.round(X[index] * radius * .85f), py = cy - Math.round(Y[index] * radius * .85f);
            if (px >= x + 2 && px < x + width - 3 && py >= y + 12 && py < y + height - 3)
                g.fill(px, py, px + dotSize, py + dotSize, WRONG[index] || !locked ? 0xFFFF62D8 : 0xFF83DDFC);
        }
        g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(name + " " + modulation + (locked ? "" : " NO LOCK"), width - 10),
                x + 5, y + 4, locked ? 0xFFB9E8FF : 0xFFFF87DA, false);
    }
}
