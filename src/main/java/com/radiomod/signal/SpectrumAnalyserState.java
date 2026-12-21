package com.radiomod.signal;

import com.radiomod.Radio;
import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.blockentity.DabServerBlockEntity;
import com.radiomod.blockentity.DrmTransmitterBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.blockentity.VorTransmitterBlockEntity;
import com.radiomod.blockentity.WebserverBlockEntity;
import com.radiomod.server.TerrainSurvey;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import com.radiomod.network.SyncSpectrumPayload;
import com.radiomod.server.ServerAudioProxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;

/** Server-owned tuning and received transmitter readings. Visual noise is client-only. */
public final class SpectrumAnalyserState {
    public static final int SAT_BAND = 5;
    public static final String ANTENNA_REQUIRED = "Link an antenna to the laptop";
    private static final Map<UUID, Settings> SETTINGS = new HashMap<>();
    private static SyncSpectrumPayload clientSnapshot;
    private static long clientUpdatedAt;

    private SpectrumAnalyserState() { }

    public static final class Settings {
        public int band = 1; // FM, DAB, DRM, VOR, ADS-B, SAT; selected by frequency
        public int selectedService;
        private boolean fmDataOnly;
        public final int[] centers = {101_700, 220_352, 1_000, 113_000, 1_090_000, 136_500};
        public final int[] spans = {2_000, 4_000, 100, 2_000, 2_000, 100};
        public final int[] bandwidths = {200, 1_536, 10, 50, 1_000, 10};

        public CompoundTag save() {
            var tag = new CompoundTag();
            tag.putInt("Band", band);
            tag.putInt("Service", selectedService);
            tag.putIntArray("Centers", centers);
            tag.putIntArray("Spans", spans);
            tag.putIntArray("Bandwidths", bandwidths);
            return tag;
        }

        public void load(CompoundTag tag) {
            if (tag.contains("Band")) band = Math.clamp(tag.getInt("Band"), 0, centers.length - 1);
            selectedService = Math.clamp(tag.getInt("Service"), 0, 31);
            int[] frequencies = tag.getIntArray("Centers");
            int[] widths = tag.getIntArray("Spans");
            int[] filters = tag.getIntArray("Bandwidths");
            for (int i = 0; i < centers.length; i++) {
                if (i < frequencies.length) centers[i] = Math.clamp(frequencies[i], min(i), max(i));
                if (i < widths.length) spans[i] = Math.clamp(widths[i], minSpan(i), maxSpan(i));
                if (i < filters.length) bandwidths[i] = Math.clamp(filters[i], minBandwidth(i), maxBandwidth(i));
            }
        }
    }

    public static Settings settings(Player player) {
        return SETTINGS.computeIfAbsent(player.getUUID(), ignored -> new Settings());
    }

    public static boolean hasAnalyser(Player player) {
        return player.getInventory().contains(new ItemStack(Radio.SPECTRUM_ANALYSER_ITEM.get()));
    }

    public static void updateClient(SyncSpectrumPayload value) {
        clientSnapshot = value;
        clientUpdatedAt = System.currentTimeMillis();
    }

    public static void clearClient() {
        clientSnapshot = null;
        clientUpdatedAt = 0;
    }

    public static void clearRds(Player player) {
        SpectrumRdsDecoder.clear(player);
    }

    public static SyncSpectrumPayload freshClient() {
        return System.currentTimeMillis() - clientUpdatedAt < 2500 ? clientSnapshot : null;
    }

    public static int bandFor(int khz) {
        if (khz >= 140 && khz <= 30_000) return 2;
        if (khz >= 65_000 && khz < 108_000) return 0;
        if (khz >= 108_000 && khz <= 117_950) return 3;
        if (khz >= SatelliteReception.MIN_KHZ && khz <= SatelliteReception.MAX_KHZ) return SAT_BAND;
        if (khz >= 174_000 && khz <= 240_000) return 1;
        if (khz >= 1_089_000 && khz <= 1_091_000) return 4;
        return -1;
    }
    public static int min(int band) { return new int[]{65_000, 174_000, 140, 108_000, 1_089_000, SatelliteReception.MIN_KHZ}[band]; }
    public static int max(int band) { return new int[]{107_999, 240_000, 30_000, 117_950, 1_091_000, SatelliteReception.MAX_KHZ}[band]; }
    public static int minSpan(int band) { return new int[]{500, 2_000, 25, 500, 500, 25}[band]; }
    public static int maxSpan(int band) { return new int[]{10_000, 12_000, 5_000, 10_000, 5_000, 2_000}[band]; }
    public static int minBandwidth(int band) { return new int[]{50, 500, 5, 25, 250, 5}[band]; }
    public static int maxBandwidth(int band) { return new int[]{1_000, 2_000, 20, 200, 2_000, 50}[band]; }
    public static int bandwidthStep(int band) { return new int[]{50, 250, 5, 25, 250, 5}[band]; }
    public static int tuneStep(int band) { return new int[]{100, 100, 5, 50, 1_000, 5}[band]; }
    public static void tune(Settings s, int khz) {
        int band = bandFor(khz);
        if (band < 0) return;
        if (s.band != band || s.centers[band] != khz) s.selectedService = 0;
        s.band = band;
        s.centers[band] = khz;
    }

    public static SyncSpectrumPayload sample(Player player) {
        return sample(player, null);
    }

    public static SyncSpectrumPayload sample(Player player, WebserverBlockEntity laptop) {
        Settings s = laptop == null ? settings(player) : laptop.spectrumSettings();
        var level = player.level();
        boolean connected = laptop == null || laptop.hasAntennaConnected();
        BlockPos receivePos = laptop == null ? player.blockPosition() : laptop.receivePos();
        Vec3 receiver = laptop == null ? player.position() : MovingRadioPositions.world(level, receivePos);
        boolean underwater = laptop == null ? player.isUnderWater()
                : level.getFluidState(receivePos).is(net.minecraft.tags.FluidTags.WATER);
        int band = s.band, center = s.centers[band], span = s.spans[band];
        int overhead = connected ? SignalMath.countOverheadBlocks(level, receiver) : 0;
        ReceptionEnvironment.Sample environment = ReceptionEnvironment.sample(level, receiver);
        double speed = laptop == null ? ReceptionEnvironment.speedBlocksPerSecond(player) : 0;
        int speedTenths = (int) Math.round(speed * 10);
        double floor = SignalMath.calculateNoiseFloorDbuv(receiver);
        if (!connected) {
            int noise = (int) Math.round(floor * 10);
            return new SyncSpectrumPayload(band, center, span, s.bandwidths[band], noise, noise, 0,
                    List.of(), false, noise, 0, "", "", SyncSpectrumPayload.RdsReading.EMPTY,
                    ANTENNA_REQUIRED, List.of(), 0, 0, 0, 0, false,
                    SyncSpectrumPayload.FmPlusReading.EMPTY, SyncSpectrumPayload.NO_FM_MPX);
        }
        double tunedSignal = Double.NEGATIVE_INFINITY;
        double tunedDabSnr = 0;
        boolean signalPresent = false;
        String sourceUrl = "";
        String serviceInfo = "";
        int adsbContacts = 0;
        boolean dabPlus = true;
        int dabBitrate = 64;
        int dabCorrection = 2;
        int drmBitrate = 32;
        List<SyncSpectrumPayload.Service> services = new ArrayList<>();
        BlockEntity tunedDigital = null;
        String playbackLabel = "";
        TransmitterBlockEntity tunedFm = null;
        BlockPos tunedFmPos = null;
        List<SyncSpectrumPayload.Carrier> carriers = new ArrayList<>();
        if (band == 1) {
            DabSfnReception.Group selected = null;
            var received = laptop == null ? DabSfnReception.scan(player, overhead, 0)
                    : DabSfnReception.scan(level, receiver, overhead, 0, underwater, receivePos, laptop.getBlockPos());
            for (DabSfnReception.Group group : received) {
                if (Math.abs(group.frequencyKhz() - center) > span / 2 + 1_000) continue;
                carriers.add(new SyncSpectrumPayload.Carrier(group.frequencyKhz(), 1_536,
                        (int) Math.round(group.signalDbuv() * 10), 1));
                if (Math.abs(group.frequencyKhz() - center) <= 100
                        && s.bandwidths[band] >= 1_536 && group.signalDbuv() > tunedSignal) {
                    tunedSignal = group.signalDbuv();
                    tunedDabSnr = group.snrDb();
                    selected = group;
                }
            }
            if (selected != null) {
                var tx = selected.transmitter();
                serviceInfo = selected.ensemble().name();
                var tii = selected.tiiSignals();
                if (!tii.isEmpty()) serviceInfo += "  TII " + tii.getFirst().code();
                List<DabServerBlockEntity.DabStationDefinition> stations = selected.ensemble().stations();
                s.selectedService = Math.clamp(s.selectedService, 0, Math.max(0, stations.size() - 1));
                for (int i = 0; i < Math.min(32, stations.size()); i++) {
                    var station = stations.get(i);
                    services.add(new SyncSpectrumPayload.Service(station.label(),
                            station.version(tx).getLabel() + "  " + station.audioKbps(tx) + " kbps  " + station.protection(tx).getLabel() + "  SID " + station.sid()
                                    + (station.lic().isBlank() ? "" : "  LIC " + station.lic()),
                            i == s.selectedService));
                }
                if (!stations.isEmpty()) {
                    var station = stations.get(s.selectedService);
                    var protection = station.protection(tx);
                    signalPresent = protection.decodeState(selected.signalDbuv(), selected.snrDb()) > 0;
                    if (signalPresent) {
                        sourceUrl = station.streamUrl().trim();
                        tunedDigital = tx;
                        playbackLabel = station.label();
                    }
                    dabCorrection = protection.ordinal();
                    dabPlus = station.version(tx) == DabVersion.DAB_PLUS;
                    dabBitrate = station.audioKbps(tx);
                    serviceInfo = "LIC " + (station.lic().isBlank() ? "—" : station.lic()) + "  "
                            + serviceInfo + "  " + station.label() + "  " + dabBitrate + " kbps  " + protection.getLabel();
                }
            }
        } else if (band == 0) {
            for (TransmitterBlockEntity tx : FmReception.transmitters(level)) {
                if (Math.abs(tx.getFrequencyKhz() - center) > span / 2 + 300) continue;
                Vec3 source = FmReception.position(tx);
                double rxGain = receiveGain(laptop, receivePos, source);
                double strength = FmReception.signal(level, tx, receiver, tx.getFrequencyKhz(), overhead, underwater) + rxGain;
                carriers.add(new SyncSpectrumPayload.Carrier(tx.getFrequencyKhz(), 180,
                        (int) Math.round(strength * 10), 0));
                if (tx.fmPlus.enabled && !OrbitFm.isOrbit(level)) {
                    var plus = tx.fmPlus;
                    int bands = FmSidebandInterference.sidebandCount(plus);
                    int width = FmSidebandInterference.sidebandWidth(plus);
                    for (int side = 0; side < bands; side++) {
                        int sideCenter = FmSidebandInterference.sidebandCenter(tx.getFrequencyKhz(), plus, side);
                        carriers.add(new SyncSpectrumPayload.Carrier(sideCenter, width,
                                (int) Math.round((strength + plus.injectionDb) * 10), 1));
                    }
                }
                if (Math.abs(tx.getFrequencyKhz() - center) <= Math.min(100, s.bandwidths[band] / 2)) {
                    double tuned = FmReception.signal(level, tx, receiver, center, overhead, underwater) + rxGain;
                    tuned += 10 * Math.log10(Math.min(1.0, s.bandwidths[band] / 180.0));
                    if (tuned > tunedSignal) {
                        tunedSignal = tuned;
                        sourceUrl = tx.getStreamUrl() == null ? "" : tx.getStreamUrl().trim();
                        signalPresent = tuned >= -12;
                        tunedFm = tx;
                        tunedFmPos = tx.getBlockPos();
                    }
                }
            }
        } else if (band == 2) {
            for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
                if (level.getBlockEntity(pos) instanceof DrmTransmitterBlockEntity tx) {
                    if (Math.abs(tx.getFrequencyKhz() - center) > span / 2 + 30) continue;
                    double rxGain = receiveGain(laptop, receivePos, Vec3.atCenterOf(pos));
                    double strength = DrmSignal.signal(level, tx, receivePos,
                            tx.getFrequencyKhz(), underwater) + rxGain;
                    carriers.add(new SyncSpectrumPayload.Carrier(tx.getFrequencyKhz(), tx.getBandwidthKhz(),
                            (int) Math.round(strength * 10), 2));
                    double tuned = DrmSignal.signal(level, tx, receivePos,
                            center, underwater) + rxGain - (laptop == null ? 8 : 0);
                    if (s.bandwidths[band] >= tx.getBandwidthKhz()
                            && Math.abs(tx.getFrequencyKhz() - center) <= tx.getBandwidthKhz() / 2 + 2
                            && tuned > tunedSignal) {
                        tunedSignal = tuned;
                        double snr = Math.max(-20, Math.min(40, (tunedSignal - floor) * .48));
                        signalPresent = tunedSignal >= 5 && snr >= tx.getMinimumSnrDb();
                        if (signalPresent) {
                            sourceUrl = tx.getStreamUrl() == null ? "" : tx.getStreamUrl().trim();
                            drmBitrate = tx.getOpusBitrateKbps();
                            tunedDigital = tx;
                            playbackLabel = tx.getServiceLabel();
                            serviceInfo = "LIC " + (tx.getLic().isBlank() ? "—" : tx.getLic()) + "  "
                                    + tx.getServiceLabel() + "  " + tx.getShortLabel()
                                    + "  Mode " + tx.getModeLabel() + "  " + tx.getOpusBitrateKbps()
                                    + " kbps  " + tx.getBroadcastText();
                        }
                    }
                }
            }
        }
        if (band == 3 && level instanceof ServerLevel serverLevel) {
            for (BlockPos pos : VorNetwork.get(serverLevel)) {
                if (!(level.getBlockEntity(pos) instanceof VorTransmitterBlockEntity vor)
                        || !vor.hasAntennaConnected() || Math.abs(vor.frequencyKhz() - center) > span / 2 + 100) continue;
                var fix = VorReception.receive(serverLevel, receiver, vor.frequencyKhz());
                if (fix == null || !fix.transmitterPos().equals(pos)) continue;
                double strength = floor + Math.max(0, fix.snrDb());
                carriers.add(new SyncSpectrumPayload.Carrier(vor.frequencyKhz(), 30,
                        (int) Math.round(strength * 10), 3));
                if (Math.abs(vor.frequencyKhz() - center) <= s.bandwidths[band] / 2 && strength > tunedSignal) {
                    tunedSignal = strength; signalPresent = true;
                    serviceInfo = "VOR " + vor.identifier() + (fix.dme() ? "  DME " + (int) fix.dmeBlocks() + " blocks" : "");
                }
            }
        }
        if (band == 4 && level instanceof ServerLevel serverLevel && Math.abs(center - 1_090_000) <= span / 2 + 1_000) {
            var contacts = AdsbReception.receivePortable(serverLevel, receiver);
            adsbContacts = contacts.size();
            if (!contacts.isEmpty()) {
                double bestSnr = contacts.stream().mapToDouble(AdsbReception.Contact::snrDb).max().orElse(0);
                tunedSignal = floor + bestSnr;
                signalPresent = true;
                carriers.add(new SyncSpectrumPayload.Carrier(1_090_000, 1_000,
                        (int) Math.round(tunedSignal * 10), 4));
                serviceInfo = "ADS-B  " + contacts.size() + " receivable transponders";
            }
        }
        if (band == SAT_BAND && level instanceof ServerLevel serverLevel) {
            boolean dish = SatelliteReception.dishLinked(laptop);
            if (laptop != null && !dish) serviceInfo = "Link a Satellite Dish to decode SAT messages";
            double strongest = Double.NEGATIVE_INFINITY;
            double interference = Double.NEGATIVE_INFINITY;
            SatelliteReception.Reading selected = null;
            for (var tx : SatelliteReception.receive(serverLevel, receiver, dish, overhead)) {
                if (Math.abs(tx.frequency() - center) > span / 2 + SatelliteReception.BANDWIDTH_KHZ) continue;
                carriers.add(new SyncSpectrumPayload.Carrier(tx.frequency(), SatelliteReception.BANDWIDTH_KHZ,
                        (int) Math.round(tx.signal() * 10), SAT_BAND));
                if (2 * Math.abs(tx.frequency() - center) + SatelliteReception.BANDWIDTH_KHZ > s.bandwidths[band]) continue;
                if (tx.signal() > strongest) {
                    interference = strongest;
                    strongest = tx.signal();
                    selected = tx;
                } else interference = Math.max(interference, tx.signal());
            }
            if (selected != null) {
                tunedSignal = strongest;
                signalPresent = (laptop == null || dish) && strongest - Math.max(floor, interference) >= 6;
                if (signalPresent) serviceInfo = "SAT  " + selected.text();
                else if (laptop == null || dish) serviceInfo = "SAT  ·  Waiting for decode";
            }
        }
        carriers.sort(Comparator.comparingInt(SyncSpectrumPayload.Carrier::signalTenths).reversed());
        if (carriers.size() > 64) carriers = carriers.subList(0, 64);
        double captured = floor;
        for (SyncSpectrumPayload.Carrier carrier : carriers) {
            int separation = Math.abs(carrier.frequencyKhz() - center);
            int captureHalf = s.bandwidths[band] / 2 + carrier.widthKhz() / 2;
            if (separation <= captureHalf) {
                // Insufficient bandwidth loses some of the station's energy.
                double fraction = Math.min(1.0, s.bandwidths[band] / (double) carrier.widthKhz());
                captured = Math.max(captured, carrier.signalTenths() / 10.0 + 10 * Math.log10(fraction));
            }
        }
        double snr = band == 0 && tunedFm != null
                ? FmSidebandInterference.analogueSnr(level, receiver, underwater, tunedFm,
                        center, s.bandwidths[band], tunedSignal, floor)
                : band == 1 ? tunedDabSnr
                : Double.isFinite(tunedSignal) ? SignalMath.calculateSnrDb(tunedSignal, floor) : 0;
        int fmMpxSnr = band == 0 && signalPresent ? (int) Math.round(snr * 10)
                : SyncSpectrumPayload.NO_FM_MPX;
        SyncSpectrumPayload.RdsReading rds;
        Object decoder = laptop == null ? player : laptop;
        if (band == 0) rds = SpectrumRdsDecoder.sample(decoder, level.getGameTime(), tunedFmPos, tunedFm,
                center, tunedSignal, snr);
        else {
            SpectrumRdsDecoder.clear(decoder);
            rds = SyncSpectrumPayload.RdsReading.EMPTY;
        }
        if (serviceInfo.length() > 200) serviceInfo = serviceInfo.substring(0, 200);
        String audioUrl = signalPresent && !sourceUrl.isBlank()
                ? band == 1 ? ServerAudioProxy.buildDabProxyToken(sourceUrl,
                        dabPlus, dabBitrate)
                : band == 2 ? ServerAudioProxy.buildOpusEquivalentMp3ProxyToken(sourceUrl, drmBitrate)
                : ServerAudioProxy.buildProxyToken(sourceUrl) : "";
        boolean digitalAudio = band == 1 || band == 2 || band == 0 && s.selectedService > 0 && !s.fmDataOnly;
        if (band == 0 && digitalAudio && (tunedFm == null || !tunedFm.fmPlus.enabled || OrbitFm.isOrbit(level))) {
            signalPresent = false;
            audioUrl = "";
        }
        SyncSpectrumPayload.FmPlusReading plusReading = SyncSpectrumPayload.FmPlusReading.EMPTY;
        if (band == 0 && tunedFm != null && tunedFm.fmPlus.enabled && !OrbitFm.isOrbit(level)) {
            var config = tunedFm.fmPlus;
            double digitalSignal = laptop == null ? FmPlusReception.signal(player, tunedFm)
                    : tunedSignal + environment.multipath() * 1.5 + config.injectionDb;
            double digitalSnr = laptop == null ? FmPlusReception.snr(player, tunedFm, digitalSignal)
                    : FmPlusReception.snr(level, receiver, underwater, tunedFm, digitalSignal, 0);
            boolean detected = digitalSignal > floor
                    && fmPlusFitsPassband(tunedFm, center, s.bandwidths[band]);
            boolean decoded = detected && digitalSignal >= 0 && digitalSnr >= config.minimumSnr()
                    && FmPlusMobility.keepsLock(speed, config.bits());
            plusReading = new SyncSpectrumPayload.FmPlusReading(detected, decoded, config.bits(),
                    (int) Math.round(digitalSignal * 10), (int) Math.round(digitalSnr * 10), (int) Math.round(config.minimumSnr() * 10));
            s.selectedService = Math.clamp(s.selectedService, 0, config.channels());
            if (decoded) services.add(new SyncSpectrumPayload.Service("Analogue FM", "Original FM programme", s.selectedService == 0));
            for (int i = 0; decoded && i < config.channels(); i++) {
                String label = config.services[i].getString("name");
                if (label.isBlank()) label = (config.opus ? "eFM+ " : "FM+ ") + (i + 1);
                services.add(new SyncSpectrumPayload.Service(label,
                        (config.isDataOnly() ? "FM audio" : config.bitrate() / config.channels() + " kbps"), s.selectedService == i + 1));
            }
            if (s.selectedService > 0) {
                var service = new FmPlusReception.Service(tunedFm, s.selectedService - 1, digitalSignal, digitalSnr);
                s.fmDataOnly = config.isDataOnly();
                digitalAudio = !config.isDataOnly();
                signalPresent = config.isDataOnly() ? tunedSignal > -12 : decoded;
                sourceUrl = service.source();
                playbackLabel = service.metadata().getString("name");
                audioUrl = signalPresent && !sourceUrl.isBlank() ? service.token() : "";
                if (digitalAudio) { tunedSignal = digitalSignal; snr = digitalSnr; }
                serviceInfo = decoded ? (config.opus ? "eFM+ " : "FM+ ") + service.metadata().getString("name")
                        + " · " + service.radiotext() : "FM+ metadata unavailable";
                if (serviceInfo.length() > 200) serviceInfo = serviceInfo.substring(0, 200);
            }
        }
        if (!audioUrl.isBlank() && player.tickCount % 20 == 0
                && player instanceof ServerPlayer serverPlayer) {
            if (playbackLabel.isBlank() && tunedFm != null) playbackLabel = Dx3Catalog.firstPsFrame(tunedFm);
            TerrainSurvey.recordPlayback(serverPlayer,
                    tunedFm != null ? tunedFm : tunedDigital, receiver, playbackLabel);
        }
        return new SyncSpectrumPayload(band, center, span, s.bandwidths[band],
                (int) Math.round(floor * 10), (int) Math.round(captured * 10), overhead, List.copyOf(carriers),
                signalPresent, (int) Math.round((Double.isFinite(tunedSignal) ? tunedSignal : floor) * 10),
                (int) Math.round(snr * 10), audioUrl, audioUrl.isBlank() ? "" : sourceUrl, rds,
                serviceInfo, List.copyOf(services), adsbContacts,
                (int) Math.round(environment.multipath() * 10), speedTenths, dabCorrection, digitalAudio, plusReading, fmMpxSnr);
    }

    private static double receiveGain(WebserverBlockEntity laptop, BlockPos antenna, Vec3 transmitter) {
        return laptop == null ? 0 : SignalMath.linkedAntennaGainDb(laptop.getLevel(), antenna,
                laptop.getBlockPos(), transmitter);
    }

    private static boolean fmPlusFitsPassband(TransmitterBlockEntity transmitter, int center, int bandwidth) {
        FmPlusConfig config = transmitter.fmPlus;
        int count = FmSidebandInterference.sidebandCount(config);
        int width = FmSidebandInterference.sidebandWidth(config);
        for (int side = 0; side < count; side++) {
            int sideCenter = FmSidebandInterference.sidebandCenter(transmitter.getFrequencyKhz(), config, side);
            if (2 * Math.abs(sideCenter - center) + width > bandwidth) return false;
        }
        return true;
    }

}
