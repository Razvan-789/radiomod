package com.radiomod.blockentity;

import com.radiomod.Radio;
import com.radiomod.server.TransmitterChunkLoading;
import com.radiomod.signal.DrmSignal;
import com.radiomod.signal.SignalMath;
import com.radiomod.signal.SignalNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public class DrmTransmitterBlockEntity extends BlockEntity {
    @Override public void setChanged() {
        super.setChanged();
        SignalNetwork.markChanged(level);
    }
    private int frequencyKhz = 1000, powerW = 50, mode, bandwidthKhz = 10;
    private String streamUrl = "", imageUrl = "", serviceLabel = "DRM Service", shortLabel = "DRM", textMessage = "", lic = "";
    private String siteName = "";
    @Nullable private BlockPos antennaPos;

    public DrmTransmitterBlockEntity(BlockPos pos, BlockState state) {
        super(Radio.DRM_TRANSMITTER_BLOCK_ENTITY.get(), pos, state);
    }
    public int getFrequencyKhz() { return frequencyKhz; }
    public CompoundTag createPreset(HolderLookup.Provider registries) {
        CompoundTag preset = saveWithoutMetadata(registries);
        preset.remove("FrequencyKhz"); preset.remove("PowerW"); preset.remove("AntennaPos"); preset.remove("SiteName");
        return preset;
    }
    public void applyPreset(CompoundTag preset, HolderLookup.Provider registries) {
        CompoundTag settings = saveWithoutMetadata(registries);
        for (String key : preset.getAllKeys()) {
            if (!key.equals("FrequencyKhz") && !key.equals("PowerW") && !key.equals("AntennaPos")
                    && !key.equals("SiteName")
                    && !key.equals("id") && !key.equals("x") && !key.equals("y") && !key.equals("z"))
                settings.put(key, preset.get(key).copy());
        }
        loadAdditional(settings, registries);
        streamUrl = com.radiomod.server.ServerAudioProxy.restartUploadedAudioClock(streamUrl);
        setChanged();
    }
    public int getPowerW() { return powerW; }
    public String getSiteName() { return siteName; }
    public void setSiteName(String value) {
        String cleaned = com.radiomod.signal.TransmitterSites.clean(value);
        if (!siteName.equals(cleaned)) { siteName = cleaned; setChanged(); }
    }
    public int getMode() { return mode; }
    public String getModeLabel() { return "ABCD".substring(mode, mode + 1); }
    public int getBandwidthKhz() { return bandwidthKhz; }
    public String getStreamUrl() { return streamUrl; }
    public String getImageUrl() { return imageUrl; }
    public String getServiceLabel() { return serviceLabel; }
    public String getShortLabel() { return shortLabel; }
    public String getTextMessage() { return textMessage; }
    public String getBroadcastText() {
        return textMessage.isBlank()
                ? limit(com.radiomod.server.AudioLibraryMedia.nowPlaying(streamUrl), 256) : textMessage;
    }
    public String getLic() { return lic; }
    @Nullable public BlockPos getAntennaPos() { return antennaPos; }
    public void setAntennaPos(@Nullable BlockPos pos) {
        BlockPos previous = antennaPos;
        antennaPos = pos == null ? null : pos.immutable();
        if (level instanceof ServerLevel serverLevel) {
            if (inOtherChunk(previous) && (pos == null || ChunkPos.asLong(pos) != ChunkPos.asLong(previous)))
                TransmitterChunkLoading.drmTicket(serverLevel, worldPosition, previous, false);
            refreshBroadcastTickets(serverLevel);
        }
        setChanged();
    }

    private boolean inOtherChunk(@Nullable BlockPos pos) {
        return pos != null && ChunkPos.asLong(pos) != ChunkPos.asLong(worldPosition);
    }

    private void refreshBroadcastTickets(ServerLevel level) {
        level.getServer().executeIfPossible(() -> {
            if (isRemoved() || level.getBlockEntity(worldPosition) != this) return;
            TransmitterChunkLoading.drmTicket(level, worldPosition, worldPosition, true);
            if (inOtherChunk(antennaPos)) TransmitterChunkLoading.drmTicket(level, worldPosition, antennaPos, true);
        });
    }

    public void releaseBroadcastTickets() {
        if (level instanceof ServerLevel serverLevel) {
            TransmitterChunkLoading.drmTicket(serverLevel, worldPosition, worldPosition, false);
            if (inOtherChunk(antennaPos)) TransmitterChunkLoading.drmTicket(serverLevel, worldPosition, antennaPos, false);
        }
    }
    public boolean hasAntennaConnected() {
        return antennaPos != null && level != null && level.getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna
                && !(antenna instanceof LoopAntennaBlockEntity)
                && !(antenna instanceof YagiAntennaBlockEntity)
                && worldPosition.equals(antenna.getLinkedTransmitterPos());
    }
    public double antennaGainToward(Vec3 target) {
        return SignalMath.linkedAntennaGainDb(level, antennaPos, worldPosition, target);
    }
    public int getOpusBitrateKbps() {
        int[] perFiveKhz = {24, 20, 16, 12};
        return perFiveKhz[mode] * bandwidthKhz / 5;
    }
    public int getMp3BitrateKbps() {
        return com.radiomod.server.ServerAudioProxy.opusEquivalentMp3BitrateKbps(getOpusBitrateKbps());
    }
    public double getMinimumSnrDb() { return new double[]{15, 12, 9, 6}[mode] + (bandwidthKhz == 20 ? 3 : bandwidthKhz == 5 ? -1 : 0); }
    public void setFrequencyKhz(int value) { frequencyKhz = DrmSignal.clampFrequency(value); setChanged(); }
    public void setPowerW(int value) {
        int clamped = SignalMath.clampPowerW(value);
        if (powerW == clamped) return;
        powerW = clamped;
        setChanged();
        Radio.transmitterPowerChanged(level, worldPosition);
    }
    public void cycleMode() { mode = (mode + 1) % 4; setChanged(); }
    public void cycleBandwidth() { bandwidthKhz = bandwidthKhz == 5 ? 10 : bandwidthKhz == 10 ? 20 : 5; setChanged(); }
    public void setText(String field, String value) {
        if (value == null) return;
        String text = value.strip();
        switch (field) {
            case "stream" -> streamUrl = allowedUrl(text) ? limit(text, 1024) : "";
            case "image" -> imageUrl = allowedImageUrl(text) ? limit(text, 1024) : "";
            case "service" -> serviceLabel = limit(text, 64);
            case "short" -> shortLabel = limit(text, 16);
            case "message" -> textMessage = limit(text, 256);
            case "lic" -> lic = limit(text, 16);
            default -> { return; }
        }
        setChanged();
    }
    private static boolean allowedUrl(String value) {
        return value.isBlank() || value.startsWith("https://") || value.startsWith("http://") || value.startsWith("radio-file://");
    }
    private static boolean allowedImageUrl(String value) {
        return value.isBlank() || value.startsWith("https://") || value.startsWith("http://");
    }
    private static String limit(String text, int max) { return text.substring(0, Math.min(max, text.length())); }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            SignalNetwork.registerTransmitter(serverLevel, worldPosition);
            com.radiomod.signal.TransmitterSites.reconcile(serverLevel, worldPosition);
            refreshBroadcastTickets(serverLevel);
        }
    }
    @Override public void setRemoved() {
        if (level != null && !level.isClientSide()) SignalNetwork.unregisterTransmitter(level, worldPosition);
        super.setRemoved();
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("FrequencyKhz", frequencyKhz); tag.putInt("PowerW", powerW);
        tag.putInt("Mode", mode); tag.putInt("BandwidthKhz", bandwidthKhz);
        tag.putString("StreamUrl", streamUrl); tag.putString("ImageUrl", imageUrl);
        tag.putString("ServiceLabel", serviceLabel); tag.putString("ShortLabel", shortLabel);
        tag.putString("TextMessage", textMessage);
        tag.putString("SiteName", siteName);
        tag.putString("Lic", lic);
        if (antennaPos != null) tag.putLong("AntennaPos", antennaPos.asLong());
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        frequencyKhz = DrmSignal.clampFrequency(tag.getInt("FrequencyKhz"));
        powerW = SignalMath.clampPowerW(tag.getInt("PowerW"));
        mode = Math.max(0, Math.min(3, tag.getInt("Mode")));
        int savedBandwidth = tag.getInt("BandwidthKhz");
        bandwidthKhz = savedBandwidth == 5 || savedBandwidth == 20 ? savedBandwidth : 10;
        String savedStream = tag.getString("StreamUrl").strip();
        String savedImage = tag.getString("ImageUrl").strip();
        streamUrl = allowedUrl(savedStream) ? limit(savedStream, 1024) : "";
        imageUrl = allowedImageUrl(savedImage) ? limit(savedImage, 1024) : "";
        serviceLabel = limit(tag.getString("ServiceLabel"), 64);
        shortLabel = limit(tag.getString("ShortLabel"), 16);
        textMessage = limit(tag.getString("TextMessage"), 256);
        lic = limit(tag.getString("Lic"), 16);
        siteName = com.radiomod.signal.TransmitterSites.clean(tag.getString("SiteName"));
        antennaPos = tag.contains("AntennaPos") ? BlockPos.of(tag.getLong("AntennaPos")) : null;
    }
}
