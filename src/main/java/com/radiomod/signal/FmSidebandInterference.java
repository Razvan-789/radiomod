package com.radiomod.signal;

import com.radiomod.blockentity.TransmitterBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Adds the received power of overlapping analogue carriers and FM+ sidebands to the noise floor. */
public final class FmSidebandInterference {
    public static final int FM_WIDTH_KHZ = 180;
    private static final int MAX_SIDEBAND_REACH_KHZ = 620;
    private static final WeakHashMap<Level, Index> INDEXES = new WeakHashMap<>();

    private record Index(long tick, long revision, NavigableMap<Integer, List<BlockPos>> frequencies) { }

    private FmSidebandInterference() { }

    public static int sidebandCount(FmPlusConfig config) {
        return config.mode == FmPlusConfig.CUSTOM ? config.sidebands : 2;
    }

    public static int sidebandWidth(FmPlusConfig config) {
        return config.occupiedKhz() / sidebandCount(config);
    }

    public static int sidebandCenter(int frequency, FmPlusConfig config, int side) {
        return frequency + (side == 0 ? -1 : 1) * (config.offsetKhz() + sidebandWidth(config) / 2);
    }

    public static double analogueSnr(Level level, Vec3 receiver, boolean underwater,
                                     TransmitterBlockEntity station, int center, int bandwidth,
                                     double strength, double noise) {
        if (station == null) return SignalMath.calculateSnrDb(strength, noise);
        double floor = interferenceFloor(level, receiver, underwater, station, center, bandwidth, noise, true);
        return SignalMath.calculateSnrDb(strength, floor);
    }

    public static double digitalFloor(Level level, Vec3 receiver, boolean underwater,
                                      TransmitterBlockEntity station, double noise) {
        var config = station.fmPlus;
        double worst = noise;
        for (int side = 0; side < sidebandCount(config); side++) {
            int center = sidebandCenter(station.getFrequencyKhz(), config, side);
            worst = Math.max(worst, interferenceFloor(level, receiver, underwater, station,
                    center, sidebandWidth(config), noise, false));
        }
        return worst;
    }

    private static double interferenceFloor(Level level, Vec3 receiver, boolean underwater,
                                            TransmitterBlockEntity station, int center, int bandwidth,
                                            double noise, boolean fromSidebands) {
        int reach = bandwidth / 2 + (fromSidebands ? MAX_SIDEBAND_REACH_KHZ : FM_WIDTH_KHZ / 2) + 1;
        double relativePower = 1;
        int overhead = -1;
        for (var entry : index(level).subMap(center - reach, true, center + reach, true).entrySet()) {
            int frequency = entry.getKey();
            for (BlockPos pos : entry.getValue()) {
                if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof TransmitterBlockEntity other)
                        || other == station) continue;
                double fraction = 0;
                if (fromSidebands) {
                    var config = other.fmPlus;
                    if (station instanceof OrbitFm.Broadcast)
                        fraction = overlapFraction(center, bandwidth, frequency, FM_WIDTH_KHZ);
                    for (int side = 0; config.enabled && side < sidebandCount(config); side++) {
                        fraction += overlapFraction(center, bandwidth, sidebandCenter(frequency, config, side),
                                sidebandWidth(config)) * Math.pow(10, config.injectionDb / 10.0);
                    }
                } else {
                    fraction = overlapFraction(center, bandwidth, frequency, FM_WIDTH_KHZ);
                }
                if (fraction <= 0) continue;
                if (overhead < 0) overhead = SignalMath.countOverheadBlocks(level, receiver);
                double strength = SignalMath.calculateSignalDbuv(other.getPowerW(), frequency, frequency,
                        other.hasAntennaConnected(), other.isDirectionalEnabled(), other.getDirectionDegrees(),
                        Vec3.atCenterOf(pos), receiver, overhead, underwater) + other.antennaGainToward(receiver);
                strength = MeteorScatter.signal(level, other, receiver, frequency, strength, underwater);
                strength = SignalMath.applyFmEnvironment(level, receiver, strength);
                relativePower += fraction * Math.pow(10, (strength - noise) / 10);
            }
        }
        for (TransmitterBlockEntity orbit : OrbitFm.broadcasts(level)) {
            if (orbit == station) continue;
            double fraction = overlapFraction(center, bandwidth, orbit.getFrequencyKhz(), FM_WIDTH_KHZ);
            if (fraction <= 0) continue;
            if (overhead < 0) overhead = SignalMath.countOverheadBlocks(level, receiver);
            double strength = FmReception.signal(level, orbit, receiver, orbit.getFrequencyKhz(), overhead, underwater);
            relativePower += fraction * Math.pow(10, (strength - noise) / 10);
        }
        return noise + 10 * Math.log10(relativePower);
    }

    static double overlapFraction(int center, int width, int sourceCenter, int sourceWidth) {
        double left = Math.max(center - width / 2.0, sourceCenter - sourceWidth / 2.0);
        double right = Math.min(center + width / 2.0, sourceCenter + sourceWidth / 2.0);
        return Math.max(0, right - left) / sourceWidth;
    }

    private static synchronized NavigableMap<Integer, List<BlockPos>> index(Level level) {
        Index current = INDEXES.get(level);
        long tick = level.getGameTime(), revision = SignalNetwork.revision(level);
        if (current != null && current.tick == tick && current.revision == revision) return current.frequencies;
        NavigableMap<Integer, List<BlockPos>> frequencies = new TreeMap<>();
        for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof TransmitterBlockEntity transmitter) {
                frequencies.computeIfAbsent(transmitter.getFrequencyKhz(), ignored -> new ArrayList<>()).add(pos);
            }
        }
        INDEXES.put(level, new Index(tick, revision, frequencies));
        return frequencies;
    }
}
