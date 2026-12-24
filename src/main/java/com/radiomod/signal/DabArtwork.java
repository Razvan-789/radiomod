package com.radiomod.signal;

import com.radiomod.blockentity.DabServerBlockEntity.DabEnsembleDefinition;
import com.radiomod.blockentity.DabServerBlockEntity.DabStationDefinition;
import com.radiomod.item.RadioItem;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Reception state for one open radio, with an SPI cache shared by radios of the same type. */
public final class DabArtwork {
    private static final String CACHE_KEY = "RadioDabSpi";
    private static final byte[] EMPTY = new byte[0];
    private static final int MAX_CACHED_SLIDES = 32;
    private static final Map<ServerPlayer, Map<StationKey, CachedSlide>> MOT_CACHE = new WeakHashMap<>();
    public static final Frame NO_ARTWORK = new Frame(EMPTY, EMPTY, -1, -1);

    private static final Map<ServerPlayer, DabArtwork> PORTABLE_DX3 = new WeakHashMap<>();
    private final Map<String, Decode> decoding = new LinkedHashMap<>();
    private String tunedMux = "";
    private long spiStart;
    private String selectedSid = "";
    private CachedSlide shownFromCache;

    public record Selection(DabSfnReception.Group group, DabStationDefinition service, double signal, double snr) {}
    public record Frame(byte[] logo, byte[] mot, int progress, long cachedAtMillis) {}
    private record StationKey(ResourceLocation dimension, UUID mux, String sid) {}
    private record CachedSlide(byte[] image, long decodedAtMillis, int[] thumbnail) {}
    private static final class Decode {
        String identity = "";
        long start;
        boolean complete;
        DabArtworkAssets.Asset completedAsset;
        int progress = -1;
        long lastSeen = Long.MIN_VALUE;
    }

    public static DabArtwork portableDx3(ServerPlayer player) {
        return PORTABLE_DX3.computeIfAbsent(player, ignored -> new DabArtwork());
    }

    public static void tickPortableDx3(ServerPlayer player, Selection tuned) {
        if (tuned == null && !RadioItem.getDabStationMux(player).isBlank()) {
            int frequency = DabChannel.byIndex(RadioItem.getDabChannelIndex(player)).frequencyKhz();
            int overhead = SignalMath.countOverheadBlocks(player.level(), player.position());
            double best = Double.NEGATIVE_INFINITY;
            for (var group : DabSfnReception.scan(player, overhead, frequency)) {
                if (group.frequencyKhz() != frequency || group.signalDbuv() <= best
                        || !group.ensemble().name().equals(RadioItem.getDabStationMux(player))) continue;
                for (var service : group.ensemble().stations()) {
                    if (service.protection(group.transmitter()).decodeState(group.signalDbuv(), group.snrDb()) > 0) {
                        tuned = new Selection(group, service, group.signalDbuv(), group.snrDb());
                        best = group.signalDbuv();
                        break;
                    }
                }
            }
        }
        portableDx3(player).sample(player, "dx3", tuned, true);
    }

    public static void stopPortableDx3(ServerPlayer player) {
        DabArtwork receiver = PORTABLE_DX3.remove(player);
        if (receiver != null) receiver.clearReception();
    }

    public Frame sample(ServerPlayer player, String radio, Selection selection) {
        return sample(player, radio, selection, false);
    }

    private Frame sample(ServerPlayer player, String radio, Selection selection, boolean wholeMux) {
        if (selection == null) {
            clearReception();
            return NO_ARTWORK;
        }
        var mux = selection.group().ensemble();
        var service = selection.service();
        long tick = player.level().getGameTime();
        String key = muxKey(player, mux);
        if (!key.equals(tunedMux)) {
            clearReception();
            tunedMux = key;
            spiStart = tick;
        }
        byte[] logo = receiveSpi(player, radio, selection, tick);
        var cache = motCache(player);
        var selected = new StationKey(player.level().dimension().location(), mux.id(), service.sid());
        if (!wholeMux && !selectedSid.equals(service.sid())) {
            selectedSid = service.sid();
            shownFromCache = cache.get(selected);
        }
        if (wholeMux) {
            for (var candidate : mux.stations()) {
                if (candidate == service) continue;
                if (candidate.protection(selection.group().transmitter())
                        .decodeState(selection.signal(), selection.snr()) > 0) {
                    var station = new StationKey(selected.dimension(), mux.id(), candidate.sid());
                    decode(mux, candidate, station, cache, tick);
                } else {
                    decoding.remove(candidate.sid());
                }
            }
        }
        int progress = decode(mux, service, selected, cache, tick);
        CachedSlide slide = cache.get(selected);
        return new Frame(logo, slide == null ? EMPTY : slide.image(), progress,
                slide != null && slide == shownFromCache ? slide.decodedAtMillis() : -1);
    }

    public Frame openingFrame(ServerPlayer player, Selection selection, Frame frame) {
        if (selection == null) return frame;
        var station = new StationKey(player.level().dimension().location(), selection.group().ensemble().id(),
                selection.service().sid());
        shownFromCache = motCache(player).get(station);
        return shownFromCache == null ? frame
                : new Frame(frame.logo(), frame.mot(), frame.progress(), shownFromCache.decodedAtMillis());
    }

    /** MOT reception for a linked block display, independent of player inventory and menus. */
    public static final class DisplayReception {
        private final DabArtwork decoder = new DabArtwork();
        private final Map<StationKey, CachedSlide> cache = new LinkedHashMap<>();
        private StationKey station;

        public int[] sample(net.minecraft.world.level.Level level, Selection selection) {
            CachedSlide slide = receive(level, selection);
            return slide == null ? null : slide.thumbnail();
        }

        public byte[] sampleImage(net.minecraft.world.level.Level level, Selection selection) {
            CachedSlide slide = receive(level, selection);
            return slide == null ? null : slide.image();
        }

        private CachedSlide receive(net.minecraft.world.level.Level level, Selection selection) {
            if (selection == null) {
                clear();
                return null;
            }
            var mux = selection.group().ensemble();
            var service = selection.service();
            var key = new StationKey(level.dimension().location(), mux.id(), service.sid());
            if (!key.equals(station) || !service.broadcastsMot()) {
                clear();
                station = key;
            }
            if (!service.broadcastsMot()) return null;
            decoder.decode(mux, service, key, cache, level.getGameTime());
            return cache.get(key);
        }

        public void clear() {
            if (station == null) return;
            decoder.clearReception();
            cache.clear();
            station = null;
        }
    }

    /** A shared tuner decodes all receivable slides on its current multiplex. */
    public static final class MultiplexReception {
        private final DabArtwork decoder = new DabArtwork();
        private final Map<StationKey, CachedSlide> cache = new LinkedHashMap<>(16, .75f, true);
        private UUID ensembleId;
        private int frequency;

        public void tick(net.minecraft.world.level.Level level, DabSfnReception.Group group) {
            UUID nextId = group == null ? null : group.ensemble().id();
            int nextFrequency = group == null ? 0 : group.frequencyKhz();
            if (!java.util.Objects.equals(ensembleId, nextId) || frequency != nextFrequency) {
                ensembleId = nextId;
                frequency = nextFrequency;
                decoder.clearReception();
            }
            if (group == null) return;
            var mux = group.ensemble();
            for (var service : mux.stations()) {
                if (service.broadcastsMot() && service.protection(group.transmitter())
                        .decodeState(group.signalDbuv(), group.snrDb()) > 0) {
                    var key = new StationKey(level.dimension().location(), mux.id(), service.sid());
                    decoder.decode(mux, service, key, cache, level.getGameTime(),
                            Math.max(MAX_CACHED_SLIDES, mux.stations().size()));
                } else {
                    decoder.decoding.remove(service.sid());
                }
            }
        }

        public Frame frame(net.minecraft.world.level.Level level, DabSfnReception.Group group,
                           DabStationDefinition station) {
            if (group == null || station == null || !station.broadcastsMot()) return NO_ARTWORK;
            var key = new StationKey(level.dimension().location(), group.ensemble().id(), station.sid());
            var slide = cache.get(key);
            var decode = group.ensemble().id().equals(ensembleId) && frequency == group.frequencyKhz()
                    ? decoder.decoding.get(station.sid()) : null;
            return new Frame(EMPTY, slide == null ? EMPTY : slide.image(),
                    decode == null ? -1 : decode.progress, slide == null ? -1 : slide.decodedAtMillis());
        }

        public void reset() {
            ensembleId = null;
            decoder.clearReception();
        }
    }

    private int decode(DabEnsembleDefinition mux, DabStationDefinition service,
                       StationKey station, Map<StationKey, CachedSlide> cache, long tick) {
        return decode(mux, service, station, cache, tick, MAX_CACHED_SLIDES);
    }

    private int decode(DabEnsembleDefinition mux, DabStationDefinition service,
                       StationKey station, Map<StationKey, CachedSlide> cache, long tick, int cacheLimit) {
        Decode decode = decoding.computeIfAbsent(service.sid(), ignored -> new Decode());
        if (decode.lastSeen == tick) return decode.progress;
        if (!decode.complete && decode.lastSeen != Long.MIN_VALUE && tick - decode.lastSeen > 25)
            decode.identity = "";
        decode.lastSeen = tick;
        boolean coverArt = service.coverArt();
        String logoUrl = coverArt ? (service.motLogoUrl().isBlank() ? service.logoUrl() : service.motLogoUrl()) : "";
        if (!service.broadcastsMot()) {
            cache.remove(station);
            decode.identity = "";
            return decode.progress = -1;
        }
        var libraryArt = coverArt ? com.radiomod.server.AudioLibraryMedia.nowPlayingArtwork(service.streamUrl()) : null;
        boolean playlist = libraryArt != null && com.radiomod.server.AudioLibraryMedia.isPlaylist(service.streamUrl());
        String dls = coverArt ? Dx3Catalog.limit(DabDlsResolver.text(service).strip(), 256) : "";
        int loop = switch (service.padKbps()) {
            case 24 -> 200;
            case 18 -> 260;
            case 12 -> 340;
            default -> 400;
        };
        String assetKey = service.motUrl() + "\n" + dls + "\n" + service.label()
                + "\n" + logoUrl + "\n" + service.hdMot() + "\n" + coverArt + "\n" + playlist + "\n" + libraryArt;
        String identity = loop + "\n" + assetKey;
        boolean changed = !identity.equals(decode.identity);
        if (!changed && decode.complete && !decode.completedAsset.retryArtwork() && cache.get(station) != null)
            return decode.progress = -1;
        var asset = DabArtworkAssets.slideshow(assetKey, service.motUrl(), dls, service.label(), logoUrl,
                service.hdMot(), coverArt, libraryArt, playlist);
        boolean replacement = !changed && decode.complete && asset != null && asset != decode.completedAsset;
        if (replacement && Arrays.equals(asset.bytes(), decode.completedAsset.bytes())) {
            decode.completedAsset = asset;
            replacement = false;
        }
        if (changed || replacement) {
            decode.identity = identity;
            decode.complete = false;
            long phase = Math.floorMod(tick + (long) mux.id().hashCode() + service.sid().hashCode(), loop);
            decode.start = phase == 0 ? tick : tick + loop - phase;
        }
        if (decode.complete && cache.get(station) != null) return decode.progress = -1;
        long elapsed = tick - decode.start;
        if (elapsed < 0) return decode.progress = 0;
        if (elapsed < loop) return decode.progress = (int) (100 * elapsed / loop);
        if (asset != null && asset.bytes() != null) {
            cache.put(station, new CachedSlide(asset.bytes(), System.currentTimeMillis(), asset.largeThumbnail()));
            while (cache.size() > cacheLimit) cache.remove(cache.keySet().iterator().next());
            decode.complete = true;
            decode.completedAsset = asset;
            return decode.progress = -1;
        }
        decode.start += (elapsed / loop + (elapsed % loop == 0 ? 0 : 1)) * loop;
        return decode.progress = 0;
    }

    private static Map<StationKey, CachedSlide> motCache(ServerPlayer player) {
        return MOT_CACHE.computeIfAbsent(player, ignored -> new LinkedHashMap<>(16, .75f, true));
    }

    private byte[] receiveSpi(ServerPlayer player, String radio, Selection selection, long tick) {
        var mux = selection.group().ensemble();
        if (mux.spiRate() == 0) return EMPTY;
        var asset = DabArtworkAssets.logo(selection.service().logoUrl());
        CompoundTag decoded = player.getPersistentData().getCompound(CACHE_KEY).getCompound(radio);
        if (!decoded.getBoolean(tunedMux)) {
            if (mux.spiProtection().decodeState(selection.signal(), selection.snr()) == 0) spiStart = tick;
            int duration = switch (mux.spiRate()) {
                case 128 -> 200;
                case 64 -> 300;
                default -> 400;
            };
            if (tick - spiStart < duration) return EMPTY;
            if (decoded.size() >= 256) decoded = new CompoundTag();
            decoded.putBoolean(tunedMux, true);
            CompoundTag cache = player.getPersistentData().getCompound(CACHE_KEY);
            cache.put(radio, decoded);
            player.getPersistentData().put(CACHE_KEY, cache);
        }
        return asset == null || asset.bytes() == null ? EMPTY : asset.bytes();
    }

    public static int[] thumbnail(Player player, String radio, DabEnsembleDefinition mux,
                                  DabStationDefinition service) {
        return thumbnail(player, radio, mux, service, false);
    }

    public static int[] thumbnail(Player player, String radio, DabEnsembleDefinition mux,
                                  DabStationDefinition service, boolean detailed) {
        if (mux.spiRate() == 0 || !player.getPersistentData().getCompound(CACHE_KEY)
                .getCompound(radio).getBoolean(muxKey(player, mux))) return null;
        var asset = DabArtworkAssets.logo(service.logoUrl());
        return asset == null ? null : detailed ? asset.listThumbnail() : asset.thumbnail();
    }

    public static int[] publishedLogo(DabEnsembleDefinition mux, DabStationDefinition service, boolean large) {
        if (mux.spiRate() == 0) return null;
        var asset = DabArtworkAssets.logo(service.logoUrl());
        return asset == null ? null : large ? asset.largeThumbnail() : asset.thumbnail();
    }

    public record HudImage(int[] pixels, byte[] mot) {
        public boolean slideshow() { return mot != null && mot.length > 0; }
    }

    public static HudImage hudArtwork(ServerPlayer player, String radio, Selection selection) {
        if (selection == null) return null;
        var mux = selection.group().ensemble();
        var station = new StationKey(player.level().dimension().location(), mux.id(), selection.service().sid());
        CachedSlide slide = motCache(player).get(station);
        if (selection.service().broadcastsMot() && slide != null && slide.image() != null)
            return new HudImage(null, slide.image());
        if (mux.spiRate() == 0 || !player.getPersistentData().getCompound(CACHE_KEY)
                .getCompound(radio).getBoolean(muxKey(player, mux))) return null;
        int[] pixels = publishedLogo(mux, selection.service(), true);
        return pixels == null ? null : new HudImage(pixels, null);
    }

    public void resetSpi(ServerPlayer player, String radio) {
        player.getPersistentData().getCompound(CACHE_KEY).remove(radio);
        clearReception();
    }

    public static void onPlayerClone(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event) {
        var old = event.getOriginal().getPersistentData();
        if (old.contains(CACHE_KEY))
            event.getEntity().getPersistentData().put(CACHE_KEY, old.getCompound(CACHE_KEY).copy());
    }

    private void clearReception() {
        tunedMux = "";
        selectedSid = "";
        shownFromCache = null;
        decoding.clear();
    }

    private static String muxKey(Player player, DabEnsembleDefinition mux) {
        return player.level().dimension().location() + "/" + mux.id() + "/" + mux.spiRate() + "/" + mux.spiProtection();
    }
}
