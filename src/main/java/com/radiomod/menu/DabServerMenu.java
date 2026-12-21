package com.radiomod.menu;

import com.radiomod.Radio;
import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.network.SyncDabTiiEditorPayload;
import com.radiomod.network.TabletMapPayloads;
import com.radiomod.server.TabletMaps;
import com.radiomod.signal.SignalNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import com.radiomod.blockentity.DabServerBlockEntity;
import com.radiomod.blockentity.DabServerBlockEntity.DabEnsembleDefinition;
import com.radiomod.blockentity.DabServerBlockEntity.DabStationDefinition;
import com.radiomod.server.StreamHistory;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public class DabServerMenu extends AbstractContainerMenu {
    private record ServerLocation(ResourceKey<Level> dimension, BlockPos pos) {}
    private record MuxCopy(ServerLocation source, DabEnsembleDefinition mux) {}
    private record StationCopy(ServerLocation source, UUID muxId, DabStationDefinition station) {}
    private static final WeakHashMap<ServerPlayer, MuxCopy> MUX_CLIPBOARD = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, StationCopy> STATION_CLIPBOARD = new WeakHashMap<>();
    public static final int MODE_ENSEMBLES = 0;
    public static final int MODE_STATIONS = 1;
    public static final int MODE_STATION_DETAIL = 2;

    public static final int BUTTON_ENSEMBLE_PREV = 0;
    public static final int BUTTON_ENSEMBLE_NEXT = 1;
    public static final int BUTTON_ENSEMBLE_ADD = 2;
    public static final int BUTTON_ENSEMBLE_REMOVE = 3;
    public static final int BUTTON_ENSEMBLE_OPEN = 4;
    public static final int BUTTON_BACK = 5;
    public static final int BUTTON_STATION_PREV = 6;
    public static final int BUTTON_STATION_NEXT = 7;
    public static final int BUTTON_STATION_ADD = 8;
    public static final int BUTTON_STATION_REMOVE = 9;
    public static final int BUTTON_STATION_OPEN = 10;
    public static final int BUTTON_STATION_DLS_MODE_TOGGLE = 11;
    public static final int BUTTON_EDIT_ENSEMBLE_NAME = 12;
    private static final int BUTTON_SELECT_ENSEMBLE_BASE = 10_000;
    private static final int BUTTON_SELECT_STATION_BASE = 20_000;

    private static final int ENSEMBLE_NAME_MAX = 32;
    private static final int SID_MAX = 8;
    private static final int LABEL_MAX = 32;
    private static final int DLS_TEXT_MAX = 128;
    private static final int URL_MAX = 200;
    private static final int BITRATE_MAX = 4;
    private static final int STATUS_MAX = 64;
    private static final int ENSEMBLE_LIST_SIZE = 6;
    private static final int STATION_LIST_SIZE = 8;
    private static final int LIST_ENTRY_MAX = 24;

    @Nullable
    private final DabServerBlockEntity blockEntity;
    private final Player owner;
    private final DataSlot modeSlot;
    private final DataSlot selectedEnsembleSlot;
    private final DataSlot selectedStationSlot;
    private final DataSlot ensembleCountSlot;
    private final DataSlot stationCountSlot;
    private final DataSlot stationDlsUrlModeSlot;
    private final DataSlot stationDlsPlusSlot;
    private final DataSlot stationSaveRevisionSlot;
    private final DataSlot stationPtySlot;
    private final DataSlot stationLicLengthSlot;
    private final DataSlot[] stationLicSlots;
    private final DataSlot muxCapacitySlot;
    private final DataSlot muxUsedSlot;
    private final DataSlot[] ensembleNameSlots;
    private final DataSlot ensembleNameLengthSlot;
    private final DataSlot[] stationSidSlots;
    private final DataSlot stationSidLengthSlot;
    private final DataSlot[] stationLabelSlots;
    private final DataSlot stationLabelLengthSlot;
    private final DataSlot[] stationDlsTextSlots;
    private final DataSlot stationDlsTextLengthSlot;
    private final DataSlot[] stationDlsUrlSlots;
    private final DataSlot stationDlsUrlLengthSlot;
    private final DataSlot[] stationMotUrlSlots;
    private final DataSlot stationMotUrlLengthSlot;
    private final DataSlot[] stationStreamUrlSlots;
    private final DataSlot stationStreamUrlLengthSlot;
    private final DataSlot[] stationBitrateSlots;
    private final DataSlot stationBitrateLengthSlot;
    private final DataSlot[] statusSlots;
    private final DataSlot statusLengthSlot;
    private final DataSlot[] ensembleListLengthSlots;
    private final DataSlot[][] ensembleListCharSlots;
    private final DataSlot[] stationListLengthSlots;
    private final DataSlot[][] stationListCharSlots;
    private String statusMessage = "";

    public DabServerMenu(int containerId, Inventory inventory) {
        this(containerId, inventory, null);
    }

    public DabServerMenu(int containerId, Inventory inventory, @Nullable DabServerBlockEntity blockEntity) {
        super(Radio.DAB_SERVER_MENU.get(), containerId);
        this.blockEntity = blockEntity;
        this.owner = inventory.player;
        modeSlot = addDataSlot(DataSlot.standalone());
        selectedEnsembleSlot = addDataSlot(DataSlot.standalone());
        selectedStationSlot = addDataSlot(DataSlot.standalone());
        ensembleCountSlot = addDataSlot(DataSlot.standalone());
        stationCountSlot = addDataSlot(DataSlot.standalone());
        stationDlsUrlModeSlot = addDataSlot(DataSlot.standalone());
        stationDlsPlusSlot = addDataSlot(DataSlot.standalone());
        stationSaveRevisionSlot = addDataSlot(DataSlot.standalone());
        stationPtySlot = addDataSlot(DataSlot.standalone());
        stationLicLengthSlot = addDataSlot(DataSlot.standalone());
        stationLicSlots = addCharSlots(16);
        muxCapacitySlot = addDataSlot(DataSlot.standalone());
        muxUsedSlot = addDataSlot(DataSlot.standalone());
        ensembleNameLengthSlot = addDataSlot(DataSlot.standalone());
        ensembleNameSlots = addCharSlots(ENSEMBLE_NAME_MAX);
        stationSidLengthSlot = addDataSlot(DataSlot.standalone());
        stationSidSlots = addCharSlots(SID_MAX);
        stationLabelLengthSlot = addDataSlot(DataSlot.standalone());
        stationLabelSlots = addCharSlots(LABEL_MAX);
        stationDlsTextLengthSlot = addDataSlot(DataSlot.standalone());
        stationDlsTextSlots = addCharSlots(DLS_TEXT_MAX);
        stationDlsUrlLengthSlot = addDataSlot(DataSlot.standalone());
        stationDlsUrlSlots = addCharSlots(URL_MAX);
        stationMotUrlLengthSlot = addDataSlot(DataSlot.standalone());
        stationMotUrlSlots = addCharSlots(URL_MAX);
        stationStreamUrlLengthSlot = addDataSlot(DataSlot.standalone());
        stationStreamUrlSlots = addCharSlots(URL_MAX);
        stationBitrateLengthSlot = addDataSlot(DataSlot.standalone());
        stationBitrateSlots = addCharSlots(BITRATE_MAX);
        statusLengthSlot = addDataSlot(DataSlot.standalone());
        statusSlots = addCharSlots(STATUS_MAX);
        ensembleListLengthSlots = new DataSlot[ENSEMBLE_LIST_SIZE];
        ensembleListCharSlots = new DataSlot[ENSEMBLE_LIST_SIZE][];
        for (int i = 0; i < ENSEMBLE_LIST_SIZE; i++) {
            ensembleListLengthSlots[i] = addDataSlot(DataSlot.standalone());
            ensembleListCharSlots[i] = addCharSlots(LIST_ENTRY_MAX);
        }
        stationListLengthSlots = new DataSlot[STATION_LIST_SIZE];
        stationListCharSlots = new DataSlot[STATION_LIST_SIZE][];
        for (int i = 0; i < STATION_LIST_SIZE; i++) {
            stationListLengthSlots[i] = addDataSlot(DataSlot.standalone());
            stationListCharSlots[i] = addCharSlots(LIST_ENTRY_MAX);
        }

        modeSlot.set(MODE_ENSEMBLES);
        selectedEnsembleSlot.set(0);
        selectedStationSlot.set(0);
        stationDlsUrlModeSlot.set(0);
        stationDlsPlusSlot.set(0);
        stationSaveRevisionSlot.set(0);
        syncData();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (blockEntity == null) {
            return false;
        }
        if (id >= BUTTON_SELECT_STATION_BASE) {
            int stationIndex = id - BUTTON_SELECT_STATION_BASE;
            if (stationIndex >= 0 && stationIndex < stationCountSlot.get()) {
                selectedStationSlot.set(stationIndex);
                modeSlot.set(MODE_STATION_DETAIL);
            }
            syncData();
            broadcastChanges();
            return true;
        }
        if (id >= BUTTON_SELECT_ENSEMBLE_BASE) {
            int ensembleIndex = id - BUTTON_SELECT_ENSEMBLE_BASE;
            if (ensembleIndex >= 0 && ensembleIndex < ensembleCountSlot.get()) {
                selectedEnsembleSlot.set(ensembleIndex);
                selectedStationSlot.set(0);
                modeSlot.set(MODE_STATIONS);
            }
            syncData();
            broadcastChanges();
            return true;
        }
        switch (id) {
            case BUTTON_ENSEMBLE_PREV -> selectedEnsembleSlot.set(Math.max(0, getEnsemblePageStart() - ENSEMBLE_LIST_SIZE));
            case BUTTON_ENSEMBLE_NEXT -> selectedEnsembleSlot.set(Math.min(Math.max(0, ensembleCountSlot.get() - 1), getEnsemblePageStart() + ENSEMBLE_LIST_SIZE));
            case BUTTON_ENSEMBLE_ADD -> {
                blockEntity.addEnsemble();
                selectedEnsembleSlot.set(Math.max(0, blockEntity.getEnsembleCount() - 1));
            }
            case BUTTON_ENSEMBLE_REMOVE -> {
                blockEntity.removeEnsemble(selectedEnsembleSlot.get());
                selectedEnsembleSlot.set(Math.max(0, Math.min(selectedEnsembleSlot.get(), Math.max(0, blockEntity.getEnsembleCount() - 1))));
            }
            case BUTTON_ENSEMBLE_OPEN -> modeSlot.set(MODE_STATIONS);
            case BUTTON_EDIT_ENSEMBLE_NAME -> modeSlot.set(MODE_ENSEMBLES);
            case BUTTON_BACK -> {
                if (modeSlot.get() == MODE_STATION_DETAIL) {
                    modeSlot.set(MODE_STATIONS);
                } else if (modeSlot.get() == MODE_STATIONS) {
                    modeSlot.set(MODE_ENSEMBLES);
                }
            }
            case BUTTON_STATION_PREV -> selectedStationSlot.set(Math.max(0, getStationPageStart() - STATION_LIST_SIZE));
            case BUTTON_STATION_NEXT -> selectedStationSlot.set(Math.min(Math.max(0, stationCountSlot.get() - 1), getStationPageStart() + STATION_LIST_SIZE));
            case BUTTON_STATION_ADD -> {
                int before = blockEntity.getStationCount(selectedEnsembleSlot.get());
                blockEntity.addStation(selectedEnsembleSlot.get());
                selectedStationSlot.set(Math.max(0, blockEntity.getStationCount(selectedEnsembleSlot.get()) - 1));
                if (blockEntity.getStationCount(selectedEnsembleSlot.get()) == before) {
                    statusMessage = "Station limit or MUX capacity reached";
                }
            }
            case BUTTON_STATION_REMOVE -> {
                blockEntity.removeStation(selectedEnsembleSlot.get(), selectedStationSlot.get());
                selectedStationSlot.set(Math.max(0, Math.min(selectedStationSlot.get(), Math.max(0, blockEntity.getStationCount(selectedEnsembleSlot.get()) - 1))));
            }
            case BUTTON_STATION_OPEN -> {
                if (stationCountSlot.get() > 0) {
                    modeSlot.set(MODE_STATION_DETAIL);
                }
            }
            case BUTTON_STATION_DLS_MODE_TOGGLE -> {
                if (stationCountSlot.get() > 0) {
                    DabStationDefinition station = blockEntity.getStation(selectedEnsembleSlot.get(), selectedStationSlot.get());
                    blockEntity.updateStation(selectedEnsembleSlot.get(), selectedStationSlot.get(), station.sid(), station.label(),
                            !station.dlsUrlMode(), station.dlsText(), station.dlsUrl(), station.motUrl(), station.streamUrl(), station.bitrateKbps(), station.pty());
                }
            }
            default -> {
                return false;
            }
        }
        syncData();
        broadcastChanges();
        return true;
    }

    private final DataSlot ensembleId = addDataSlot(DataSlot.standalone());
    private final DataSlot spiRate = addDataSlot(DataSlot.standalone());
    private final DataSlot spiEc = addDataSlot(DataSlot.standalone());
    private final DataSlot serviceVersion = addDataSlot(DataSlot.standalone());
    private final DataSlot serviceEc = addDataSlot(DataSlot.standalone());
    private final DataSlot servicePad = addDataSlot(DataSlot.standalone());
    private final DataSlot artFlags = addDataSlot(DataSlot.standalone());
    private final DataSlot logoLength = addDataSlot(DataSlot.standalone());
    private final DataSlot[] logo = addCharSlots(256);
    private final DataSlot motLogoLength = addDataSlot(DataSlot.standalone());
    private final DataSlot[] motLogo = addCharSlots(256);
    private final DataSlot encodingSaveResult = addDataSlot(DataSlot.standalone());

    public int encodingSaveResult() { return encodingSaveResult.get(); }

    public int ensembleId() { return ensembleId.get() & 0xFFFF; }
    public int spiRate() { return spiRate.get(); }
    public int spiEc() { return spiEc.get(); }
    public int serviceVersion() { return serviceVersion.get(); }
    public int serviceEc() { return serviceEc.get(); }
    public int servicePad() { return servicePad.get(); }
    public int artFlags() { return artFlags.get(); }
    public String motLogoUrl() { return readString(motLogoLength, motLogo); }
    public String logoUrl() { return readString(logoLength, logo); }

    private SyncDabTiiEditorPayload tiiEditor;
    private TabletMapPayloads.View tiiTerrain;
    private int lastTiiTerrainTick = -20, lastTiiQueryTick = -20;
    private UUID cachedTiiMux;
    private long cachedTiiRevision = Long.MIN_VALUE;
    private List<SyncDabTiiEditorPayload.Transmitter> cachedTiiTransmitters = List.of();

    public SyncDabTiiEditorPayload tiiEditor() { return tiiEditor; }
    public void setTiiEditor(SyncDabTiiEditorPayload value) { tiiEditor = value; }
    public TabletMapPayloads.View tiiTerrain() { return tiiTerrain; }
    public void setTiiTerrain(TabletMapPayloads.View value) { tiiTerrain = value; }

    private boolean canEditTii(ServerPlayer player) {
        return owner == player && blockEntity != null && !blockEntity.isRemoved()
                && blockEntity.getLevel() == player.level()
                && player.position().distanceToSqr(Vec3.atCenterOf(blockEntity.getBlockPos())) <= 64
                && player.mayInteract(player.level(), blockEntity.getBlockPos())
                && getMode() != MODE_STATION_DETAIL && blockEntity.getEnsembleCount() > 0;
    }

    public void requestTiiTerrain(ServerPlayer player, TabletMapPayloads.Request request) {
        if (!canEditTii(player) || request.transmitters() || request.coverage() != null
                || !player.level().dimension().location().toString().equals(request.dimension())
                || player.tickCount - lastTiiTerrainTick < 8) return;
        lastTiiTerrainTick = player.tickCount;
        TabletMaps.send(player, request);
    }

    private void tiiAction(String action, String value) {
        if (!(owner instanceof ServerPlayer player) || !canEditTii(player)) return;
        int index = selectedEnsembleSlot.get();
        if (index < 0 || index >= blockEntity.getEnsembleCount()) return;
        var mux = blockEntity.getEnsemble(index);
        var level = player.serverLevel();
        String status = "";
        if (action.equals("tii_list")) {
            if (player.tickCount - lastTiiQueryTick < 10) return;
            lastTiiQueryTick = player.tickCount;
        } else {
            String[] fields = value.split("\n", -1);
            if (fields.length != 3 || !fields[0].equals(mux.id().toString())
                    || !fields[2].matches("(?i)[0-9a-f]{4}")) return;
            BlockPos pos;
            try {
                pos = BlockPos.of(Long.parseLong(fields[1]));
            } catch (NumberFormatException ignored) {
                return;
            }
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof DabTransmitterBlockEntity tx
                    && tx.resolveLinkedMux() == mux) {
                tx.setTiiCode(fields[2]);
                status = "TII saved";
            } else {
                status = "Transmitter unavailable or linked to a different MUX";
                cachedTiiRevision = Long.MIN_VALUE;
            }
        }
        long revision = SignalNetwork.revision(level);
        if (!mux.id().equals(cachedTiiMux) || revision != cachedTiiRevision) {
            var transmitters = new ArrayList<SyncDabTiiEditorPayload.Transmitter>();
            for (BlockPos pos : SignalNetwork.getTransmitters(level).stream().sorted().toList()) {
                if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof DabTransmitterBlockEntity tx
                        && tx.resolveLinkedMux() == mux) {
                    transmitters.add(new SyncDabTiiEditorPayload.Transmitter(pos, tx.getSiteName(),
                            tx.getFrequencyKhz(), tx.getTiiCode()));
                    if (transmitters.size() >= SyncDabTiiEditorPayload.MAX_TRANSMITTERS) break;
                }
            }
            transmitters.sort(Comparator.comparing(SyncDabTiiEditorPayload.Transmitter::site,
                    String.CASE_INSENSITIVE_ORDER).thenComparing(SyncDabTiiEditorPayload.Transmitter::pos));
            cachedTiiTransmitters = List.copyOf(transmitters);
            cachedTiiMux = mux.id();
            cachedTiiRevision = revision;
        }
        PacketDistributor.sendToPlayer(player, new SyncDabTiiEditorPayload(containerId, mux.id(),
                cachedTiiTransmitters, status));
    }

    public void applyAction(String action, String value) {
        if (blockEntity == null) {
            return;
        }
        if (action.equals("tii_list") || action.equals("tii_set")) {
            tiiAction(action, value);
            return;
        }
        int ensembleIndex = selectedEnsembleSlot.get();
        if (action.equals("copy_mux") || action.equals("paste_mux")
                || action.equals("copy_station") || action.equals("paste_station")) {
            copyAction(action, ensembleIndex, selectedStationSlot.get());
            return;
        }
        if (action.equals("copy_station_form") && !canCopy()) return;
        if (action.equals("set_mux_encoding") || action.equals("set_service_encoding")) {
            boolean saved = false;
            try {
                String[] parts = value.split("\\n", 6);
                var corrections = com.radiomod.signal.DabErrorCorrection.values();
                if (ensembleIndex < 0 || ensembleIndex >= blockEntity.getEnsembleCount()) {
                    saved = false;
                } else if (action.equals("set_mux_encoding") && parts.length == 3 && parts[2].matches("(?i)[0-9a-f]{4}")
                        && getMode() != MODE_STATION_DETAIL) {
                    saved = blockEntity.configureMux(ensembleIndex, Integer.parseInt(parts[2], 16),
                            Integer.parseInt(parts[0]), corrections[Integer.parseInt(parts[1])]);
                } else if (action.equals("set_service_encoding") && (parts.length == 5 || parts.length == 6)
                        && getMode() == MODE_STATION_DETAIL && blockEntity.getStationCount(ensembleIndex) > 0) {
                    int flags = Integer.parseInt(parts[3]);
                    saved = blockEntity.configureService(ensembleIndex, selectedStationSlot.get(),
                            com.radiomod.signal.DabVersion.values()[Integer.parseInt(parts[0])],
                            corrections[Integer.parseInt(parts[1])], Integer.parseInt(parts[2]),
                            parts[4], (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, parts.length == 6 ? parts[5] : motLogoUrl());
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) { }
            statusMessage = saved ? "Settings saved" : "Invalid settings or MUX capacity exceeded";
            int revision = (Math.abs(encodingSaveResult.get()) % 32_767) + 1;
            encodingSaveResult.set(saved ? revision : -revision);
            broadcastChanges();
            return;
        }
        if ("set_ensemble_name".equals(action)) {
            blockEntity.renameEnsemble(ensembleIndex, value);
            syncData();
            broadcastChanges();
            return;
        }

        if (modeSlot.get() != MODE_STATION_DETAIL || blockEntity.getStationCount(ensembleIndex) == 0) {
            return;
        }
        int stationIndex = selectedStationSlot.get();
        DabStationDefinition station = blockEntity.getStation(ensembleIndex, stationIndex);
        String sid = station.sid();
        String label = station.label();
        String dlsText = station.dlsText();
        String dlsUrl = station.dlsUrl();
        String motUrl = station.motUrl();
        String streamUrl = station.streamUrl();
        int bitrateKbps = station.bitrateKbps();
        int pty = station.pty();
        String lic = station.lic();
        boolean dlsUrlMode = stationDlsUrlModeSlot.get() > 0;

        switch (action) {
            case "set_sid" -> sid = value;
            case "set_label" -> label = value;
            case "set_dls_text" -> dlsText = value;
            case "set_dls_url" -> dlsUrl = value;
            case "set_mot_url" -> motUrl = value;
            case "set_stream_url" -> streamUrl = value;
            case "set_bitrate_kbps" -> {
                try {
                    bitrateKbps = Integer.parseInt(value.trim());
                } catch (NumberFormatException ignored) {
                    statusMessage = "Invalid bitrate";
                }
            }
            case "set_pty" -> {
                try {
                    pty = Integer.parseInt(value.trim());
                } catch (NumberFormatException ignored) {
                    statusMessage = "Invalid PTY";
                }
            }
            case "set_lic" -> lic = value;
            case "set_dls_plus" -> {
                boolean saved = blockEntity.updateStation(ensembleIndex, stationIndex, sid, label,
                        dlsUrlMode, dlsText, dlsUrl, motUrl, streamUrl, bitrateKbps, pty, lic,
                        Boolean.parseBoolean(value));
                statusMessage = saved ? "DLS+ " + (Boolean.parseBoolean(value) ? "enabled" : "disabled")
                        : "Could not update DLS+";
                syncData();
                broadcastChanges();
                return;
            }
            case "save_station" -> {
                boolean saved = blockEntity.updateStation(ensembleIndex, stationIndex, sid, label, dlsUrlMode,
                        dlsText, dlsUrl, motUrl, streamUrl, bitrateKbps, pty, lic);
                if (saved) rememberStation(ensembleIndex, stationIndex);
                statusMessage = saved ? "Saved station profile" : "MUX full or invalid bitrate/PTY";
                syncData();
                broadcastChanges();
                return;
            }
            case "save_station_form", "copy_station_form" -> {
                String[] parts = value.split("\u001F", -1);
                if (parts.length >= 8) {
                    sid = parts[0];
                    label = parts[1];
                    dlsText = parts[2];
                    dlsUrl = parts[3];
                    motUrl = parts[4];
                    streamUrl = parts[5];
                    try {
                        bitrateKbps = Integer.parseInt(parts[6].trim());
                    } catch (NumberFormatException ignored) {
                        bitrateKbps = station.bitrateKbps();
                    }
                    try {
                        pty = Integer.parseInt(parts[7].trim());
                    } catch (NumberFormatException ignored) {
                        pty = station.pty();
                    }
                    if (parts.length >= 9) lic = parts[8];
                }
                boolean saved = blockEntity.updateStation(ensembleIndex, stationIndex, sid, label, dlsUrlMode,
                        dlsText, dlsUrl, motUrl, streamUrl, bitrateKbps, pty, lic);
                if (saved) rememberStation(ensembleIndex, stationIndex);
                stationSaveRevisionSlot.set(stationSaveRevisionSlot.get() + 1);
                statusMessage = saved ? "Saved station profile" : "MUX full or invalid bitrate/PTY";
                if (saved && action.equals("copy_station_form")) {
                    copyAction("copy_station", ensembleIndex, stationIndex);
                    return;
                }
                syncData();
                broadcastChanges();
                return;
            }
            default -> {
                return;
            }
        }
        boolean saved = blockEntity.updateStation(ensembleIndex, stationIndex, sid, label, dlsUrlMode,
                dlsText, dlsUrl, motUrl, streamUrl, bitrateKbps, pty, lic);
        if (saved && (action.equals("set_stream_url") || action.equals("set_sid") || action.equals("set_label")))
            rememberStation(ensembleIndex, stationIndex);
        statusMessage = saved ? "Updated " + action : "MUX full or invalid bitrate/PTY";
        syncData();
        broadcastChanges();
    }

    private boolean canCopy() {
        return owner instanceof ServerPlayer player && !blockEntity.isRemoved()
                && blockEntity.getLevel() == player.level()
                && player.position().distanceToSqr(Vec3.atCenterOf(blockEntity.getBlockPos())) <= 64
                && player.mayInteract(player.level(), blockEntity.getBlockPos());
    }

    private void copyAction(String action, int mux, int station) {
        if (!(owner instanceof ServerPlayer player) || !canCopy()) return;
        boolean validMux = mux >= 0 && mux < blockEntity.getEnsembleCount();
        var location = new ServerLocation(player.level().dimension(), blockEntity.getBlockPos());
        switch (action) {
            case "copy_mux" -> {
                if (getMode() != MODE_ENSEMBLES || !validMux) return;
                MUX_CLIPBOARD.put(player, new MuxCopy(location, blockEntity.snapshotEnsemble(mux)));
                statusMessage = "MUX copied. Open another DAB Server to paste.";
            }
            case "paste_mux" -> {
                if (getMode() != MODE_ENSEMBLES) return;
                var copy = MUX_CLIPBOARD.get(player);
                statusMessage = copy == null ? "Copy a MUX first" : copy.source().equals(location)
                        ? "Open another DAB Server to paste the MUX" : blockEntity.pasteEnsemble(copy.mux());
                if (statusMessage.equals("MUX pasted")) selectedEnsembleSlot.set(blockEntity.getEnsembleCount() - 1);
            }
            case "copy_station" -> {
                if (getMode() != MODE_STATION_DETAIL || !validMux || station < 0
                        || station >= blockEntity.getStationCount(mux)) return;
                STATION_CLIPBOARD.put(player, new StationCopy(location,
                        blockEntity.getEnsemble(mux).id(), blockEntity.snapshotStation(mux, station)));
                statusMessage = "Station copied. Open another MUX to paste.";
            }
            case "paste_station" -> {
                if (getMode() != MODE_STATIONS || !validMux) return;
                var copy = STATION_CLIPBOARD.get(player);
                statusMessage = copy == null ? "Copy a station first" : !copy.source().equals(location)
                        ? "Open a MUX on the station's original server"
                        : copy.muxId().equals(blockEntity.getEnsemble(mux).id())
                                ? "Open a different MUX to paste the station" : blockEntity.pasteStation(mux, copy.station());
            }
            default -> { return; }
        }
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(statusMessage), true);
        broadcastChanges();
    }

    private void rememberStation(int ensembleIndex, int stationIndex) {
        DabStationDefinition station = blockEntity.getStation(ensembleIndex, stationIndex);
        StreamHistory.remember(owner, "DAB", station.streamUrl(), station.sid(), station.label());
    }

    @Override
    public void broadcastChanges() {
        syncData();
        super.broadcastChanges();
    }

    public int getMode() {
        return modeSlot.get();
    }

    public int getSelectedEnsembleIndex() {
        return selectedEnsembleSlot.get();
    }

    public int getSelectedStationIndex() {
        return selectedStationSlot.get();
    }

    public void uploadLogo(ServerPlayer player, com.radiomod.network.DabLogoPayload upload) {
        if (owner != player || !matchesUploadTarget(upload.ensemble(), upload.service(), upload.sid())
                || blockEntity.isRemoved() || blockEntity.getLevel() != player.level()
                || player.position().distanceToSqr(Vec3.atCenterOf(blockEntity.getBlockPos())) > 64
                || !player.mayInteract(player.level(), blockEntity.getBlockPos())) return;
        try {
            String reference = com.radiomod.server.DabLogoStorage.store(upload.png());
            PacketDistributor.sendToPlayer(player,
                    new com.radiomod.network.DabLogoPayload.Result(containerId, upload.mot(), reference));
        } catch (java.io.IOException | RuntimeException invalid) {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("Could not save the uploaded logo"), false);
        }
    }

    public boolean matchesUploadTarget(int ensembleIndex, int stationIndex, String sid) {
        return blockEntity != null && getMode() == MODE_STATION_DETAIL
                && selectedEnsembleSlot.get() == ensembleIndex && selectedStationSlot.get() == stationIndex
                && ensembleIndex >= 0 && ensembleIndex < blockEntity.getEnsembleCount()
                && stationIndex >= 0 && stationIndex < blockEntity.getStationCount(ensembleIndex)
                && blockEntity.getStation(ensembleIndex, stationIndex).sid().equals(sid);
    }

    public void setUploadedAudioSource(String source) {
        if (blockEntity == null || getMode() != MODE_STATION_DETAIL) {
            return;
        }
        int ensembleIndex = selectedEnsembleSlot.get();
        int stationIndex = selectedStationSlot.get();
        if (ensembleIndex < 0 || ensembleIndex >= blockEntity.getEnsembleCount()
                || stationIndex < 0 || stationIndex >= blockEntity.getStationCount(ensembleIndex)) {
            return;
        }
        DabStationDefinition station = blockEntity.getStation(ensembleIndex, stationIndex);
        if (blockEntity.updateStation(ensembleIndex, stationIndex, station.sid(), station.label(),
                station.dlsUrlMode(), station.dlsText(), station.dlsUrl(), station.motUrl(),
                source, station.bitrateKbps(), station.pty())) {
            statusMessage = "Library audio loaded";
            stationSaveRevisionSlot.set(stationSaveRevisionSlot.get() + 1);
            syncData();
            broadcastChanges();
        }
    }

    public int getEnsembleCount() {
        return ensembleCountSlot.get();
    }

    public int getStationCount() {
        return stationCountSlot.get();
    }

    public int getStationSaveRevision() {
        return stationSaveRevisionSlot.get();
    }

    public int getEnsemblePageStart() {
        return (Math.max(0, selectedEnsembleSlot.get()) / ENSEMBLE_LIST_SIZE) * ENSEMBLE_LIST_SIZE;
    }

    public int getStationPageStart() {
        return (Math.max(0, selectedStationSlot.get()) / STATION_LIST_SIZE) * STATION_LIST_SIZE;
    }

    public String getEnsembleName() {
        return readString(ensembleNameLengthSlot, ensembleNameSlots);
    }

    public String getStationSid() {
        return readString(stationSidLengthSlot, stationSidSlots);
    }

    public String getStationLabel() {
        return readString(stationLabelLengthSlot, stationLabelSlots);
    }

    public String getStationDlsText() {
        return readString(stationDlsTextLengthSlot, stationDlsTextSlots);
    }

    public String getStationDlsUrl() {
        return readString(stationDlsUrlLengthSlot, stationDlsUrlSlots);
    }

    public String getStationMotUrl() {
        return readString(stationMotUrlLengthSlot, stationMotUrlSlots);
    }

    public String getStationStreamUrl() {
        return readString(stationStreamUrlLengthSlot, stationStreamUrlSlots);
    }

    public String getStationBitrateKbps() {
        return readString(stationBitrateLengthSlot, stationBitrateSlots);
    }

    public int getStationPty() {
        return stationPtySlot.get();
    }
    public boolean isStationDlsPlus() { return stationDlsPlusSlot.get() > 0; }
    public String getStationLic() { return readString(stationLicLengthSlot, stationLicSlots); }

    public int getMuxCapacityUnits() {
        return muxCapacitySlot.get();
    }

    public int getMuxUsedUnits() {
        return muxUsedSlot.get();
    }

    public boolean isStationDlsUrlMode() {
        return stationDlsUrlModeSlot.get() > 0;
    }

    public String getStatusMessage() {
        return readString(statusLengthSlot, statusSlots);
    }

    public String getEnsembleListEntry(int index) {
        if (index < 0 || index >= ENSEMBLE_LIST_SIZE) {
            return "";
        }
        return readString(ensembleListLengthSlots[index], ensembleListCharSlots[index]);
    }

    public String getStationListEntry(int index) {
        if (index < 0 || index >= STATION_LIST_SIZE) {
            return "";
        }
        return readString(stationListLengthSlots[index], stationListCharSlots[index]);
    }

    public static int encodeSelectEnsembleButtonId(int index) {
        return BUTTON_SELECT_ENSEMBLE_BASE + Math.max(0, index);
    }

    public static int encodeSelectStationButtonId(int index) {
        return BUTTON_SELECT_STATION_BASE + Math.max(0, index);
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    private DataSlot[] addCharSlots(int size) {
        DataSlot[] slots = new DataSlot[size];
        for (int i = 0; i < size; i++) {
            slots[i] = addDataSlot(DataSlot.standalone());
        }
        return slots;
    }

    private void setStringSlots(String value, DataSlot lengthSlot, DataSlot[] slots, int maxLength) {
        String safe = value == null ? "" : value;
        if (safe.length() > maxLength) {
            safe = safe.substring(0, maxLength);
        }
        lengthSlot.set(safe.length());
        for (int i = 0; i < slots.length; i++) {
            slots[i].set(i < safe.length() ? safe.charAt(i) : 0);
        }
    }

    private String readString(DataSlot lengthSlot, DataSlot[] slots) {
        int length = Math.max(0, Math.min(slots.length, lengthSlot.get()));
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            builder.append((char) slots[i].get());
        }
        return builder.toString();
    }

    private void syncData() {
        if (blockEntity == null) {
            stationPtySlot.set(0);
            stationDlsPlusSlot.set(0);
            setStringSlots("", stationLicLengthSlot, stationLicSlots, 16);
            muxCapacitySlot.set(0);
            muxUsedSlot.set(0);
            setStringSlots("", ensembleNameLengthSlot, ensembleNameSlots, ENSEMBLE_NAME_MAX);
            setStringSlots("", stationSidLengthSlot, stationSidSlots, SID_MAX);
            setStringSlots("", stationLabelLengthSlot, stationLabelSlots, LABEL_MAX);
            setStringSlots("", stationDlsTextLengthSlot, stationDlsTextSlots, DLS_TEXT_MAX);
            setStringSlots("", stationDlsUrlLengthSlot, stationDlsUrlSlots, URL_MAX);
            setStringSlots("", stationMotUrlLengthSlot, stationMotUrlSlots, URL_MAX);
            setStringSlots("", stationStreamUrlLengthSlot, stationStreamUrlSlots, URL_MAX);
            setStringSlots("", stationBitrateLengthSlot, stationBitrateSlots, BITRATE_MAX);
            setStringSlots("", statusLengthSlot, statusSlots, STATUS_MAX);
            syncListSlots(0, 0);
            return;
        }

        int ensembleCount = blockEntity.getEnsembleCount();
        ensembleCountSlot.set(ensembleCount);
        if (ensembleCount <= 0) {
            stationPtySlot.set(0);
            stationDlsPlusSlot.set(0);
            setStringSlots("", stationLicLengthSlot, stationLicSlots, 16);
            muxCapacitySlot.set(0);
            muxUsedSlot.set(0);
            selectedEnsembleSlot.set(0);
            stationCountSlot.set(0);
            selectedStationSlot.set(0);
            setStringSlots("", ensembleNameLengthSlot, ensembleNameSlots, ENSEMBLE_NAME_MAX);
            setStringSlots("", stationSidLengthSlot, stationSidSlots, SID_MAX);
            setStringSlots("", stationLabelLengthSlot, stationLabelSlots, LABEL_MAX);
            setStringSlots("", stationDlsTextLengthSlot, stationDlsTextSlots, DLS_TEXT_MAX);
            setStringSlots("", stationDlsUrlLengthSlot, stationDlsUrlSlots, URL_MAX);
            setStringSlots("", stationMotUrlLengthSlot, stationMotUrlSlots, URL_MAX);
            setStringSlots("", stationStreamUrlLengthSlot, stationStreamUrlSlots, URL_MAX);
            setStringSlots("", stationBitrateLengthSlot, stationBitrateSlots, BITRATE_MAX);
            setStringSlots(statusMessage, statusLengthSlot, statusSlots, STATUS_MAX);
            syncListSlots(0, 0);
            return;
        }

        int ensembleIndex = Math.max(0, Math.min(ensembleCount - 1, selectedEnsembleSlot.get()));
        selectedEnsembleSlot.set(ensembleIndex);
        DabEnsembleDefinition ensemble = blockEntity.getEnsemble(ensembleIndex);
        muxCapacitySlot.set(DabServerBlockEntity.MUX_CAPACITY_UNITS);
        muxUsedSlot.set(blockEntity.getMuxUsedUnits(ensembleIndex));
        var artworkMux = ensemble;
        ensembleId.set(artworkMux.ensembleId());
        spiRate.set(artworkMux.spiRate());
        spiEc.set(artworkMux.spiProtection().ordinal());
        if (!artworkMux.stations().isEmpty()) {
            var service = blockEntity.getStation(ensembleIndex, selectedStationSlot.get());
            serviceVersion.set((service.version() == null ? blockEntity.defaultVersion(ensembleIndex) : service.version()).ordinal());
            serviceEc.set((service.protection() == null ? blockEntity.getMuxErrorCorrection(ensembleIndex) : service.protection()).ordinal());
            servicePad.set(service.padKbps());
            artFlags.set((service.hdMot() ? 1 : 0) | (service.coverArt() ? 2 : 0) | (service.motDisabled() ? 4 : 0));
            setStringSlots(service.logoUrl(), logoLength, logo, 256);
            setStringSlots(service.motLogoUrl(), motLogoLength, motLogo, 256);
        }
        setStringSlots(ensemble.name(), ensembleNameLengthSlot, ensembleNameSlots, ENSEMBLE_NAME_MAX);

        int stationCount = ensemble.stations().size();
        stationCountSlot.set(stationCount);
        if (stationCount <= 0) {
            stationPtySlot.set(0);
            stationDlsPlusSlot.set(0);
            setStringSlots("", stationLicLengthSlot, stationLicSlots, 16);
            selectedStationSlot.set(0);
            stationDlsUrlModeSlot.set(0);
            setStringSlots("", stationSidLengthSlot, stationSidSlots, SID_MAX);
            setStringSlots("", stationLabelLengthSlot, stationLabelSlots, LABEL_MAX);
            setStringSlots("", stationDlsTextLengthSlot, stationDlsTextSlots, DLS_TEXT_MAX);
            setStringSlots("", stationDlsUrlLengthSlot, stationDlsUrlSlots, URL_MAX);
            setStringSlots("", stationMotUrlLengthSlot, stationMotUrlSlots, URL_MAX);
            setStringSlots("", stationStreamUrlLengthSlot, stationStreamUrlSlots, URL_MAX);
            setStringSlots("", stationBitrateLengthSlot, stationBitrateSlots, BITRATE_MAX);
        } else {
            int stationIndex = Math.max(0, Math.min(stationCount - 1, selectedStationSlot.get()));
            selectedStationSlot.set(stationIndex);
            DabStationDefinition station = blockEntity.getStation(ensembleIndex, stationIndex);
            stationPtySlot.set(station.pty());
            stationDlsPlusSlot.set(station.dlsPlus() ? 1 : 0);
            setStringSlots(station.lic(), stationLicLengthSlot, stationLicSlots, 16);
            stationDlsUrlModeSlot.set(station.dlsUrlMode() ? 1 : 0);
            setStringSlots(station.sid(), stationSidLengthSlot, stationSidSlots, SID_MAX);
            setStringSlots(station.label(), stationLabelLengthSlot, stationLabelSlots, LABEL_MAX);
            setStringSlots(station.dlsText(), stationDlsTextLengthSlot, stationDlsTextSlots, DLS_TEXT_MAX);
            setStringSlots(station.dlsUrl(), stationDlsUrlLengthSlot, stationDlsUrlSlots, URL_MAX);
            setStringSlots(station.motUrl(), stationMotUrlLengthSlot, stationMotUrlSlots, URL_MAX);
            setStringSlots(station.streamUrl(), stationStreamUrlLengthSlot, stationStreamUrlSlots, URL_MAX);
            setStringSlots(Integer.toString(station.bitrateKbps()), stationBitrateLengthSlot, stationBitrateSlots, BITRATE_MAX);
        }
        setStringSlots(statusMessage, statusLengthSlot, statusSlots, STATUS_MAX);
        syncListSlots(ensembleIndex, stationCount);
    }

    private void syncListSlots(int selectedEnsembleIndex, int stationCount) {
        if (blockEntity == null) {
            for (int i = 0; i < ENSEMBLE_LIST_SIZE; i++) {
                setStringSlots("", ensembleListLengthSlots[i], ensembleListCharSlots[i], LIST_ENTRY_MAX);
            }
            for (int i = 0; i < STATION_LIST_SIZE; i++) {
                setStringSlots("", stationListLengthSlots[i], stationListCharSlots[i], LIST_ENTRY_MAX);
            }
            return;
        }
        for (int i = 0; i < ENSEMBLE_LIST_SIZE; i++) {
            int index = getEnsemblePageStart() + i;
            if (index < blockEntity.getEnsembleCount()) {
                String name = blockEntity.getEnsemble(index).name();
                setStringSlots((index + 1) + ". " + name, ensembleListLengthSlots[i], ensembleListCharSlots[i], LIST_ENTRY_MAX);
            } else {
                setStringSlots("", ensembleListLengthSlots[i], ensembleListCharSlots[i], LIST_ENTRY_MAX);
            }
        }
        for (int i = 0; i < STATION_LIST_SIZE; i++) {
            int index = getStationPageStart() + i;
            if (index < stationCount) {
                DabStationDefinition station = blockEntity.getStation(selectedEnsembleIndex, index);
                String label = station.label().isBlank() ? station.sid() : station.label();
                setStringSlots((index + 1) + ". " + label, stationListLengthSlots[i], stationListCharSlots[i], LIST_ENTRY_MAX);
            } else {
                setStringSlots("", stationListLengthSlots[i], stationListCharSlots[i], LIST_ENTRY_MAX);
            }
        }
    }
}
