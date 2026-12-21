package com.radiomod.server;

import com.radiomod.Config;
import com.radiomod.Radio;
import com.radiomod.blockentity.Dx3ReceiverBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.item.RadioItem;
import com.radiomod.network.RequestTiiMapPayload;
import com.radiomod.network.SyncTiiMapPayload;
import com.radiomod.signal.DabSfnReception;
import com.radiomod.signal.DabChannel;
import com.radiomod.signal.Dx3Catalog;
import com.radiomod.signal.FmReception;
import com.radiomod.signal.FmSidebandInterference;
import com.radiomod.signal.MovingRadioPositions;
import com.radiomod.signal.SignalMath;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public final class TiiMap {
    private static final Map<ServerPlayer, Integer> LAST_PIN_UPDATE = new WeakHashMap<>();
    private record FmSignal(TransmitterBlockEntity transmitter, double strength) {}

    private TiiMap() { }

    public static void sendPinned(ServerPlayer player, RequestTiiMapPayload request) {
        if (request.span() != -1 || !player.getInventory().contains(new ItemStack(Radio.DX3_RADIO_ITEM.get()))
                || player.tickCount - LAST_PIN_UPDATE.getOrDefault(player, -20) < 20) return;
        LAST_PIN_UPDATE.put(player, player.tickCount);
        sendDx3(player, request, null);
    }

    public static void sendDx3(ServerPlayer player, RequestTiiMapPayload request, Dx3ReceiverBlockEntity block) {
        var level = player.serverLevel();
        Vec3 point = block == null ? player.position() : block.receptionPoint();
        int mode = RadioItem.getMode(player);
        boolean dab = block == null ? RadioItem.isDx3Selected(player) && mode == RadioItem.MODE_DAB : block.isDab();
        if (!dab && (block != null || mode == RadioItem.MODE_FM)) {
            sendFm(player, request, level, point, block);
            return;
        }
        int frequency = dab ? DabChannel.byIndex(block == null
                ? RadioItem.getDabChannelIndex(player) : block.getChannelIndex()).frequencyKhz() : 0;
        send(player, request, level, point, frequency,
                dab ? tunedGroup(player, point, frequency, block) : null, block == null ? 0 : block.receiverLossDb());
    }

    private static DabSfnReception.Group tunedGroup(ServerPlayer viewer, Vec3 point, int frequency,
                                                    Dx3ReceiverBlockEntity block) {
        String mux = block == null ? RadioItem.getDabStationMux(viewer) : block.getMux();
        String sid = block == null ? RadioItem.getDabStationSid(viewer) : block.getSid();
        int overhead = SignalMath.countOverheadBlocks(viewer.level(), point);
        var groups = block == null ? DabSfnReception.scan(viewer, overhead, frequency)
                : DabSfnReception.scan(viewer.level(), point, overhead, frequency, false,
                        block.getAntennaPos(), block.getBlockPos());
        return groups.stream().filter(group -> group.frequencyKhz() == frequency
                && (mux.isBlank() || mux.equals(group.ensemble().name()))
                && (sid.isBlank() || group.ensemble().stations().stream()
                        .anyMatch(station -> sid.equalsIgnoreCase(station.sid()))))
                .max(Comparator.comparingDouble(DabSfnReception.Group::signalDbuv)).orElse(null);
    }

    private static void sendFm(ServerPlayer player, RequestTiiMapPayload request, ServerLevel level, Vec3 point,
                               Dx3ReceiverBlockEntity block) {
        int frequency = block == null ? RadioItem.getFrequencyKhz(player) : block.getFrequencyKhz();
        int overhead = SignalMath.countOverheadBlocks(level, point);
        double noise = SignalMath.calculateNoiseFloorDbuv(point);
        boolean underwater = block == null && player.isUnderWater();
        var candidates = new ArrayList<FmSignal>();
        for (var tx : FmReception.transmitters(level)) {
            if (tx.getFrequencyKhz() != frequency) continue;
            if (block != null && !block.getPi().isBlank() && !block.getPi().equalsIgnoreCase(tx.getRdsPi())) continue;
            double strength = FmReception.signal(level, tx, point, frequency, overhead, underwater);
            if (block != null) strength += block.antennaGainToward(FmReception.position(tx)) - block.receiverLossDb();
            if (strength >= -12) candidates.add(new FmSignal(tx, strength));
        }
        candidates.sort(Comparator.comparingDouble(FmSignal::strength).reversed());
        var entries = new ArrayList<SyncTiiMapPayload.Transmitter>();
        double strongest = candidates.isEmpty() ? noise : candidates.getFirst().strength();
        for (FmSignal candidate : candidates.subList(0, Math.min(candidates.size(), SyncTiiMapPayload.MAX_TRANSMITTERS))) {
            var tx = candidate.transmitter();
            double strength = candidate.strength();
            double snr = FmSidebandInterference.analogueSnr(level, point, underwater, tx, frequency, 180, strength, noise);
            int ber = tx.isRdsEnabled() ? Dx3Catalog.rdsBerPercent(strength, snr) : -1;
            String ps = ber >= 0 && ber <= 98 ? Dx3Catalog.firstPsFrame(tx) : "";
            String name = ps.isBlank() ? "FM" : ps;
            String site = tx.getSiteName();
            if (site.isBlank()) site = tx.getBlockPos().toShortString();
            entries.add(new SyncTiiMapPayload.Transmitter(name, site, FmReception.antennaPosition(tx),
                    strength - strongest, snr, strength, ber));
        }
        sendMap(player, request, level, point, frequency, "", 0, Double.NaN, true, strongest, entries);
    }
    public static void send(ServerPlayer player, RequestTiiMapPayload request, ServerLevel level, Vec3 point,
                            int frequency, DabSfnReception.Group group, double receiverLoss) {
        double noise = SignalMath.calculateNoiseFloorDbuv(point);
        List<SyncTiiMapPayload.Transmitter> entries = new ArrayList<>();
        double snr = -30;
        if (group != null) {
            snr = receiverLoss == 0 ? group.snrDb() : SignalMath.calculateDabSnrDb(group.signalDbuv() - receiverLoss, noise);
            if (snr >= 0) {
                for (var member : group.tiiSignals(receiverLoss)) {
                    if (entries.size() >= SyncTiiMapPayload.MAX_TRANSMITTERS) break;
                    var tx = member.transmitter();
                    Vec3 position = MovingRadioPositions.world(level,
                            tx.hasAntennaConnected() ? tx.getAntennaPos() : tx.getBlockPos());
                    String site = tx.getSiteName();
                    if (site.isBlank()) site = tx.getBlockPos().toShortString();
                    entries.add(new SyncTiiMapPayload.Transmitter(member.code(), site, position,
                            member.relativeDb(), member.snrDb(), Double.NaN, -1));
                }
            }
        }
        sendMap(player, request, level, point, frequency, group == null ? "" : group.ensemble().name(),
                group == null ? 0 : group.ensemble().ensembleId(), snr, false, Double.NaN, entries);
    }

    private static void sendMap(ServerPlayer player, RequestTiiMapPayload request, ServerLevel level, Vec3 point,
                                int frequency, String ensemble, int eid, double snr, boolean fm, double signal,
                                List<SyncTiiMapPayload.Transmitter> entries) {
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
        PacketDistributor.sendToPlayer(player, new SyncTiiMapPayload(request.containerId(),
                level.dimension().location().toString(), point, frequency,
                ensemble.substring(0, Math.min(64, ensemble.length())),
                eid, snr, Config.getKilometersPerBlock(), fm, signal, List.copyOf(entries), x, z, span, horizontalSpan, heights));
    }
}
