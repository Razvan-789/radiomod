package com.radiomod.signal;

import com.radiomod.Config;
import com.radiomod.blockentity.DrmTransmitterBlockEntity;
import com.radiomod.server.TerrainSurvey;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** DRM groundwave and skywave approximation using the world's distance scale. */
public final class DrmSignal {
    public static final int MIN_KHZ = 140;
    public static final int MAX_KHZ = 30_000;
    // At 0.05 mod km/block, 50 kW MW near 909 kHz reaches roughly 4,000 blocks
    // by day and 15,000–17,000 blocks by night in the clear with a TX antenna.
    private static final double LW_GROUND_LOSS_DB_PER_KM = 0.28;
    private static final double MW_DAY_LOSS_DB_PER_KM = 0.50;
    private static final double MW_NIGHT_LOSS_DB_PER_KM = 0.13;
    private static final double SW_GROUND_LOSS_DB_PER_KM = 1.90;
    private static final double SW_DAY_SKY_LOSS_DB_PER_KM = 0.10;
    private static final double SW_NIGHT_SKY_LOSS_DB_PER_KM = 0.085;
    private DrmSignal() { }

    public static int clampFrequency(int khz) { return Math.max(MIN_KHZ, Math.min(MAX_KHZ, khz)); }
    public static String band(int khz) { return khz < 300 ? "LW" : khz < 3000 ? "MW" : "SW"; }
    public static boolean isNight(Level level) {
        long time = Math.floorMod(level.dayTime(), 24_000L);
        return time >= 13_000L && time < 23_000L;
    }

    public static double signal(Level level, DrmTransmitterBlockEntity tx, BlockPos receiver,
                                int tunedKhz, boolean underwater) {
        int delta = Math.abs(tx.getFrequencyKhz() - tunedKhz);
        if (delta > Math.max(3, tx.getBandwidthKhz() / 2 + 2)) return -100;
        boolean connected = tx.hasAntennaConnected();
        BlockPos antennaPos = connected ? tx.getAntennaPos() : tx.getBlockPos();
        Vec3 source = Vec3.atCenterOf(antennaPos);
        Vec3 target = MovingRadioPositions.world(level, receiver);
        Paths paths = paths(source, target, tx.getFrequencyKhz(), tx.getPowerW(), connected, isNight(level),
                Config.getKilometersPerBlock());
        double ground = paths.ground();
        double sky = paths.sky();
        double adjustment = tx.antennaGainToward(target) - delta * 5.0;
        int overhead = SignalMath.countOverheadBlocks(level, target);
        adjustment -= Math.min(24, overhead * (band(tx.getFrequencyKhz()).equals("SW") ? 1.4 :
                band(tx.getFrequencyKhz()).equals("MW") ? 0.65 : 0.35));
        if (target.y < 60) adjustment -= Math.min(45, (60 - target.y)
                * (band(tx.getFrequencyKhz()).equals("SW") ? 0.75 :
                band(tx.getFrequencyKhz()).equals("MW") ? 0.25 : 0.1));
        if (underwater) adjustment -= band(tx.getFrequencyKhz()).equals("SW") ? 23 : 12;
        if (ground > sky) {
            double snr = (ground + adjustment - SignalMath.calculateNoiseFloorDbuv(target)) * 0.48;
            ground -= TerrainSurvey.lossDb(level, MovingRadioPositions.world(level, antennaPos), target,
                    tx.getFrequencyKhz(), snr);
        }
        return Math.max(ground, sky) + adjustment;
    }

    public static Paths paths(Vec3 source, Vec3 target, int frequencyKhz, int powerW, boolean connected,
                              boolean night, double kilometersPerBlock) {
        double distance = Math.sqrt(Math.pow(source.x - target.x, 2) + Math.pow(source.z - target.z, 2)
                + Math.pow(Math.min(64, Math.abs(source.y - target.y)), 2));
        double distanceKm = distance * kilometersPerBlock;
        double power = 10.0 * Math.log10(Math.max(1, powerW) / 50.0);
        double antenna = connected ? 8.0 : -14.0;
        double ground;
        double sky = Double.NEGATIVE_INFINITY;
        switch (band(frequencyKhz)) {
            case "LW" -> {
                // Lower LW frequencies travel farther; night changes the groundwave only modestly.
                double frequencyFactor = Math.sqrt(frequencyKhz / 220.0);
                ground = 91 + power + antenna - distanceKm * LW_GROUND_LOSS_DB_PER_KM
                        * frequencyFactor * (night ? 0.90 : 1.0);
            }
            case "MW" -> ground = 91 + power + antenna - distanceKm
                    * (night ? MW_NIGHT_LOSS_DB_PER_KM : MW_DAY_LOSS_DB_PER_KM);
            default -> {
                ground = 91 + power + antenna - distanceKm * SW_GROUND_LOSS_DB_PER_KM;
                // Skywave reappears beyond a skip zone. Higher SW frequencies skip farther;
                // lower SW frequencies receive a larger nighttime benefit.
                double highBand = Math.clamp((frequencyKhz - 3_000) / 27_000.0, 0.0, 1.0);
                double skipStartKm = (night ? 180.0 : 250.0) + highBand * 120.0;
                double skyPeakKm = skipStartKm + 240.0;
                double frequencyBiasDb = (highBand - 0.35) * (night ? -7.0 : 7.0);
                double skyPeak = 63 + power + antenna + (night ? 4.0 : 0.0) + frequencyBiasDb;
                double skyLoss = night ? SW_NIGHT_SKY_LOSS_DB_PER_KM : SW_DAY_SKY_LOSS_DB_PER_KM;
                double skyOnset = Math.clamp((distanceKm - skipStartKm) / 80.0, 0.0, 1.0);
                sky = skyPeak - Math.abs(distanceKm - skyPeakKm) * skyLoss
                        - (1.0 - skyOnset) * 80.0;
            }
        }
        return new Paths(ground, sky);
    }

    public record Paths(double ground, double sky) { }

    public static double snr(Level level, DrmTransmitterBlockEntity tx, BlockPos receiver, int tunedKhz,
                             boolean underwater) {
        double strength = signal(level, tx, receiver, tunedKhz, underwater);
        double noise = SignalMath.calculateNoiseFloorDbuv(MovingRadioPositions.world(level, receiver));
        return Math.max(-20, Math.min(40, (strength - noise) * 0.48));
    }
}
