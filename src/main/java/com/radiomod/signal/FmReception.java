package com.radiomod.signal;

import com.radiomod.blockentity.TransmitterBlockEntity;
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
            return SignalMath.calculateOrbitalFmDbuv(tx.getPowerW(), tx.hasAntennaConnected(),
                    tx.getFrequencyKhz(), frequency, broadcast.position, receiver, overhead, underwater,
                    loss + directionLoss) + tx.antennaGainToward(receiver);
        }
        double signal = SignalMath.calculateSignalDbuv(tx.getPowerW(), tx.getFrequencyKhz(), frequency,
                tx.hasAntennaConnected(), tx.isDirectionalEnabled(), tx.getDirectionDegrees(), position(tx), receiver,
                overhead, underwater) + tx.antennaGainToward(receiver);
        signal = MeteorScatter.signal(level, tx, receiver, frequency, signal, underwater);
        return SignalMath.applyFmEnvironment(level, receiver, signal);
    }

    static double weatherLoss(double rain, double thunder, double height, double horizontalDistance) {
        double vertical = Math.max(100, height);
        double pathFactor = 1 + .65 * (1 - vertical / Math.hypot(vertical, horizontalDistance));
        return pathFactor * (3 * rain + 5 * thunder);
    }
}
