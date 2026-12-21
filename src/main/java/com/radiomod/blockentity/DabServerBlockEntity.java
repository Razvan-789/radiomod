package com.radiomod.blockentity;

import com.radiomod.Radio;
import com.radiomod.signal.DabServerNetwork;
import com.radiomod.signal.DabErrorCorrection;
import com.radiomod.signal.DabVersion;
import com.radiomod.signal.SignalNetwork;
import com.radiomod.server.TransmitterChunkLoading;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class DabServerBlockEntity extends BlockEntity {
    @Override public void setChanged() {
        super.setChanged();
        SignalNetwork.markChanged(level);
    }
    private static final String KEY_ENSEMBLES = "Ensembles";
    private static final String KEY_NAME = "Name";
    private static final String KEY_MUX_ID = "MuxId";
    private static final String KEY_STATIONS = "Stations";
    private static final String KEY_SID = "Sid";
    private static final String KEY_LABEL = "Label";
    private static final String KEY_DLS_TEXT = "DlsText";
    private static final String KEY_DLS_URL_MODE = "DlsUrlMode";
    private static final String KEY_DLS_URL = "DlsUrl";
    private static final String KEY_MOT_URL = "MotUrl";
    private static final String KEY_MOT_PNG = "MotPng";
    private static final String KEY_STREAM_URL = "StreamUrl";
    private static final String KEY_BITRATE_KBPS = "BitrateKbps";
    private static final String KEY_PTY = "Pty";
    private static final String KEY_LIC = "Lic";
    private static final String KEY_DLS_PLUS = "DlsPlus";

    private static final int LEGACY_ENSEMBLE_ID = 0x03E9;
    private static final int MAX_ENSEMBLES = 16;
    private static final int MAX_STATIONS_PER_ENSEMBLE = 32;

    private final List<DabEnsembleDefinition> ensembles = new ArrayList<>();

    public DabServerBlockEntity(BlockPos pos, BlockState blockState) {
        super(Radio.DAB_SERVER_BLOCK_ENTITY.get(), pos, blockState);
    }

    public int getEnsembleCount() {
        return ensembles.size();
    }

    public DabEnsembleDefinition snapshotEnsemble(int index) {
        var source = ensembles.get(index);
        var copy = new DabEnsembleDefinition(source.name());
        copy.ensembleId = source.ensembleId;
        copy.spiRate = source.spiRate;
        copy.spiProtection = source.spiProtection;
        DabVersion version = defaultVersion(index);
        DabErrorCorrection protection = getMuxErrorCorrection(index);
        for (var station : source.stations()) copy.stations().add(station.copy(version, protection));
        return copy;
    }

    public DabStationDefinition snapshotStation(int mux, int station) {
        return ensembles.get(mux).stations().get(station).copy(defaultVersion(mux), getMuxErrorCorrection(mux));
    }

    public String pasteEnsemble(DabEnsembleDefinition snapshot) {
        if (ensembles.size() >= MAX_ENSEMBLES) return "Destination server has reached the MUX limit";
        if (snapshot.capacityUnits(DabErrorCorrection.EEP_3A) > MUX_CAPACITY_UNITS) return "The copied MUX exceeds capacity";
        String base = snapshot.name();
        String name = base;
        for (int number = 2; findEnsembleIndexByName(name) >= 0; number++) {
            String suffix = " (" + number + ")";
            name = base.substring(0, Math.min(base.length(), 32 - suffix.length())) + suffix;
        }
        var copy = new DabEnsembleDefinition(name);
        copy.ensembleId = snapshot.ensembleId;
        copy.spiRate = snapshot.spiRate;
        copy.spiProtection = snapshot.spiProtection;
        for (var station : snapshot.stations())
            copy.stations().add(station.copy(DabVersion.DAB_PLUS, DabErrorCorrection.EEP_3A));
        ensembles.add(copy);
        setChanged();
        return "MUX pasted";
    }

    public String pasteStation(int mux, DabStationDefinition snapshot) {
        var destination = ensembles.get(mux);
        if (destination.stations().size() >= MAX_STATIONS_PER_ENSEMBLE) return "Destination MUX has reached the station limit";
        if (destination.stations().stream().anyMatch(station -> station.sid().equalsIgnoreCase(snapshot.sid())))
            return "Destination MUX already has SID " + snapshot.sid();
        if (muxUnits(mux) + units(mux, snapshot, snapshot.bitrateKbps()) > MUX_CAPACITY_UNITS)
            return "Destination MUX has insufficient capacity";
        destination.stations().add(snapshot.copy(DabVersion.DAB_PLUS, DabErrorCorrection.EEP_3A));
        setChanged();
        return "Station pasted";
    }

    public void addEnsemble() {
        if (ensembles.size() >= MAX_ENSEMBLES) {
            return;
        }
        String candidateBase = "MUX";
        int number = ensembles.size() + 1;
        String candidate = candidateBase + number;
        while (findEnsembleIndexByName(candidate) >= 0) {
            number++;
            candidate = candidateBase + number;
        }
        ensembles.add(new DabEnsembleDefinition(candidate));
        setChanged();
    }

    public void removeEnsemble(int index) {
        if (index < 0 || index >= ensembles.size()) {
            return;
        }
        ensembles.remove(index);
        setChanged();
    }

    public DabEnsembleDefinition getEnsemble(int index) {
        if (ensembles.isEmpty()) {
            return new DabEnsembleDefinition("MUX1");
        }
        int clamped = Math.max(0, Math.min(ensembles.size() - 1, index));
        return ensembles.get(clamped);
    }

    public int findEnsembleIndexById(UUID id) {
        for (int index = 0; index < ensembles.size(); index++) {
            if (ensembles.get(index).id().equals(id)) {
                return index;
            }
        }
        return -1;
    }

    @Nullable
    public DabEnsembleDefinition findEnsembleById(UUID id) {
        int index = findEnsembleIndexById(id);
        return index < 0 ? null : ensembles.get(index);
    }

    public void renameEnsemble(int index, String name) {
        if (index < 0 || index >= ensembles.size()) {
            return;
        }
        String sanitized = sanitizeEnsembleName(name);
        if (sanitized.isBlank()) {
            return;
        }
        int existing = findEnsembleIndexByName(sanitized);
        if (existing >= 0 && existing != index) {
            return;
        }
        ensembles.get(index).setName(sanitized);
        setChanged();
    }

    public void addStation(int ensembleIndex) {
        if (ensembleIndex < 0 || ensembleIndex >= ensembles.size()) {
            return;
        }
        DabEnsembleDefinition ensemble = ensembles.get(ensembleIndex);
        if (ensemble.stations().size() >= MAX_STATIONS_PER_ENSEMBLE) {
            return;
        }
        String sid = generateUniqueSid(ensemble);
        DabErrorCorrection protection = getMuxErrorCorrection(ensembleIndex);
        int available = (MUX_CAPACITY_UNITS - muxUnits(ensembleIndex)) / protection.capacityUnits(8) * 8;
        int initialBitrate = Math.min(128, available) / 8 * 8;
        if (initialBitrate < 8) {
            return;
        }
        ensemble.stations().add(new DabStationDefinition(sid, "Station " + (ensemble.stations().size() + 1),
                "", false, "", "", new byte[0], "", initialBitrate, 0, "", false,
                defaultVersion(ensembleIndex), protection, 0, "", false, false, false, ""));
        setChanged();
    }

    public void removeStation(int ensembleIndex, int stationIndex) {
        if (ensembleIndex < 0 || ensembleIndex >= ensembles.size()) {
            return;
        }
        List<DabStationDefinition> stations = ensembles.get(ensembleIndex).stations();
        if (stationIndex < 0 || stationIndex >= stations.size()) {
            return;
        }
        stations.remove(stationIndex);
        setChanged();
    }

    public DabStationDefinition getStation(int ensembleIndex, int stationIndex) {
        DabEnsembleDefinition ensemble = getEnsemble(ensembleIndex);
        if (ensemble.stations().isEmpty()) {
            return new DabStationDefinition("0001", "Station 1", "", false, "", "", new byte[0], "", 128, 0);
        }
        int clamped = Math.max(0, Math.min(ensemble.stations().size() - 1, stationIndex));
        return ensemble.stations().get(clamped);
    }

    public int getStationCount(int ensembleIndex) {
        if (ensembleIndex < 0 || ensembleIndex >= ensembles.size()) {
            return 0;
        }
        return ensembles.get(ensembleIndex).stations().size();
    }

    private int units(int mux, DabStationDefinition station, int bitrate) {
        var correction = station.protection() == null ? getMuxErrorCorrection(mux) : station.protection();
        return correction.capacityUnits(bitrate);
    }

    public static final int MUX_CAPACITY_UNITS = 864;

    private int muxUnits(int mux) {
        return ensembles.get(mux).capacityUnits(getMuxErrorCorrection(mux));
    }

    public boolean configureMux(int mux, int ensembleId, int rate, DabErrorCorrection protection) {
        if (ensembleId < 0 || ensembleId > 0xFFFF) return false;
        if (rate != 0 && rate != 32 && rate != 64 && rate != 128) return false;
        var ensemble = ensembles.get(mux);
        if (muxUnits(mux) - ensemble.spiProtection.capacityUnits(ensemble.spiRate)
                + protection.capacityUnits(rate) > MUX_CAPACITY_UNITS) return false;
        ensemble.ensembleId = ensembleId;
        ensemble.spiRate = rate;
        ensemble.spiProtection = protection;
        setChanged();
        return true;
    }

    public boolean configureService(int mux, int index, DabVersion version, DabErrorCorrection protection,
                                    int pad, String logo, boolean hd, boolean coverArt, boolean motDisabled, String motLogo) {
        if (pad != 0 && pad != 8 && pad != 12 && pad != 18 && pad != 24) return false;
        if (index < 0 || index >= getStationCount(mux)) return false;
        var old = getStation(mux, index);
        DabVersion currentVersion = old.version() == null ? defaultVersion(mux) : old.version();
        DabErrorCorrection currentProtection = old.protection() == null ? getMuxErrorCorrection(mux) : old.protection();
        if (version != currentVersion && old.bitrateKbps() > (version == DabVersion.DAB_PLUS ? 192 : 384))
            return false;
        if (!motDisabled && pad >= old.bitrateKbps() && (old.motDisabled() || pad != old.padKbps())) return false;
        if (protection != currentProtection && muxUnits(mux) - currentProtection.capacityUnits(old.bitrateKbps())
                + protection.capacityUnits(old.bitrateKbps()) > MUX_CAPACITY_UNITS) return false;
        // An artwork edit must preserve inherited encoding settings on legacy services.
        DabVersion savedVersion = version == currentVersion ? old.version() : version;
        DabErrorCorrection savedProtection = protection == currentProtection ? old.protection() : protection;
        ensembles.get(mux).stations().set(index, new DabStationDefinition(old.sid(), old.label(),
                old.dlsText(), old.dlsUrlMode(), old.dlsUrl(), old.motUrl(), old.motPng(),
                old.streamUrl(), old.bitrateKbps(), old.pty(), old.lic(), old.dlsPlus(),
                savedVersion, savedProtection, pad, sanitizeUrl(logo, 256), hd, coverArt, motDisabled, sanitizeUrl(motLogo, 256)));
        setChanged();
        return true;
    }

    public int getMuxUsedUnits(int ensembleIndex) {
        return ensembleIndex < 0 || ensembleIndex >= ensembles.size() ? 0 : muxUnits(ensembleIndex);
    }

    public DabVersion defaultVersion(int ensembleIndex) {
        if (level != null && ensembleIndex >= 0 && ensembleIndex < ensembles.size()) {
            var ensemble = ensembles.get(ensembleIndex);
            for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
                if (level.getBlockEntity(pos) instanceof DabTransmitterBlockEntity transmitter
                        && transmitter.resolveLinkedMux() == ensemble) return transmitter.getDabVersion();
            }
        }
        return DabVersion.DAB_PLUS;
    }

    public DabErrorCorrection getMuxErrorCorrection(int ensembleIndex) {
        DabErrorCorrection strictest = DabErrorCorrection.EEP_3A;
        boolean linked = false;
        if (level == null || ensembleIndex < 0 || ensembleIndex >= ensembles.size()) {
            return strictest;
        }
        DabEnsembleDefinition ensemble = ensembles.get(ensembleIndex);
        for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
            if (level.getBlockEntity(pos) instanceof DabTransmitterBlockEntity transmitter
                    && transmitter.resolveLinkedMux() == ensemble) {
                DabErrorCorrection correction = transmitter.getErrorCorrection();
                if (!linked || correction.getMuxCapacityKbps() < strictest.getMuxCapacityKbps()) {
                    strictest = correction;
                }
                linked = true;
            }
        }
        return strictest;
    }

    public boolean updateStation(
            int ensembleIndex,
            int stationIndex,
            String sid,
            String label,
            boolean dlsUrlMode,
            String dlsText,
            String dlsUrl,
            String motUrl,
            String streamUrl,
            int bitrateKbps,
            int pty
    ) {
        String previousLic = ensembleIndex >= 0 && ensembleIndex < ensembles.size()
                && stationIndex >= 0 && stationIndex < ensembles.get(ensembleIndex).stations().size()
                ? getStation(ensembleIndex, stationIndex).lic() : "";
        return updateStation(ensembleIndex, stationIndex, sid, label, dlsUrlMode, dlsText, dlsUrl,
                motUrl, streamUrl, bitrateKbps, pty, previousLic);
    }

    public boolean updateStation(int ensembleIndex, int stationIndex, String sid, String label,
            boolean dlsUrlMode, String dlsText, String dlsUrl, String motUrl, String streamUrl,
            int bitrateKbps, int pty, String lic) {
        boolean dlsPlus = ensembleIndex >= 0 && ensembleIndex < ensembles.size()
                && stationIndex >= 0 && stationIndex < ensembles.get(ensembleIndex).stations().size()
                && getStation(ensembleIndex, stationIndex).dlsPlus();
        return updateStation(ensembleIndex, stationIndex, sid, label, dlsUrlMode, dlsText, dlsUrl,
                motUrl, streamUrl, bitrateKbps, pty, lic, dlsPlus);
    }

    public boolean updateStation(int ensembleIndex, int stationIndex, String sid, String label,
            boolean dlsUrlMode, String dlsText, String dlsUrl, String motUrl, String streamUrl,
            int bitrateKbps, int pty, String lic, boolean dlsPlus) {
        if (ensembleIndex < 0 || ensembleIndex >= ensembles.size()) {
            return false;
        }
        List<DabStationDefinition> stations = ensembles.get(ensembleIndex).stations();
        if (stationIndex < 0 || stationIndex >= stations.size()) {
            return false;
        }
        DabStationDefinition current = stations.get(stationIndex);
        String sanitizedSid = sanitizeSid(sid);
        String sanitizedLabel = sanitizeLabel(label);
        String sanitizedDlsText = sanitizeDlsText(dlsText);
        String sanitizedDlsUrl = sanitizeUrl(dlsUrl, 256);
        String sanitizedMotUrl = sanitizeUrl(motUrl, 256);
        String sanitizedStreamUrl = sanitizeUrl(streamUrl, 256);
        int maxBitrate = current.version() == DabVersion.DAB_PLUS ? 192 : 384;
        if (bitrateKbps < 8 || bitrateKbps > maxBitrate && bitrateKbps != current.bitrateKbps()) return false;
        int sanitizedBitrateKbps = bitrateKbps;
        if (sanitizedBitrateKbps % 8 != 0 || pty < 0 || pty > 31
                || !current.motDisabled() && current.padKbps() >= sanitizedBitrateKbps
                || muxUnits(ensembleIndex) - units(ensembleIndex, current, current.bitrateKbps())
                        + units(ensembleIndex, current, sanitizedBitrateKbps) > MUX_CAPACITY_UNITS) {
            return false;
        }
        byte[] motPng = current.motPng();
        if (!sanitizedMotUrl.equals(current.motUrl())) {
            motPng = new byte[0];
        }
        stations.set(
                stationIndex,
                new DabStationDefinition(
                        sanitizedSid,
                        sanitizedLabel,
                        sanitizedDlsText,
                        dlsUrlMode,
                        sanitizedDlsUrl,
                        sanitizedMotUrl,
                        motPng,
                        sanitizedStreamUrl,
                        sanitizedBitrateKbps,
                        Math.max(0, Math.min(31, pty)), sanitizeLic(lic), dlsPlus, current.version(), current.protection(),
                        current.padKbps(), current.logoUrl(), current.hdMot(), current.coverArt(), current.motDisabled(), current.motLogoUrl()
                )
        );
        setChanged();
        return true;
    }

    @Nullable
    public DabEnsembleDefinition findEnsembleByNameExact(String muxName) {
        if (muxName == null || muxName.isBlank()) {
            return null;
        }
        int index = findEnsembleIndexByName(muxName.trim());
        if (index < 0) {
            return null;
        }
        return ensembles.get(index);
    }

    public boolean hasStationSid(String muxName, String sidHex) {
        DabEnsembleDefinition ensemble = findEnsembleByNameExact(muxName);
        if (ensemble == null) {
            return false;
        }
        String sid = sanitizeSid(sidHex);
        for (DabStationDefinition station : ensemble.stations()) {
            if (station.sid().equalsIgnoreCase(sid)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public String getFirstStationSid(String muxName) {
        DabEnsembleDefinition ensemble = findEnsembleByNameExact(muxName);
        if (ensemble == null || ensemble.stations().isEmpty()) {
            return null;
        }
        return ensemble.stations().get(0).sid();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            DabServerNetwork.register(level, getBlockPos());
            SignalNetwork.markChanged(level);
            TransmitterChunkLoading.forceChunkForDabServer(level, getBlockPos());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            DabServerNetwork.unregister(level, getBlockPos());
            SignalNetwork.markChanged(level);
        }
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag ensembleTags = new ListTag();
        for (DabEnsembleDefinition ensemble : ensembles) {
            CompoundTag ensembleTag = new CompoundTag();
            ensembleTag.putString(KEY_NAME, sanitizeEnsembleName(ensemble.name()));
            ensembleTag.putString(KEY_MUX_ID, ensemble.id().toString());
            ensembleTag.putInt("EnsembleId", ensemble.ensembleId());
            ensembleTag.putInt("SpiRate", ensemble.spiRate);
            ensembleTag.putString("SpiProtection", ensemble.spiProtection.name());
            ListTag stationTags = new ListTag();
            for (DabStationDefinition station : ensemble.stations()) {
                CompoundTag stationTag = new CompoundTag();
                stationTag.putString(KEY_SID, sanitizeSid(station.sid()));
                stationTag.putString(KEY_LABEL, sanitizeLabel(station.label()));
                stationTag.putString(KEY_DLS_TEXT, sanitizeDlsText(station.dlsText()));
                stationTag.putBoolean(KEY_DLS_URL_MODE, station.dlsUrlMode());
                stationTag.putString(KEY_DLS_URL, sanitizeUrl(station.dlsUrl(), 256));
                stationTag.putString(KEY_MOT_URL, sanitizeUrl(station.motUrl(), 256));
                stationTag.putByteArray(KEY_MOT_PNG, station.motPng() == null ? new byte[0] : station.motPng());
                stationTag.putString(KEY_STREAM_URL, sanitizeUrl(station.streamUrl(), 256));
                stationTag.putInt(KEY_BITRATE_KBPS, Math.max(8, Math.min(512, station.bitrateKbps())));
                stationTag.putInt(KEY_PTY, station.pty());
                stationTag.putString(KEY_LIC, station.lic());
                stationTag.putBoolean(KEY_DLS_PLUS, station.dlsPlus());
                if (station.version() != null) stationTag.putString("ServiceVersion", station.version().name());
                if (station.protection() != null) stationTag.putString("ServiceProtection", station.protection().name());
                stationTag.putInt("Pad", station.padKbps());
                stationTag.putString("LogoUrl", station.logoUrl());
                stationTag.putBoolean("HdMot", station.hdMot());
                stationTag.putBoolean("CoverArt", station.coverArt());
                stationTag.putBoolean("MotDisabled", station.motDisabled());
                stationTag.putString("MotLogoUrl", station.motLogoUrl());
                stationTags.add(stationTag);
            }
            ensembleTag.put(KEY_STATIONS, stationTags);
            ensembleTags.add(ensembleTag);
        }
        tag.put(KEY_ENSEMBLES, ensembleTags);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ensembles.clear();
        ListTag ensembleTags = tag.getList(KEY_ENSEMBLES, Tag.TAG_COMPOUND);
        for (int i = 0; i < ensembleTags.size() && ensembles.size() < MAX_ENSEMBLES; i++) {
            CompoundTag ensembleTag = ensembleTags.getCompound(i);
            String name = sanitizeEnsembleName(ensembleTag.getString(KEY_NAME));
            UUID id;
            try {
                id = UUID.fromString(ensembleTag.getString(KEY_MUX_ID));
            } catch (IllegalArgumentException exception) {
                id = UUID.nameUUIDFromBytes((getBlockPos().asLong() + ":" + i + ":" + name)
                        .getBytes(StandardCharsets.UTF_8));
            }
            DabEnsembleDefinition ensemble = new DabEnsembleDefinition(name, id);
            ensemble.ensembleId = ensembleTag.contains("EnsembleId", Tag.TAG_INT)
                    ? Math.clamp(ensembleTag.getInt("EnsembleId"), 0, 0xFFFF) : LEGACY_ENSEMBLE_ID;
            int spiRate = ensembleTag.getInt("SpiRate");
            ensemble.spiRate = spiRate == 32 || spiRate == 64 || spiRate == 128 ? spiRate : 0;
            var spiProtection = enumOrNull(DabErrorCorrection.class, ensembleTag.getString("SpiProtection"));
            if (spiProtection != null) ensemble.spiProtection = spiProtection;
            ListTag stationTags = ensembleTag.getList(KEY_STATIONS, Tag.TAG_COMPOUND);
            for (int j = 0; j < stationTags.size() && ensemble.stations().size() < MAX_STATIONS_PER_ENSEMBLE; j++) {
                CompoundTag stationTag = stationTags.getCompound(j);
                ensemble.stations().add(
                        new DabStationDefinition(
                                sanitizeSid(stationTag.getString(KEY_SID)),
                                sanitizeLabel(stationTag.getString(KEY_LABEL)),
                                sanitizeDlsText(stationTag.getString(KEY_DLS_TEXT)),
                                stationTag.getBoolean(KEY_DLS_URL_MODE),
                                sanitizeUrl(stationTag.getString(KEY_DLS_URL), 256),
                                sanitizeUrl(stationTag.getString(KEY_MOT_URL), 256),
                                stationTag.getByteArray(KEY_MOT_PNG),
                                sanitizeUrl(stationTag.getString(KEY_STREAM_URL), 256),
                                Math.max(8, Math.min(512, stationTag.getInt(KEY_BITRATE_KBPS))),
                                Math.max(0, Math.min(31, stationTag.getInt(KEY_PTY))),
                                sanitizeLic(stationTag.getString(KEY_LIC)),
                                stationTag.getBoolean(KEY_DLS_PLUS),
                                enumOrNull(DabVersion.class, stationTag.getString("ServiceVersion")),
                                enumOrNull(DabErrorCorrection.class, stationTag.getString("ServiceProtection")),
                                stationTag.contains("Pad") ? Math.clamp(stationTag.getInt("Pad"), 0, 24)
                                        : !stationTag.getString(KEY_MOT_URL).isBlank()
                                                && stationTag.getInt(KEY_BITRATE_KBPS) > 8 ? 8 : 0,
                                sanitizeUrl(stationTag.contains("LogoUrl") ? stationTag.getString("LogoUrl")
                                        : stationTag.getString(KEY_MOT_URL), 256),
                                stationTag.getBoolean("HdMot"), stationTag.getBoolean("CoverArt"), stationTag.getBoolean("MotDisabled"), sanitizeUrl(stationTag.getString("MotLogoUrl"), 256)
                        )
                );
            }
            ensembles.add(ensemble);
        }
        if (ensembles.isEmpty()) {
            UUID id = UUID.nameUUIDFromBytes((getBlockPos().asLong() + ":0:MUX1")
                    .getBytes(StandardCharsets.UTF_8));
            var legacyMux = new DabEnsembleDefinition("MUX1", id);
            legacyMux.ensembleId = LEGACY_ENSEMBLE_ID;
            ensembles.add(legacyMux);
        }
    }

    private int findEnsembleIndexByName(String name) {
        String normalized = sanitizeEnsembleName(name);
        for (int i = 0; i < ensembles.size(); i++) {
            if (ensembles.get(i).name().equals(normalized)) {
                return i;
            }
        }
        return -1;
    }

    private static String sanitizeEnsembleName(String value) {
        if (value == null) {
            return "MUX1";
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return "MUX1";
        }
        if (trimmed.length() > 32) {
            return trimmed.substring(0, 32);
        }
        return trimmed;
    }

    private static String sanitizeLic(String value) {
        if (value == null) return "";
        String trimmed = value.strip();
        return trimmed.substring(0, Math.min(16, trimmed.length()));
    }

    private static String sanitizeSid(String value) {
        if (value == null) {
            return "0001";
        }
        String upper = value.toUpperCase();
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < upper.length() && builder.length() < 8; i++) {
            char c = upper.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'F')) {
                builder.append(c);
            }
        }
        if (builder.length() < 4) {
            while (builder.length() < 4) {
                builder.insert(0, '0');
            }
        }
        return builder.toString();
    }

    private static String sanitizeLabel(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() > 32) {
            return trimmed.substring(0, 32);
        }
        return trimmed;
    }

    private static String sanitizeDlsText(String value) {
        if (value == null) {
            return "";
        }
        String text = value.trim();
        if (text.length() > 512) {
            return text.substring(0, 512);
        }
        return text;
    }

    private static String sanitizeUrl(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLen) {
            trimmed = trimmed.substring(0, maxLen);
        }
        return trimmed;
    }

    private static String generateUniqueSid(DabEnsembleDefinition ensemble) {
        int seed = ensemble.stations().size() + 1;
        while (seed <= 0xFFFF) {
            String candidate = Integer.toHexString(seed).toUpperCase();
            while (candidate.length() < 4) {
                candidate = "0" + candidate;
            }
            boolean used = false;
            for (DabStationDefinition station : ensemble.stations()) {
                if (station.sid().equals(candidate)) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return candidate;
            }
            seed++;
        }
        return "FFFF";
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String value) {
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    public static final class DabEnsembleDefinition {
        private int ensembleId;
        private int spiRate;
        private DabErrorCorrection spiProtection = DabErrorCorrection.EEP_3A;
        public int capacityUnits(DabErrorCorrection fallback) {
            return spiProtection.capacityUnits(spiRate) + stations.stream().mapToInt(station ->
                    (station.protection() == null ? fallback : station.protection())
                            .capacityUnits(station.bitrateKbps())).sum();
        }

        public int ensembleId() { return ensembleId; }
        public int spiRate() { return spiRate; }
        public DabErrorCorrection spiProtection() { return spiProtection; }

        private final UUID id;
        private String name;
        private final List<DabStationDefinition> stations = new ArrayList<>();

        public DabEnsembleDefinition(String name) {
            this(name, UUID.randomUUID());
        }

        private DabEnsembleDefinition(String name, UUID id) {
            this.id = id;
            this.ensembleId = id.hashCode() & 0xFFFF;
            this.name = sanitizeEnsembleName(name);
        }

        public UUID id() {
            return id;
        }

        public String name() {
            return name;
        }

        public void setName(String name) {
            this.name = sanitizeEnsembleName(name);
        }

        public List<DabStationDefinition> stations() {
            return stations;
        }
    }

    public record DabStationDefinition(
            String sid,
            String label,
            String dlsText,
            boolean dlsUrlMode,
            String dlsUrl,
            String motUrl,
            byte[] motPng,
            String streamUrl,
            int bitrateKbps,
            int pty,
            String lic,
            boolean dlsPlus, DabVersion version, DabErrorCorrection protection,
            int padKbps, String logoUrl, boolean hdMot, boolean coverArt, boolean motDisabled, String motLogoUrl
    ) {
        private DabStationDefinition copy(DabVersion fallbackVersion, DabErrorCorrection fallbackProtection) {
            return new DabStationDefinition(sid, label, dlsText, dlsUrlMode, dlsUrl, motUrl,
                    motPng == null ? new byte[0] : motPng.clone(), streamUrl, bitrateKbps, pty, lic, dlsPlus,
                    version == null ? fallbackVersion : version, protection == null ? fallbackProtection : protection,
                    padKbps, logoUrl, hdMot, coverArt, motDisabled, motLogoUrl);
        }

        public DabVersion version(DabTransmitterBlockEntity tx) { return version == null ? tx.getDabVersion() : version; }
        public DabErrorCorrection protection(DabTransmitterBlockEntity tx) { return protection == null ? tx.getErrorCorrection() : protection; }
        public int effectivePadKbps() {
            return motDisabled ? 0 : Math.min(padKbps, Math.max(0, bitrateKbps - 8));
        }

        public int overheadKbps(DabTransmitterBlockEntity tx) {
            // Reserve part of the service for framing and error detection before encoding audio.
            double fraction = version(tx) == DabVersion.DAB_PLUS ? 0.092 : 0.02;
            return Math.min((int) Math.round(bitrateKbps * fraction),
                    Math.max(0, bitrateKbps - effectivePadKbps() - 8));
        }

        public int audioKbps(DabTransmitterBlockEntity tx) {
            return Math.max(8, bitrateKbps - effectivePadKbps() - overheadKbps(tx));
        }
        public boolean broadcastsMot() {
            return !motDisabled && padKbps > 0 && (coverArt || !motUrl.isBlank());
        }
        public DabStationDefinition(String sid, String label, String dlsText, boolean dlsUrlMode,
                String dlsUrl, String motUrl, byte[] motPng, String streamUrl, int bitrateKbps, int pty,
                String lic, boolean dlsPlus) {
            this(sid, label, dlsText, dlsUrlMode, dlsUrl, motUrl, motPng, streamUrl, bitrateKbps, pty,
                    lic, dlsPlus, null, null, 0, "", false, false, false, "");
        }
        public DabStationDefinition(String sid, String label, String dlsText, boolean dlsUrlMode,
                String dlsUrl, String motUrl, byte[] motPng, String streamUrl, int bitrateKbps, int pty) {
            this(sid, label, dlsText, dlsUrlMode, dlsUrl, motUrl, motPng, streamUrl, bitrateKbps, pty, "", false);
        }
        public DabStationDefinition(String sid, String label, String dlsText, boolean dlsUrlMode,
                String dlsUrl, String motUrl, byte[] motPng, String streamUrl, int bitrateKbps, int pty, String lic) {
            this(sid, label, dlsText, dlsUrlMode, dlsUrl, motUrl, motPng, streamUrl, bitrateKbps, pty, lic, false);
        }
    }
}
