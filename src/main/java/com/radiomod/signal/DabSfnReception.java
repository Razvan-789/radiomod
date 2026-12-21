package com.radiomod.signal;

import com.radiomod.blockentity.DabServerBlockEntity;
import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.server.TerrainSurvey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Combines synchronized transmitters carrying the same multiplex on one frequency. */
public final class DabSfnReception {
    private static final double TII_MIN_SNR_DB = 4.0;

    private DabSfnReception() {
    }

    /** A nonpositive receiver frequency measures each group at its own transmission frequency. */
    public static List<Group> scan(Player player, int overhead, int receiverFrequencyKhz) {
        double speed = ReceptionEnvironment.speedBlocksPerSecond(player);
        if (speed > 84.0) {
            return List.of();
        }
        ReceptionEnvironment.Sample environment = ReceptionEnvironment.sample(player.level(), player.position());
        double speedPenalty = Math.pow(speed / 84.0, 2) * 7.0;
        double multipathGain = Math.min(2.5, environment.multipath() * 0.45);
        double noise = SignalMath.calculateNoiseFloorDbuv(player.position());
        return scan(player.level(), player.position(), overhead, receiverFrequencyKhz, player.isUnderWater())
                .stream().map(group -> {
                    double signal = group.signalDbuv();
                    double snr = Math.min(SignalMath.MAX_DAB_SNR_DB,
                            SignalMath.calculateDabSnrDb(signal, noise) + multipathGain - speedPenalty);
                    return new Group(group.frequencyKhz(), group.transmitter(), group.ensemble(),
                            signal, snr, group.transmitterCount(), group.members(), group.noiseDbuv(), multipathGain - speedPenalty);
                }).toList();
    }

    /** Static receivers are not subject to player or vehicle speed limits. */
    public static List<Group> scan(Level level, Vec3 receiver, int overhead,
                                   int receiverFrequencyKhz, boolean underwater) {
        return scan(level, receiver, overhead, receiverFrequencyKhz, underwater, null, null);
    }

    public static List<Group> scan(Level level, Vec3 receiver, int overhead,
                                   int receiverFrequencyKhz, boolean underwater,
                                   BlockPos receiverAntennaPos, BlockPos receiverBlockPos) {
        if (OrbitFm.isOrbit(level)) return List.of();
        Map<String, Aggregate> aggregates = new HashMap<>();
        double noise = SignalMath.calculateNoiseFloorDbuv(receiver);
        for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
            if (!(level.getBlockEntity(pos) instanceof DabTransmitterBlockEntity transmitter)) {
                continue;
            }
            DabServerBlockEntity.DabEnsembleDefinition ensemble = transmitter.resolveBroadcastMux();
            if (ensemble == null) {
                continue;
            }
            int frequency = transmitter.getFrequencyKhz();
            int receiveFrequency = receiverFrequencyKhz > 0 ? receiverFrequencyKhz : frequency;
            boolean connected = transmitter.hasAntennaConnected();
            double signal = SignalMath.calculateDabSignalDbuv(transmitter.getPowerW(), frequency,
                    receiveFrequency, connected, transmitter.isDirectionalEnabled(),
                    transmitter.getDirectionDegrees(), Vec3.atCenterOf(pos), receiver, overhead, underwater)
                    + transmitter.antennaGainToward(receiver);
            double receiveGain = 0;
            if (receiverBlockPos != null) {
                receiveGain = SignalMath.linkedAntennaGainDb(level, receiverAntennaPos,
                        receiverBlockPos, Vec3.atCenterOf(pos));
            }
            BlockPos antenna = connected ? transmitter.getAntennaPos() : pos;
            signal -= TerrainSurvey.lossDb(level, MovingRadioPositions.world(level, antenna), receiver,
                    frequency, SignalMath.calculateDabSnrDb(signal + receiveGain, noise));
            if (Math.abs(frequency - receiveFrequency) < 800)
                signal = PropagationEffects.dab(level, pos, receiver, frequency, signal, underwater);
            signal += receiveGain;
            String key = frequency + ":" + ensemble.id();
            if (ensemble.stations().stream().anyMatch(station -> station.version() == null))
                key += ":" + transmitter.getDabVersion();
            if (ensemble.stations().stream().anyMatch(station -> station.protection() == null))
                key += ":" + transmitter.getErrorCorrection();
            aggregates.computeIfAbsent(key, ignored -> new Aggregate(frequency, transmitter, ensemble))
                    .add(transmitter, signal);
        }
        List<Group> result = new ArrayList<>(aggregates.size());
        for (Aggregate aggregate : aggregates.values()) {
            double combined = aggregate.strongestSignal + 10.0 * Math.log10(aggregate.relativePowerSum);
            result.add(new Group(aggregate.frequency, aggregate.strongestTransmitter, aggregate.ensemble,
                    combined, SignalMath.calculateDabSnrDb(combined, noise), aggregate.count,
                    aggregate.members.stream()
                            .sorted(Comparator.comparingDouble(Member::signalDbuv).reversed())
                            .map(member -> new MemberSignal(member.transmitter(), member.signalDbuv(),
                                    member.signalDbuv() - aggregate.strongestSignal))
                            .toList(), noise, 0));
        }
        return result;
    }

    public record Group(int frequencyKhz, DabTransmitterBlockEntity transmitter,
                        DabServerBlockEntity.DabEnsembleDefinition ensemble,
                        double signalDbuv, double snrDb, int transmitterCount, List<MemberSignal> members,
                        double noiseDbuv, double snrAdjustment) {
        public List<TiiSignal> tiiSignals() {
            return tiiSignals(0);
        }

        public List<TiiSignal> tiiSignals(double receiverLoss) {
            var detected = new ArrayList<TiiSignal>();
            for (MemberSignal member : members) {
                double snr = Math.min(SignalMath.MAX_DAB_SNR_DB,
                        SignalMath.calculateDabSnrDb(member.signalDbuv() - receiverLoss, noiseDbuv) + snrAdjustment);
                if (snr >= TII_MIN_SNR_DB) {
                    detected.add(new TiiSignal(member.transmitter().getTiiCode(), member.relativeDb(), member.transmitter(), snr));
                }
            }
            return detected;
        }
    }

    private record MemberSignal(DabTransmitterBlockEntity transmitter, double signalDbuv, double relativeDb) { }

    public record TiiSignal(String code, double relativeDb, DabTransmitterBlockEntity transmitter, double snrDb) {
    }

    private record Member(DabTransmitterBlockEntity transmitter, double signalDbuv) {
    }

    private static final class Aggregate {
        private final int frequency;
        private final DabServerBlockEntity.DabEnsembleDefinition ensemble;
        private DabTransmitterBlockEntity strongestTransmitter;
        private double strongestSignal = Double.NEGATIVE_INFINITY;
        private double relativePowerSum;
        private int count;
        private final List<Member> members = new ArrayList<>();

        private Aggregate(int frequency, DabTransmitterBlockEntity transmitter,
                          DabServerBlockEntity.DabEnsembleDefinition ensemble) {
            this.frequency = frequency;
            this.strongestTransmitter = transmitter;
            this.ensemble = ensemble;
        }

        private void add(DabTransmitterBlockEntity transmitter, double signal) {
            members.add(new Member(transmitter, signal));
            count++;
            if (signal > strongestSignal) {
                relativePowerSum = count == 1 ? 1.0
                        : relativePowerSum * Math.pow(10.0, (strongestSignal - signal) / 10.0) + 1.0;
                strongestSignal = signal;
                strongestTransmitter = transmitter;
            } else {
                relativePowerSum += Math.pow(10.0, (signal - strongestSignal) / 10.0);
            }
        }
    }
}
