package com.radiomod.signal;

import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.server.TerrainSurvey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Analogue FM sources visible to a receiver, including detached orbital broadcasts. */
public final class FmReception {
    private FmReception() {}

    public static List<TransmitterBlockEntity> transmitters(Level level) {
        List<TransmitterBlockEntity> result = new ArrayList<>();
        for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
            if (level.getBlockEntity(pos) instanceof TransmitterBlockEntity tx) result.add(tx);
        }
        result.addAll(OrbitFm.broadcasts(level));
        return result;
    }

    public static Vec3 position(TransmitterBlockEntity tx) {
        return tx instanceof OrbitFm.Broadcast broadcast ? broadcast.position : Vec3.atCenterOf(tx.getBlockPos());
    }

    public static String sourceId(TransmitterBlockEntity tx) {
        return tx instanceof OrbitFm.Broadcast broadcast ? "orbit/" + broadcast.id() : Long.toString(tx.getBlockPos().asLong());
    }

    public static double signal(Level level, TransmitterBlockEntity tx, Vec3 receiver,
                                int frequency, int overhead, boolean underwater) {
        if (tx instanceof OrbitFm.Broadcast broadcast) {
            double loss = weatherLoss(level.getRainLevel(1), level.getThunderLevel(1),
                    broadcast.position.y - receiver.y, Math.hypot(broadcast.position.x - receiver.x,
                            broadcast.position.z - receiver.z));
            double directionLoss = SignalMath.calculateDirectionalityPenaltyDb(tx.isDirectionalEnabled(),
                    tx.getDirectionDegrees(), broadcast.position, broadcast.localTarget(receiver));
            double signal = SignalMath.calculateOrbitalFmDbuv(tx.getPowerW(), tx.hasAntennaConnected(),
                    tx.getFrequencyKhz(), frequency, broadcast.position, receiver, overhead, underwater,
                    loss + directionLoss) + tx.antennaGainToward(receiver);
            return signal - TerrainSurvey.lossDb(level, broadcast.position, receiver, tx.getFrequencyKhz(),
                    SignalMath.calculateSnrDb(signal, SignalMath.calculateNoiseFloorDbuv(receiver)));
        }
        boolean connected = tx.hasAntennaConnected();
        double signal = SignalMath.calculateSignalDbuv(tx.getPowerW(), tx.getFrequencyKhz(), frequency,
                connected, tx.isDirectionalEnabled(), tx.getDirectionDegrees(), position(tx), receiver,
                overhead, underwater) + tx.antennaGainToward(receiver);
        double environmentLoss = ReceptionEnvironment.sample(level, receiver).multipath() * 1.5;
        double snr = SignalMath.calculateSnrDb(signal - environmentLoss, SignalMath.calculateNoiseFloorDbuv(receiver));
        BlockPos antenna = connected ? tx.getAntennaPos() : tx.getBlockPos();
        signal -= TerrainSurvey.lossDb(level, MovingRadioPositions.world(level, antenna),
                receiver, tx.getFrequencyKhz(), snr);
        signal = MeteorScatter.signal(level, tx, receiver, frequency, signal, underwater);
        return signal - environmentLoss;
    }

    static double weatherLoss(double rain, double thunder, double height, double horizontalDistance) {
        double vertical = Math.max(100, height);
        double pathFactor = 1 + .65 * (1 - vertical / Math.hypot(vertical, horizontalDistance));
        return pathFactor * (3 * rain + 5 * thunder);
    }
}
