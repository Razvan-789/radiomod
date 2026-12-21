package com.radiomod.signal;

import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.server.TerrainSurvey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Analogue FM sources visible to a receiver, including detached orbital broadcasts. */
public final class FmReception {
    private FmReception() {}

    public static List<TransmitterBlockEntity> transmitters(Level level) {
        List<TransmitterBlockEntity> result = new ArrayList<>();
        boolean orbit = OrbitFm.isOrbit(level);
        Level terrestrial = orbit && level instanceof ServerLevel server ? server.getServer().overworld() : level;
        if (!orbit || terrestrial != level) {
            for (BlockPos pos : SignalNetwork.getTransmitters(terrestrial)) {
                if ((terrestrial.hasChunkAt(pos) || MovingRadioPositions.isOnContraption(terrestrial, pos))
                        && terrestrial.getBlockEntity(pos) instanceof TransmitterBlockEntity tx) result.add(tx);
            }
        }
        result.addAll(OrbitFm.broadcasts(level));
        return result;
    }

    public static Vec3 position(TransmitterBlockEntity tx) {
        return tx instanceof OrbitFm.Broadcast broadcast ? broadcast.position
                : MovingRadioPositions.world(tx.getLevel(), tx.getBlockPos());
    }

    public static Vec3 antennaPosition(TransmitterBlockEntity tx) {
        return tx instanceof OrbitFm.Broadcast || !tx.hasAntennaConnected()
                ? position(tx) : MovingRadioPositions.world(tx.getLevel(), tx.getAntennaPos());
    }

    public static String sourceId(TransmitterBlockEntity tx) {
        return tx instanceof OrbitFm.Broadcast broadcast ? "orbit/" + broadcast.id() : Long.toString(tx.getBlockPos().asLong());
    }

    public static double signal(Level level, TransmitterBlockEntity tx, Vec3 receiver,
                                int frequency, int overhead, boolean underwater) {
        boolean inOrbit = OrbitFm.isOrbit(level);
        if (tx instanceof OrbitFm.Broadcast broadcast) {
            double loss = weatherLoss(level.getRainLevel(1), level.getThunderLevel(1),
                    broadcast.position.y - receiver.y, Math.hypot(broadcast.position.x - receiver.x,
                            broadcast.position.z - receiver.z));
            double directionLoss = SignalMath.calculateDirectionalityPenaltyDb(tx.isDirectionalEnabled(),
                    tx.getDirectionDegrees(), broadcast.position, broadcast.localTarget(receiver));
            double signal = SignalMath.calculateOrbitalFmDbuv(tx.getPowerW(), tx.hasAntennaConnected(),
                    tx.getFrequencyKhz(), frequency, broadcast.position, receiver, overhead, underwater,
                    (inOrbit ? 0 : loss) + directionLoss, !inOrbit) + tx.antennaGainToward(receiver);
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
        if (inOrbit) {
            Level sourceLevel = tx.getLevel();
            Vec3 source = MovingRadioPositions.world(sourceLevel, antenna);
            double pathLoss = TerrainSurvey.lossDb(sourceLevel, source, receiver, tx.getFrequencyKhz(), snr);
            double heightLoss = 20 * Math.log10(Math.max(1, Math.abs(receiver.y - source.y) / 1_000));
            double fading = Math.sin(receiver.x * .015 + receiver.z * .021 + receiver.y * .03);
            return signal - 40 - heightLoss - pathLoss - 4 * fading;
        }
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
