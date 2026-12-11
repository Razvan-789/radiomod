package com.radiomod.signal;

import com.radiomod.blockentity.DabServerBlockEntity.DabStationDefinition;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.blockentity.WebserverBlockEntity;
import com.radiomod.network.SyncMagicDabPayload;
import com.radiomod.server.ServerAudioProxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

public final class MagicDabReception {
    private static final int CATALOG_LIMIT = 1024;
    private static final double EMPTY_SNR = -30;
    private static final int SCAN_DWELL = 12;
    private static final long SCAN_INTERVAL = 20 * 60;
    private final Map<Integer, DabSfnReception.Group> groups = new LinkedHashMap<>();
    private final DabArtwork.MultiplexReception artwork = new DabArtwork.MultiplexReception();
    private final Map<Integer, SyncMagicDabPayload.ScanResult> scanResults = new java.util.TreeMap<>();
    private final List<SyncMagicDabPayload.ScanChange> scanChanges = new ArrayList<>();
    private final Map<Integer, List<SyncMagicDabPayload.Service>> scannedServices = new java.util.TreeMap<>();
    private final Map<Integer, Map<String, String>> scannedLogos = new java.util.HashMap<>();
    private int scanningChannel;
    private long nextScanStep;
    private long bandCompleteTick = Long.MIN_VALUE;
    private long lastRescan = Long.MIN_VALUE;
    private long lastViewerTick = Long.MIN_VALUE;
    private final double[] history = new double[120];
    private long scanTick = Long.MIN_VALUE, historyTick = Long.MIN_VALUE;
    private double noise;
    private int overhead;
    private List<String> alternatives = List.of();
    private String country = "";
    private long catalogTick = Long.MIN_VALUE;
    private List<SyncMagicDabPayload.Service> catalog = List.of();
    private DabStationDefinition tuned;

    public MagicDabReception() { Arrays.fill(history, EMPTY_SNR); }

    public void invalidate() {
        scanTick = catalogTick = Long.MIN_VALUE;
    }

    public boolean select(WebserverBlockEntity server, int channel, String sid) {
        var services = scannedServices.getOrDefault(channel, List.of());
        var service = services.stream().filter(entry -> entry.sid().equalsIgnoreCase(sid)).findFirst();
        if (service.isEmpty()) return false;
        server.tuneDab(channel, service.get().sid());
        return true;
    }

    public void antennaChanged() {
        invalidate();
        artwork.reset();
        restartScan();
    }

    private void restartScan() {
        scanningChannel = 0;
        nextScanStep = 0;
    }

    public void rescan(WebserverBlockEntity server) {
        long tick = server.getLevel().getGameTime();
        if (lastRescan != Long.MIN_VALUE && tick - lastRescan < 40) return;
        lastRescan = tick;
        restartScan();
    }

    public void tick(WebserverBlockEntity server) {
        long tick = server.getLevel().getGameTime();
        if (scanningChannel < 0 && tick - bandCompleteTick >= SCAN_INTERVAL) restartScan();
        boolean scanning = scanningChannel >= 0 && tick >= nextScanStep;
        boolean viewed = lastViewerTick != Long.MIN_VALUE && tick - lastViewerTick < 40;
        boolean receiving = viewed || !server.dabSid().isBlank() || groups.containsKey(server.dabChannel());
        if (scanning || receiving) sample(server);
        if (scanning && (!server.laptop() || server.hasAntennaConnected())) {
            updateScan(tick);
            if (server.laptop() && scanningChannel < 0) server.setChanged();
        }
        artwork.tick(server.getLevel(), groups.get(server.dabChannel()));
    }

    private void updateScan(long tick) {
        var group = groups.get(scanningChannel);
        var previous = scanResults.get(scanningChannel);
        if (group != null && group.signalDbuv() >= 3 && group.snrDb() >= 2.0) {
            var result = new SyncMagicDabPayload.ScanResult(scanningChannel, eid(group), group.ensemble().name(),
                    group.ensemble().stations().size(), group.snrDb(), tii(group).stream()
                            .map(SyncMagicDabPayload.Tii::code).filter(code -> !code.isBlank()).distinct().toList(),
                    System.currentTimeMillis());
            scanResults.put(scanningChannel, result);
            Map<String, String> logos = new LinkedHashMap<>();
            var services = scanServices(scanningChannel, group, logos);
            var prior = scannedServices.put(scanningChannel, services);
            scannedLogos.put(scanningChannel, logos);
            var serviceIds = serviceIds(services);
            var previousIds = prior == null ? List.of() : serviceIds(prior);
            if (previous == null || !previous.eid().equals(result.eid())
                    || !previous.ensemble().equals(result.ensemble()) || !serviceIds.equals(previousIds))
                recordChange(scanningChannel, "Found " + result.ensemble() + " · " + result.serviceCount() + " services");
        } else if (previous != null) {
            scanResults.remove(scanningChannel);
            scannedServices.remove(scanningChannel);
            scannedLogos.remove(scanningChannel);
            recordChange(scanningChannel, "Lost " + previous.ensemble());
        }
        catalogTick = Long.MIN_VALUE;
        nextScanStep = tick + SCAN_DWELL;
        if (++scanningChannel == DabChannel.size()) {
            scanningChannel = -1;
            bandCompleteTick = tick;
        }
    }

    private record SavedEnsemble(SyncMagicDabPayload.ScanResult result,
                                 List<SyncMagicDabPayload.Service> services, Map<String, String> logos) {}
    private static final com.google.gson.Gson SCAN_JSON = new com.google.gson.Gson();

    public net.minecraft.nbt.CompoundTag saveScan() {
        var tag = new net.minecraft.nbt.CompoundTag();
        for (var entry : scanResults.entrySet()) {
            int channel = entry.getKey();
            tag.putString(Integer.toString(channel), SCAN_JSON.toJson(new SavedEnsemble(entry.getValue(),
                    scannedServices.getOrDefault(channel, List.of()), scannedLogos.getOrDefault(channel, Map.of()))));
        }
        return tag;
    }

    public void loadScan(net.minecraft.nbt.CompoundTag tag) {
        scanResults.clear();
        scannedServices.clear();
        scannedLogos.clear();
        for (int channel = 0; channel < DabChannel.size(); channel++) {
            String json = tag.getString(Integer.toString(channel));
            if (json.isEmpty()) continue;
            try {
                var saved = SCAN_JSON.fromJson(json, SavedEnsemble.class);
                if (saved.result().channel() != channel || saved.services().size() > CATALOG_LIMIT) continue;
                scanResults.put(channel, saved.result());
                scannedServices.put(channel, List.copyOf(saved.services()));
                scannedLogos.put(channel, Map.copyOf(saved.logos()));
            } catch (RuntimeException ignored) {
                scanResults.remove(channel);
                scannedServices.remove(channel);
                scannedLogos.remove(channel);
            }
        }
        invalidate();
    }

    private void recordChange(int channel, String description) {
        scanChanges.addFirst(new SyncMagicDabPayload.ScanChange(channel, description, System.currentTimeMillis()));
        if (scanChanges.size() > 64) scanChanges.removeLast();
    }

    private static String eid(DabSfnReception.Group group) {
        return String.format(Locale.ROOT, "%04X", group.transmitter().getEnsembleId());
    }

    private static List<SyncMagicDabPayload.Tii> tii(DabSfnReception.Group group) {
        return group.tiiSignals().stream().limit(32)
                .map(signal -> new SyncMagicDabPayload.Tii(signal.code(), signal.relativeDb())).toList();
    }

    private void sample(WebserverBlockEntity server) {
        long tick = server.getLevel().getGameTime();
        if (scanTick != Long.MIN_VALUE && tick - scanTick < 10) return;
        scanTick = tick;
        groups.clear();
        var level = server.getLevel();
        var pos = server.receivePos();
        Vec3 point = MovingRadioPositions.world(level, pos);
        noise = SignalMath.calculateNoiseFloorDbuv(point);
        overhead = server.hasAntennaConnected() ? SignalMath.countOverheadBlocks(level, point) : 0;
        if (server.hasAntennaConnected()) {
            for (var group : DabSfnReception.scan(level, point, overhead,
                    0, false, server.antennaPos(), server.getBlockPos())) {
                int channel = DabChannel.nearestIndexForFrequencyKhz(group.frequencyKhz());
                groups.merge(channel, group, (left, right) -> left.signalDbuv() >= right.signalDbuv() ? left : right);
            }
        }
        var selected = groups.get(server.dabChannel());
        if (tick != historyTick && (historyTick == Long.MIN_VALUE || tick - historyTick >= 20)) {
            historyTick = tick;
            System.arraycopy(history, 1, history, 0, history.length - 1);
            history[history.length - 1] = selected == null ? EMPTY_SNR : selected.snrDb();
        }
    }

    public DabSfnReception.Group tunedGroup(WebserverBlockEntity server) {
        sample(server);
        return groups.get(server.dabChannel());
    }

    public SyncMagicDabPayload.View view(WebserverBlockEntity server, int ping, int viewers) {
        lastViewerTick = server.getLevel().getGameTime();
        sample(server);
        int channel = server.dabChannel();
        var selected = groups.get(channel);
        List<SyncMagicDabPayload.Carrier> carriers = groups.values().stream()
                .map(group -> new SyncMagicDabPayload.Carrier(group.frequencyKhz(), group.signalDbuv())).toList();
        if (catalogTick != scanTick) {
            catalogTick = scanTick;
            catalog = readCatalog(server, channel);
            alternatives = links(server.getLevel(), server.dabSid(), channel);
            country = server.getLevel() instanceof ServerLevel level && !server.dabSid().isBlank()
                    ? RegistryCountries.get(level.getServer()).countryFor(server.dabSid()) : "";
        }
        String sid = server.dabSid();
        boolean locked = tuned != null && selected != null && lock(selected, tuned);
        String source = locked ? tuned.streamUrl() : "";
        String stream = locked ? ServerAudioProxy.buildDabProxyToken(source,
                tuned.version(selected.transmitter()) == DabVersion.DAB_PLUS, tuned.audioKbps(selected.transmitter())) : "";
        var frame = artwork.frame(server.getLevel(), selected, tuned);
        var ensemble = selected == null ? null : selected.ensemble();
        var lastScan = scanResults.get(channel);
        List<SyncMagicDabPayload.Tii> tii = selected == null ? List.of() : tii(selected);
        return new SyncMagicDabPayload.View(channel,
                lastScan == null ? ensemble == null ? "" : ensemble.name() : lastScan.ensemble(),
                lastScan == null ? selected == null ? "" : eid(selected) : lastScan.eid(),
                sid, tuned == null ? "" : tuned.label(), locked ? Dx3Catalog.limit(DabDlsResolver.text(tuned), 256) : "",
                stream, source, server.hasAntennaConnected(), selected == null ? noise : selected.signalDbuv(),
                selected == null ? EMPTY_SNR : selected.snrDb(), noise, ensemble == null ? 0 : ensemble.spiRate(),
                ensemble == null ? 0 : ensemble.spiProtection().capacityUnits(ensemble.spiRate()),
                ensemble == null ? "" : ensemble.spiProtection().getLabel(), ping, viewers, frame.cachedAtMillis(),
                catalog, carriers, tii, history.clone(), alternatives, country, overhead, frame.progress(),
                scanningChannel, List.copyOf(scanResults.values()), List.copyOf(scanChanges), server.favourites());
    }

    private static List<String> serviceIds(List<SyncMagicDabPayload.Service> services) {
        return services.stream().map(service -> service.sid() + "/" + service.name()).sorted().toList();
    }

    private static List<SyncMagicDabPayload.Service> scanServices(int channel, DabSfnReception.Group group,
                                                                 Map<String, String> logos) {
        List<SyncMagicDabPayload.Service> services = new ArrayList<>();
        int start = 0, subchannel = 1;
        for (var service : group.ensemble().stations()) {
            var protection = service.protection(group.transmitter());
            int units = protection.capacityUnits(service.bitrateKbps());
            var mode = service.version(group.transmitter());
            String logo = logo(group, service, logos);
            String applications = (service.broadcastsMot() ? "SLS " : "") + (service.dlsPlus() ? "DLS+ " : "")
                    + (logo.isBlank() ? "" : "SPI");
            services.add(new SyncMagicDabPayload.Service(serviceKey(channel, group, service),
                    service.sid(), service.label(), group.ensemble().name(), channel, "",
                    PtyNames.name(service.pty()), service.lic(), service.bitrateKbps(),
                    service.audioKbps(group.transmitter()), service.effectivePadKbps(), mode.getLabel(),
                    protection.getLabel(), start, units, subchannel, applications.strip(),
                    false, group.snrDb(), logo, mode.getCodecLabel()));
            start += units;
            subchannel++;
        }
        return List.copyOf(services);
    }

    private static String serviceKey(int channel, DabSfnReception.Group group, DabStationDefinition service) {
        return group.ensemble().id() + "/" + service.sid() + "/" + channel;
    }

    private List<SyncMagicDabPayload.Service> readCatalog(WebserverBlockEntity server, int channel) {
        List<SyncMagicDabPayload.Service> services = new ArrayList<>();
        tuned = null;
        for (var entry : scannedServices.entrySet()) {
            var group = groups.get(entry.getKey());
            boolean onChannel = entry.getKey() == channel;
            Map<String, DabStationDefinition> live = new java.util.HashMap<>();
            if (group != null) {
                for (var station : group.ensemble().stations())
                    live.put(serviceKey(entry.getKey(), group, station), station);
            }
            for (var service : entry.getValue()) {
                if (services.size() >= CATALOG_LIMIT) return List.copyOf(services);
                var station = live.get(service.key());
                boolean locked = station != null && lock(group, station);
                if (onChannel && service.sid().equalsIgnoreCase(server.dabSid())) tuned = station;
                services.add(service.withReception(locked, station == null ? EMPTY_SNR : group.snrDb(),
                        onChannel && locked ? Dx3Catalog.limit(DabDlsResolver.text(station), 256) : ""));
            }
        }
        return List.copyOf(services);
    }

    public byte[] mot(WebserverBlockEntity server) {
        return artwork.frame(server.getLevel(), groups.get(server.dabChannel()), tuned).mot();
    }

    private static String logo(DabSfnReception.Group group, DabStationDefinition service, Map<String, String> logos) {
        if (group.ensemble().spiRate() == 0 || service.logoUrl().isBlank()) return "";
        String url = service.logoUrl();
        String id = java.util.UUID.nameUUIDFromBytes(url.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        logos.put(id, url);
        return id;
    }

    public byte[] logoPng(String id) {
        String url = scannedLogos.values().stream().map(logos -> logos.get(id))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (url == null) return null;
        var asset = DabArtworkAssets.logo(url);
        return asset == null ? null : asset.bytes();
    }

    private static boolean lock(DabSfnReception.Group group, DabStationDefinition service) {
        return service.protection(group.transmitter()).decodeState(group.signalDbuv(), group.snrDb()) > 0;
    }

    private List<String> links(net.minecraft.world.level.Level level, String sid, int channel) {
        if (sid.isBlank()) return List.of();
        List<String> links = new ArrayList<>();
        groups.entrySet().stream().filter(entry -> entry.getKey() != channel && entry.getValue().ensemble().stations()
                .stream().anyMatch(service -> service.sid().equalsIgnoreCase(sid) && lock(entry.getValue(), service)))
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> links.add("DAB " + DabChannel.byIndex(entry.getKey()).label() + " · " + entry.getValue().ensemble().name()));
        FmReception.transmitters(level).stream()
                .filter(tx -> tx.isRdsEnabled() && tx.getRdsPi().equalsIgnoreCase(sid))
                .map(TransmitterBlockEntity::getFrequencyKhz).distinct().sorted().limit(12)
                .forEach(frequency -> links.add(String.format(Locale.ROOT, "FM %.1f MHz", frequency / 1000.0)));
        return List.copyOf(links);
    }
}
