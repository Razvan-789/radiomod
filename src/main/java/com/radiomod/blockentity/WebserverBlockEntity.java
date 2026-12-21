package com.radiomod.blockentity;

import com.radiomod.Radio;
import com.radiomod.server.TransmitterChunkLoading;
import com.radiomod.signal.DrmSignal;
import com.radiomod.signal.DabChannel;
import com.radiomod.signal.MagicDabReception;
import com.radiomod.signal.SignalMath;
import com.radiomod.signal.SpectrumAnalyserState;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import com.radiomod.signal.WebserverNetwork;
import com.radiomod.signal.WebserverReception;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** One shared receiver and tuning state for all tablet viewers. */
public class WebserverBlockEntity extends BlockEntity {
    private String location = "New webserver";
    private String backgroundUrl = "";
    private int themeColor = 0x8BD15B;
    private boolean drm;
    private int dabChannel = DabChannel.nearestIndexForFrequencyKhz(227_360);
    private String dabSid = "";
    private MagicDabReception dabReception;
    private SpectrumAnalyserState.Settings spectrumSettings;
    private final LinkedHashSet<String> favourites = new LinkedHashSet<>();
    private long laptopDabUntil = Long.MIN_VALUE;
    private static final int FM_DEFAULT_COLOR = 0x8BD15B;

    public boolean laptop() { return getBlockState().is(Radio.LAPTOP_BLOCK.get()); }

    public SpectrumAnalyserState.Settings spectrumSettings() {
        if (spectrumSettings == null) spectrumSettings = new SpectrumAnalyserState.Settings();
        return spectrumSettings;
    }

    public boolean laptopDabActive() {
        return laptop() && level != null && level.getGameTime() < laptopDabUntil;
    }

    public void touchLaptopDab() { laptopDabUntil = level.getGameTime() + 40; }

    public List<String> favourites() { return List.copyOf(favourites); }

    public void toggleFavourite(String sid) {
        if (!sid.matches("[0-9A-F]{1,16}")) return;
        if (favourites.remove(sid) || favourites.size() < 512 && favourites.add(sid)) setChanged();
    }

    public boolean magicDab() { return getBlockState().is(Radio.MAGIC_DAB_WEBSERVER_BLOCK.get()); }
    public int dabChannel() { return dabChannel; }
    public String dabSid() { return dabSid; }
    public MagicDabReception dabReception() {
        if (dabReception == null) dabReception = new MagicDabReception();
        return dabReception;
    }
    public void tuneDab(int channel, String sid) {
        channel = DabChannel.clampIndex(channel);
        if (dabChannel == channel && dabSid.equals(sid)) return;
        dabChannel = channel;
        dabSid = sid;
        dabReception().invalidate();
        setChanged();
    }
    private int fmFrequencyKhz = 101_700, drmFrequencyKhz = 1_000;
    @Nullable private BlockPos antennaPos;
    private final int[] history = new int[60];
    private int historyCount, historyHead;
    private WebserverReception.Sample sample = WebserverReception.Sample.EMPTY;

    public WebserverBlockEntity(BlockPos pos, BlockState state) {
        super(Radio.WEBSERVER_BLOCK_ENTITY.get(), pos, state);
        Arrays.fill(history, -1_000);
    }
    public String location() {
        if (!location.equals("New webserver")) return location;
        return laptop() ? "Radio Laptop" : magicDab() ? "Magic DAB Webserver" : location;
    }
    public String backgroundUrl() { return backgroundUrl; }
    public int themeColor() { return themeColor(magicDab()); }
    public int themeColor(boolean dab) { return dab && themeColor == FM_DEFAULT_COLOR ? 0xAB91FF : themeColor; }
    public boolean drm() { return drm; }
    public int frequencyKhz() { return drm ? drmFrequencyKhz : fmFrequencyKhz; }
    @Nullable public BlockPos antennaPos() { return antennaPos; }
    public void setAntennaPos(@Nullable BlockPos pos) {
        antennaPos = pos == null ? null : pos.immutable();
        sample = WebserverReception.Sample.EMPTY;
        WebserverReception.clear(this);
        if (dabReception != null) dabReception.antennaChanged();
        setChanged();
    }
    public boolean hasAntennaConnected() {
        return antennaPos != null && level != null && (!laptop() || level.hasChunkAt(antennaPos)
                || com.radiomod.signal.MovingRadioPositions.isOnContraption(level, antennaPos))
                && level.getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna
                && !(antenna instanceof LoopAntennaBlockEntity)
                && worldPosition.equals(antenna.getLinkedTransmitterPos());
    }
    public BlockPos receivePos() { return hasAntennaConnected() ? antennaPos : worldPosition; }
    public void setMode(boolean drm) {
        if (this.drm != drm) {
            this.drm = drm; sample = WebserverReception.Sample.EMPTY;
            WebserverReception.clear(this); setChanged();
        }
    }
    public void setFrequencyKhz(int frequency) {
        int previous = frequencyKhz();
        if (drm) drmFrequencyKhz = Math.max(150, Math.min(DrmSignal.MAX_KHZ, frequency));
        else fmFrequencyKhz = SignalMath.clampFmFrequencyKhz(frequency);
        if (frequencyKhz() != previous) {
            sample = WebserverReception.Sample.EMPTY;
            WebserverReception.clear(this); setChanged();
        }
    }
    public void setLocation(String value) {
        location = clean(value, 64);
        if (location.isBlank()) location = "New webserver";
        setChanged();
    }
    public void setBackgroundUrl(String value) {
        String cleaned = clean(value, 512);
        backgroundUrl = cleaned.startsWith("https://") || cleaned.startsWith("http://") ? cleaned : "";
        setChanged();
    }
    public void setThemeColor(int rgb) { themeColor = rgb & 0xFFFFFF; setChanged(); }
    public WebserverReception.Sample sample() { return sample; }
    private long laptopFmSampleTick = Long.MIN_VALUE;

    public void sampleLaptopFm() {
        long tick = level.getGameTime();
        if (laptopFmSampleTick != tick) {
            laptopFmSampleTick = tick;
            updateFmSample(tick);
        }
    }

    private void updateFmSample(long tick) {
        sample = WebserverReception.sample(this);
        if (tick - lastHistoryTick >= 20 || lastHistoryTick == Long.MIN_VALUE) {
            lastHistoryTick = tick;
            history[historyHead] = (int) Math.round(sample.signalDbuv() * 10);
            historyHead = (historyHead + 1) % 60;
            historyCount = Math.min(60, historyCount + 1);
        }
    }

    private long lastHistoryTick = Long.MIN_VALUE;
    public int[] history() {
        int[] ordered = new int[60];
        Arrays.fill(ordered, -1_000);
        for (int i = 0; i < historyCount; i++)
            ordered[60 - historyCount + i] = history[(historyHead - historyCount + i + 60) % 60];
        return ordered;
    }
    public static void tick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,
                            WebserverBlockEntity webserver) {
        if (level.isClientSide()) return;
        if (webserver.magicDab() || webserver.laptopDabActive()) {
            if (level.getGameTime() % 4 == Math.floorMod(pos.hashCode(), 4)) webserver.dabReception().tick(webserver);
        }
        if (!webserver.magicDab() && !webserver.laptop() && level.getGameTime() % 4 == 0) {
            webserver.updateFmSample(level.getGameTime());
        }
    }
    @Override public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide() && !laptop()) {
            WebserverNetwork.add(level, worldPosition);
            TransmitterChunkLoading.forceChunkForTransmitter(level, worldPosition);
        }
    }
    @Override public void setRemoved() {
        if (level != null && !level.isClientSide()) WebserverNetwork.remove(level, worldPosition);
        super.setRemoved();
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("DabChannel", dabChannel); tag.putString("DabSid", dabSid);
        tag.putString("Location", location); tag.putString("BackgroundUrl", backgroundUrl);
        tag.putInt("ThemeColor", themeColor); tag.putBoolean("Drm", drm);
        tag.putInt("FmFrequencyKhz", fmFrequencyKhz); tag.putInt("DrmFrequencyKhz", drmFrequencyKhz);
        AntennaLink.save(tag, "AntennaPos", this, antennaPos);
        if (laptop()) {
            var list = new ListTag();
            favourites.forEach(sid -> list.add(StringTag.valueOf(sid)));
            tag.put("Favourites", list);
            tag.put("Spectrum", spectrumSettings().save());
            if (dabReception != null) tag.put("DabScan", dabReception.saveScan());
        }
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        location = clean(tag.getString("Location"), 64);
        if (location.isBlank()) location = "New webserver";
        setBackgroundUrl(tag.getString("BackgroundUrl"));
        themeColor = tag.contains("ThemeColor") ? tag.getInt("ThemeColor") & 0xFFFFFF : magicDab() ? 0xAB91FF : 0x8BD15B;
        if (tag.contains("DabChannel")) dabChannel = DabChannel.clampIndex(tag.getInt("DabChannel"));
        dabSid = clean(tag.getString("DabSid"), 16);
        drm = tag.getBoolean("Drm");
        fmFrequencyKhz = tag.contains("FmFrequencyKhz") ? SignalMath.clampFmFrequencyKhz(tag.getInt("FmFrequencyKhz")) : 101_700;
        drmFrequencyKhz = tag.contains("DrmFrequencyKhz")
                ? Math.clamp(tag.getInt("DrmFrequencyKhz"), 150, DrmSignal.MAX_KHZ) : 1_000;
        antennaPos = AntennaLink.load(tag, "AntennaPos", getBlockPos());
        if (laptop()) {
            favourites.clear();
            var list = tag.getList("Favourites", Tag.TAG_STRING);
            for (int i = 0; i < Math.min(list.size(), 512); i++) {
                String sid = list.getString(i);
                if (sid.matches("[0-9A-F]{1,16}")) favourites.add(sid);
            }
            spectrumSettings().load(tag.getCompound("Spectrum"));
            if (tag.contains("DabScan")) dabReception().loadScan(tag.getCompound("DabScan"));
        }
    }
    private static String clean(String value, int max) {
        if (value == null) return "";
        String cleaned = value.strip().replaceAll("[\\p{Cntrl}]", "");
        return cleaned.substring(0, Math.min(max, cleaned.length()));
    }
}
