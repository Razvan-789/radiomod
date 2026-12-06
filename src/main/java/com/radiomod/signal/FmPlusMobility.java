package com.radiomod.signal;

/** Doppler/phase-tracking loss for the custom FM+ modulation modes. */
public final class FmPlusMobility {
    public static final double QAM_EXTENT = .8;

    private FmPlusMobility() { }

    public static double tiltRadians(double blocksPerSecond) {
        return Math.clamp(blocksPerSecond * .48 / 84, 0, Math.PI / 2);
    }

    public static double qamSpacing(int bitsPerSymbol) {
        return 2 * QAM_EXTENT / ((1 << (bitsPerSymbol / 2)) - 1);
    }

    /** Lock drops when rotation alone pushes an ideal symbol past a decision boundary. */
    public static boolean keepsLock(double blocksPerSecond, int bitsPerSymbol) {
        double angle = tiltRadians(blocksPerSecond);
        if (bitsPerSymbol == 1) return angle < Math.PI / 2;
        if (bitsPerSymbol == 2) return angle < Math.PI / 4;
        // The outer corners have the greatest displacement on either axis.
        double displacement = QAM_EXTENT * (Math.sin(angle) + 1 - Math.cos(angle));
        return displacement < qamSpacing(bitsPerSymbol) / 2;
    }
    public static double penaltyDb(double blocksPerSecond, int bitsPerSymbol) {
        double sensitivity = switch (bitsPerSymbol) {
            case 1 -> .5; case 2 -> 1; case 4 -> 2; case 6 -> 3.2; case 8 -> 4.8;
            default -> throw new IllegalArgumentException("Unsupported FM+ modulation");
        };
        double speed = Math.max(0, blocksPerSecond) / 84.0;
        return Math.min(80, speed * speed * 5 * sensitivity);
    }
}
