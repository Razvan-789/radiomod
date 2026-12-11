package com.radiomod.server;

import com.radiomod.Config;
import com.radiomod.network.RequestTiiMapPayload;
import com.radiomod.network.SyncTiiMapPayload;
import com.radiomod.signal.DabSfnReception;
import com.radiomod.signal.MovingRadioPositions;
import com.radiomod.signal.SignalMath;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public final class TiiMap {
    private TiiMap() { }

    public static void send(ServerPlayer player, RequestTiiMapPayload request, ServerLevel level, Vec3 point,
                            int frequency, DabSfnReception.Group group, double receiverLoss) {
        double noise = SignalMath.calculateNoiseFloorDbuv(point);
        List<SyncTiiMapPayload.Transmitter> entries = new ArrayList<>();
        double snr = -30;
        if (group != null) {
            snr = receiverLoss == 0 ? group.snrDb() : SignalMath.calculateDabSnrDb(group.signalDbuv() - receiverLoss, noise);
            if (snr >= 0) {
                for (var member : group.tiiSignals()) {
                    if (entries.size() >= SyncTiiMapPayload.MAX_TRANSMITTERS) break;
                    double memberSnr = SignalMath.calculateDabSnrDb(member.signalDbuv() - receiverLoss, noise);
                    if (memberSnr < -20) continue;
                    var tx = member.transmitter();
                    Vec3 position = MovingRadioPositions.world(level,
                            tx.hasAntennaConnected() ? tx.getAntennaPos() : tx.getBlockPos());
                    String site = tx.getSiteName();
                    if (site.isBlank()) site = tx.getBlockPos().toShortString();
                    entries.add(new SyncTiiMapPayload.Transmitter(member.code(), site, position,
                            member.relativeDb(), memberSnr));
                }
            }
        }
        double aspect = request.aspect() / 1024.0;
        int span = request.span();
        int x = request.x(), z = request.z();
        if (span == -1) {
            double left = point.x, right = point.x, top = point.z, bottom = point.z;
            for (var tx : entries) {
                left = Math.min(left, tx.position().x);
                right = Math.max(right, tx.position().x);
                top = Math.min(top, tx.position().z);
                bottom = Math.max(bottom, tx.position().z);
            }
            span = (int) Math.clamp(Math.ceil(Math.max((right - left) / aspect, bottom - top) * 1.4),
                    512, SyncTiiMapPayload.MAX_SPAN);
            x = (int) Math.floor((left + right - Math.round(span * aspect)) / 2);
            z = (int) Math.floor((top + bottom - span) / 2);
        }
        if (span != 0 && (span < SyncTiiMapPayload.MIN_SPAN || span > SyncTiiMapPayload.MAX_SPAN
                || Math.abs((long) x) > 30_100_000 || Math.abs((long) z) > 30_100_000)) return;
        int horizontalSpan = (int) Math.round(span * aspect);
        short[] heights = span == 0 ? new short[0] : TerrainSurvey.mapHeights(level, x, z, horizontalSpan, span,
                SyncTiiMapPayload.COLUMNS, SyncTiiMapPayload.ROWS);
        String ensemble = group == null ? "" : group.ensemble().name();
        PacketDistributor.sendToPlayer(player, new SyncTiiMapPayload(request.containerId(),
                level.dimension().location().toString(), point, frequency,
                ensemble.substring(0, Math.min(64, ensemble.length())),
                group == null ? 0 : group.transmitter().getEnsembleId(), snr,
                Config.getKilometersPerBlock(), List.copyOf(entries), x, z, span, horizontalSpan, heights));
    }
}
