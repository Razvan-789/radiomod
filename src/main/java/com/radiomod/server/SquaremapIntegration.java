package com.radiomod.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.radiomod.Config;
import com.radiomod.Radio;
import com.radiomod.server.CoverageOutline.Rectangle;
import com.radiomod.blockentity.DabServerBlockEntity;
import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.blockentity.DrmTransmitterBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.signal.RegistryCountries;
import com.radiomod.signal.DabErrorCorrection;
import com.radiomod.signal.DrmSignal;
import com.radiomod.signal.MovingRadioPositions;
import com.radiomod.signal.PtyNames;
import com.radiomod.signal.SignalMath;
import com.radiomod.signal.SignalNetwork;
import com.radiomod.signal.TransmitterSites;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import xyz.jpenilla.squaremap.api.marker.MultiPolygon;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.MapWorld;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.SimpleLayerProvider;
import xyz.jpenilla.squaremap.api.Squaremap;
import xyz.jpenilla.squaremap.api.SquaremapProvider;
import xyz.jpenilla.squaremap.api.WorldIdentifier;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;

/** Optional, server-only Squaremap layers and web assets. Never loaded without Squaremap. */
public final class SquaremapIntegration {
    private static final Key SITES = Key.of("radio_sites");
    private static final int[] FM_THRESHOLDS = {5, 25, 50, 75};
    // Increase this when the contour sampling formula or stored geometry changes.
    private static final int COVERAGE_CACHE_VERSION = 3;
    private static final String[] ICONS = {"tx-lo.png", "tx-lo-sel.png", "tx-med.png",
            "tx-med-sel.png", "tx-hi.png", "tx-hi-sel.png"};
    private static final int[] ICON_SIZES = {19, 23, 27};
    private static final Map<String, Layers> LAYERS = new HashMap<>();
    private static final Map<String, Long> PUBLISHED_REVISIONS = new HashMap<>();
    private static final Map<String, CachedCoverage> COVERAGE_CACHE = new HashMap<>();
    private static final int GRID_RADIUS = 8192;
    private static final int GRID_STEP = 128;
    private static final int GRID_SIZE = GRID_RADIUS * 2 / GRID_STEP + 1;
    private static final int POWER_UPDATE_DELAY = 40;
    private static final int LIVE_ROWS_PER_BATCH = 2;
    private static final int IDLE_ROWS_PER_BATCH = 16;
    private static final Map<CoverageTarget, Long> POWER_UPDATES = new LinkedHashMap<>();
    private static final ArrayDeque<CoverageTarget> MANUAL_UPDATES = new ArrayDeque<>();
    private static final ArrayDeque<CoverageTarget> FULL_UPDATES = new ArrayDeque<>();
    private static CompletableFuture<?> coverageJob;
    private static Generation liveGeneration;
    private static Generation fullGeneration;
    private static boolean fullScheduled;
    private static boolean fullPaused;
    private static volatile boolean playersOnline;
    private static int fullTotal;
    private static int fullCompleted;
    private static int fullSkipped;
    private static java.util.concurrent.ExecutorService coverageWorker;

    private static java.util.concurrent.ExecutorService coverageWorker() {
        if (coverageWorker == null) coverageWorker = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "radio-squaremap-coverage");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        return coverageWorker;
    }
    private static Path coverageCachePath;
    private static long pendingSinceTick;
    private static long retryAfterTick;
    private static boolean warned;

    private SquaremapIntegration() { }

    public static void tick(MinecraftServer server) {
        if (!ModList.get().isLoaded("squaremap")) return;
        tickCoverage(server);
        boolean changed = PUBLISHED_REVISIONS.isEmpty();
        for (ServerLevel level : server.getAllLevels()) {
            String dimension = level.dimension().location().toString();
            if (!PUBLISHED_REVISIONS.containsKey(dimension)
                    || PUBLISHED_REVISIONS.get(dimension) != SignalNetwork.revision(level)) changed = true;
        }
        if (!changed) { pendingSinceTick = 0; return; }
        long tick = server.getTickCount();
        if (pendingSinceTick == 0) pendingSinceTick = tick;
        // Coalesce rapid edits into one rebuild; idle transmitters cause no sampling.
        if (tick - pendingSinceTick < 20 || tick < retryAfterTick) return;
        try {
            Squaremap squaremap = SquaremapProvider.get();
            if (squaremap == null) { retryAfterTick = tick + 400; return; }
            publish(server, squaremap);
            PUBLISHED_REVISIONS.clear();
            for (ServerLevel level : server.getAllLevels()) PUBLISHED_REVISIONS.put(
                    level.dimension().location().toString(), SignalNetwork.revision(level));
            pendingSinceTick = 0;
            retryAfterTick = 0;
            warned = false;
        } catch (IllegalStateException notReady) {
            // Squaremap may register its API after our first server tick.
            retryAfterTick = tick + 400;
        } catch (Exception ex) {
            if (!warned) Radio.LOGGER.warn("Squaremap radio integration is unavailable: {}", ex.toString());
            warned = true;
            retryAfterTick = tick + 400;
        }
    }

    public static void stop() {
        coverageJob = null;
        POWER_UPDATES.clear();
        MANUAL_UPDATES.clear();
        FULL_UPDATES.clear();
        liveGeneration = fullGeneration = null;
        fullScheduled = fullPaused = false;
        fullTotal = fullCompleted = fullSkipped = 0;
        if (coverageWorker != null) {
            coverageWorker.shutdownNow();
            coverageWorker = null;
        }
        LAYERS.clear();
        PUBLISHED_REVISIONS.clear();
        COVERAGE_CACHE.clear();
        coverageCachePath = null;
        pendingSinceTick = 0;
        retryAfterTick = 0;
        warned = false;
    }

    private static void publish(MinecraftServer server, Squaremap map) throws IOException {
        Path cachePath = server.getWorldPath(LevelResource.ROOT).resolve("radio_squaremap_coverage.json");
        loadCoverageCache(cachePath);
        Path web = map.webDir().toAbsolutePath().normalize();
        Path assets = web.resolve("radio-map");
        Files.createDirectories(assets);
        for (String name : ICONS) copyResource(assets.resolve(name), "/assets/radio/squaremap/" + name);
        copyResource(assets.resolve("radio-map.css"), "/assets/radio/squaremap/radio-map.css");
        copyResource(assets.resolve("radio-map.js"), "/assets/radio/squaremap/radio-map.js");
        inject(web.resolve("index.html"));
        JsonArray worlds = new JsonArray();
        RegistryCountries countries = RegistryCountries.get(server);
        for (ServerLevel level : server.getAllLevels()) {
            String dimension = level.dimension().location().toString();
            MapWorld world = map.getWorldIfEnabled(WorldIdentifier.parse(dimension)).orElse(null);
            if (world == null) continue;
            Layers layers = ensureLayers(world, dimension);
            layers.clear(world);
            List<Tx> transmitters = scan(level, countries);
            List<Site> sites = merge(level, dimension, transmitters);
            JsonObject jsonWorld = new JsonObject();
            jsonWorld.addProperty("dimension", dimension);
            JsonArray jsonSites = new JsonArray();
            for (Tx tx : transmitters) addCoverage(world, layers, dimension, tx);
            for (Site site : sites) {
                registerIcon(map, site);
                Marker icon = Marker.icon(Point.of(site.center.getX() + .5, site.center.getZ() + .5),
                        iconKey(site, false), ICON_SIZES[iconTier(site.power)])
                        .markerOptions(MarkerOptions.builder().hoverTooltip(
                                escapeHtml(site.name) + " · " + site.programmes.size() + " radio service(s)").build());
                layers.sites.addMarker(Key.of("radio_site_" + site.id), icon);
                jsonSites.add(siteJson(dimension, site));
            }
            jsonWorld.add("sites", jsonSites);
            worlds.add(jsonWorld);
        }
        JsonObject root = new JsonObject();
        root.add("worlds", worlds);
        Path tmp = Files.createTempFile(assets, "radio-data-", ".tmp");
        try {
            Files.writeString(tmp, root.toString(), StandardCharsets.UTF_8);
            try { Files.move(tmp, assets.resolve("data.json"), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, assets.resolve("data.json"), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(tmp); }
    }

    private static Layers ensureLayers(MapWorld world, String dimension) {
        Layers layers = LAYERS.computeIfAbsent(dimension, ignored -> new Layers());
        if (world.layerRegistry().hasEntry(SITES) && world.layerRegistry().get(SITES) != layers.sites)
            world.layerRegistry().unregister(SITES);
        if (!world.layerRegistry().hasEntry(SITES)) world.layerRegistry().register(SITES, layers.sites);
        return layers;
    }

    private static List<Tx> scan(ServerLevel level, RegistryCountries countries) {
        List<Tx> result = new ArrayList<>();
        for (BlockPos pos : SignalNetwork.getTransmitters(level)) {
            if (!level.hasChunkAt(pos)) continue;
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof TransmitterBlockEntity fm) {
                String name = fm.getRdsLongPs().isBlank() ? fm.getRdsPs() : fm.getRdsLongPs();
                if (name.isBlank()) name = "FM station";
                result.add(new Tx(pos, "FM", fm.getFrequencyKhz(), fm.getPowerW(), fm.hasAntennaConnected(),
                        fm.isDirectionalEnabled(), fm.getDirectionDegrees(),
                        List.of(new Programme(name, fm.getRdsPi(), countries.countryFor(fm.getRdsPi()),
                                fm.getFrequencyKhz(), fm.getPowerW(), "FM", coverageLabel(pos, fm.getFrequencyKhz()))), be));
            } else if (be instanceof DabTransmitterBlockEntity dab) {
                DabServerBlockEntity.DabEnsembleDefinition mux = dab.resolveBroadcastMux();
                List<Programme> programmes = new ArrayList<>();
                if (mux != null) for (var station : mux.stations()) {
                    boolean hasMot = station.broadcastsMot();
                    String remarks = (hasMot
                            ? "MOT Slideshow" : "") + (station.dlsPlus()
                            ? (hasMot ? ", DLS+" : "DLS+") : "");
                    programmes.add(new Programme(station.label(), station.sid(), countries.countryFor(station.sid()),
                            dab.getFrequencyKhz(), dab.getPowerW(), station.version(dab).getLabel(),
                            coverageLabel(pos, dab.getFrequencyKhz()), mux.spiRate() > 0 ? publicHttpUrl(station.logoUrl()) : "", mux.name(),
                            PtyNames.name(station.pty()), station.version(dab).getLabel() + " / "
                                    + station.version(dab).getCodecLabel(), station.audioKbps(dab),
                            station.protection(dab).getLabel(), remarks, publicHttpUrl(station.streamUrl()),
                            !station.streamUrl().isBlank()));
                }
                result.add(new Tx(pos, "DAB", dab.getFrequencyKhz(), dab.getPowerW(), dab.hasAntennaConnected(),
                        dab.isDirectionalEnabled(), dab.getDirectionDegrees(), programmes, be));
            } else if (be instanceof DrmTransmitterBlockEntity drm) {
                result.add(new Tx(pos, "DRM", drm.getFrequencyKhz(), drm.getPowerW(), drm.hasAntennaConnected(),
                        false, 0, List.of(new Programme(drm.getServiceLabel(), "", "Unknown",
                        drm.getFrequencyKhz(), drm.getPowerW(), "DRM", coverageLabel(pos, drm.getFrequencyKhz()))), be));
            }
        }
        result.sort(Comparator.comparing(Tx::pos));
        return result;
    }

    /** Connected components of transmitters no more than 50 blocks apart. */
    private static List<Site> merge(ServerLevel level, String dimension, List<Tx> transmitters) {
        int n = transmitters.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++)
            if (transmitters.get(i).pos().distSqr(transmitters.get(j).pos()) <= 50 * 50) {
                int a = root(parent, i), b = root(parent, j);
                parent[b] = a;
            }
        Map<Integer, List<Tx>> groups = new HashMap<>();
        for (int i = 0; i < n; i++) groups.computeIfAbsent(root(parent, i), ignored -> new ArrayList<>()).add(transmitters.get(i));
        List<Site> sites = new ArrayList<>();
        for (List<Tx> group : groups.values()) {
            Tx strongest = group.stream().max(Comparator.comparingInt(Tx::power)).orElseThrow();
            List<Programme> programmes = new ArrayList<>();
            for (Tx tx : group) programmes.addAll(tx.programmes());
            programmes.sort(Comparator.comparingInt(Programme::frequencyKhz).thenComparing(Programme::name));
            String id = Integer.toHexString(dimension.hashCode()) + "_"
                    + Long.toUnsignedString(group.stream().mapToLong(tx -> tx.pos().asLong()).min().orElse(0), 16);
            sites.add(new Site(id, strongest.pos(), strongest.power(),
                    TransmitterSites.displayName(level, strongest.pos()), programmes));
        }
        sites.sort(Comparator.comparing(Site::id));
        return sites;
    }
    private static int root(int[] parent, int i) {
        while (parent[i] != i) { parent[i] = parent[parent[i]]; i = parent[i]; }
        return i;
    }

    private static String coverageLabel(BlockPos pos, int frequencyKhz) {
        return "Radio coverage " + formatFrequency(frequencyKhz) + " MHz @ "
                + pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private static String publicHttpUrl(String value) {
        if (value == null || value.isBlank()) return "";
        try {
            java.net.URI uri = java.net.URI.create(value.strip());
            String scheme = uri.getScheme();
            return scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    ? uri.toString() : "";
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    public static void powerChanged(ServerLevel level, BlockPos pos) {
        POWER_UPDATES.put(new CoverageTarget(level.dimension(), pos.immutable()),
                (long) level.getServer().getTickCount() + POWER_UPDATE_DELAY);
    }

    public static boolean scheduleFullCoverage(Consumer<Component> reply) {
        if (fullScheduled || fullTotal != 0) {
            reply.accept(Component.literal("A full Squaremap coverage pass is already scheduled or running."));
            return false;
        }
        fullScheduled = true;
        Radio.LOGGER.info("Squaremap full coverage scheduled for when the server is empty.");
        reply.accept(Component.literal("Full Squaremap coverage scheduled. Progress will appear in the server log."));
        return true;
    }

    public static boolean requestCoverage(ServerLevel level, BlockPos origin, Consumer<Component> reply) {
        List<BlockPos> targets = TransmitterSites.members(level, origin);
        if (targets.isEmpty()) {
            reply.accept(Component.literal("Select a loaded FM, DAB or DRM transmitter."));
            return false;
        }
        int queued = 0;
        for (BlockPos pos : targets) {
            CoverageTarget target = new CoverageTarget(level.dimension(), pos);
            if (MANUAL_UPDATES.contains(target)) continue;
            MANUAL_UPDATES.add(target);
            POWER_UPDATES.remove(target);
            queued++;
        }
        reply.accept(Component.literal("Queued Squaremap coverage for " + queued + " transmitter(s)."));
        return queued > 0;
    }

    private static void tickCoverage(MinecraftServer server) {
        boolean idle = server.getPlayerCount() == 0;
        playersOnline = !idle;
        if (fullTotal > 0 && fullPaused == idle) {
            fullPaused = !idle;
            Radio.LOGGER.info("Squaremap full coverage {} at {}/{} transmitters.",
                    idle ? "resumed" : "paused", fullCompleted, fullTotal);
        }
        if (coverageJob != null || (!fullScheduled && fullTotal == 0 && liveGeneration == null
                && MANUAL_UPDATES.isEmpty() && POWER_UPDATES.isEmpty())) return;

        Squaremap map;
        try {
            map = SquaremapProvider.get();
        } catch (IllegalStateException unavailable) {
            return;
        }

        if (idle && fullScheduled) {
            fullScheduled = false;
            for (ServerLevel level : server.getAllLevels()) {
                if (map.getWorldIfEnabled(WorldIdentifier.parse(level.dimension().location().toString())).isEmpty()) continue;
                SignalNetwork.getTransmitters(level).stream().sorted()
                        .map(pos -> new CoverageTarget(level.dimension(), pos)).forEach(FULL_UPDATES::add);
            }
            fullTotal = FULL_UPDATES.size();
            Radio.LOGGER.info("Squaremap full coverage started for {} transmitters.", fullTotal);
            if (fullTotal == 0) Radio.LOGGER.info("Squaremap full coverage finished. No transmitters to map.");
        }

        if (idle && fullTotal > 0) {
            if (fullGeneration == null) {
                CoverageTarget target = FULL_UPDATES.poll();
                if (target != null) {
                    fullGeneration = prepare(server, map, target, true);
                    if (fullGeneration == null) finishFullTarget(false);
                    else {
                        POWER_UPDATES.remove(target);
                        MANUAL_UPDATES.remove(target);
                        if (liveGeneration != null && liveGeneration.target.equals(target)) liveGeneration = null;
                    }
                }
            }
            if (fullGeneration != null) submitBatch(server, fullGeneration, IDLE_ROWS_PER_BATCH);
            return;
        }

        long tick = server.getTickCount();
        if (liveGeneration != null && POWER_UPDATES.containsKey(liveGeneration.target)) liveGeneration = null;
        if (liveGeneration == null) {
            CoverageTarget target = MANUAL_UPDATES.poll();
            if (target == null) {
                for (Iterator<Map.Entry<CoverageTarget, Long>> it = POWER_UPDATES.entrySet().iterator(); it.hasNext();) {
                    var entry = it.next();
                    if (entry.getValue() > tick) continue;
                    target = entry.getKey();
                    it.remove();
                    break;
                }
            }
            if (target != null) liveGeneration = prepare(server, map, target, false);
        }
        if (liveGeneration != null && (tick & 1) == 0) submitBatch(server, liveGeneration, LIVE_ROWS_PER_BATCH);
    }

    private static Generation prepare(MinecraftServer server, Squaremap map, CoverageTarget target, boolean full) {
        ServerLevel level = server.getLevel(target.dimension);
        if (level == null || !level.hasChunkAt(target.pos)
                || map.getWorldIfEnabled(WorldIdentifier.parse(target.dimension.location().toString())).isEmpty()) return null;
        var source = coverageSource(level, level.getBlockEntity(target.pos));
        if (source == null) return null;
        var terrain = TerrainSurvey.coverageTerrain(level);
        if (terrain == null) {
            if (!full && Config.TERRAIN_SURVEY.get() && !level.dimensionType().hasCeiling())
                POWER_UPDATES.put(target, (long) server.getTickCount() + 200);
            return null;
        }
        return new Generation(target, source, terrain, new CoverageScale(Config.getKilometersPerBlock(),
                Config.getNoiseFloorMinDbuv(), Config.getNoiseFloorMaxDbuv()), full);
    }

    private static void submitBatch(MinecraftServer server, Generation generation, int rows) {
        Path cache = server.getWorldPath(LevelResource.ROOT).resolve("radio_squaremap_coverage.json");
        loadCoverageCache(cache);
        var job = CompletableFuture.supplyAsync(() -> {
            generation.sample(rows);
            if (generation.row < GRID_SIZE) return null;
            return new CachedCoverage(generation.source.kind, generation.bands);
        }, coverageWorker());
        coverageJob = job;
        job.whenComplete((result, failure) -> server.execute(() -> {
            if (coverageJob != job) return;
            coverageJob = null;
            if (failure == null && result == null) return;
            ServerLevel level = server.getLevel(generation.target.dimension);
            BlockEntity transmitter = level == null || !level.hasChunkAt(generation.target.pos)
                    ? null : level.getBlockEntity(generation.target.pos);
            int power = powerOf(transmitter, generation.source.kind);
            boolean stale = power != generation.source.power || POWER_UPDATES.containsKey(generation.target);
            if (failure != null) Radio.LOGGER.warn("Could not generate Squaremap coverage for {}", generation.target.pos, failure);
            if (result != null && !stale) {
                COVERAGE_CACHE.put(coverageKey(generation.target.dimension.location().toString(), generation.target.pos), result);
                Map<String, CachedCoverage> snapshot = Map.copyOf(COVERAGE_CACHE);
                coverageWorker().execute(() -> {
                    try {
                        saveCoverageCache(cache, snapshot);
                    } catch (IOException ex) {
                        Radio.LOGGER.warn("Could not save Squaremap coverage cache", ex);
                    }
                });
                PUBLISHED_REVISIONS.clear();
                retryAfterTick = 0;
            }
            if (generation.full) {
                fullGeneration = null;
                if (stale && power >= 0) FULL_UPDATES.add(generation.target);
                else finishFullTarget(!stale && failure == null);
            } else {
                liveGeneration = null;
            }
        }));
    }

    private static int powerOf(BlockEntity entity, String kind) {
        return switch (entity) {
            case TransmitterBlockEntity fm when kind.equals("FM") -> fm.getPowerW();
            case DabTransmitterBlockEntity dab when kind.equals("DAB") -> dab.getPowerW();
            case DrmTransmitterBlockEntity drm when kind.equals("DRM") -> drm.getPowerW();
            case null, default -> -1;
        };
    }

    private static void finishFullTarget(boolean success) {
        if (!success) fullSkipped++;
        fullCompleted++;
        Radio.LOGGER.info("Squaremap full coverage progress: {}/{} transmitters processed ({} skipped).",
                fullCompleted, fullTotal, fullSkipped);
        if (fullCompleted == fullTotal) {
            Radio.LOGGER.info("Squaremap full coverage finished: {} updated, {} skipped.",
                    fullTotal - fullSkipped, fullSkipped);
            fullTotal = fullCompleted = fullSkipped = 0;
            fullPaused = false;
        }
    }

    private static String coverageKey(String dimension, BlockPos pos) {
        return dimension + "|" + pos.asLong();
    }

    private static int coverageBand(String kind, int band) {
        return kind.equals("FM") ? band + 1 : kind.equals("DAB") ? 5 : 6;
    }

    static byte[] tabletCoverage(ServerLevel level, long position, int x, int z, int horizontal, int span,
                                 int columns, int rows) {
        CachedCoverage cached = COVERAGE_CACHE.get(coverageKey(level.dimension().location().toString(), BlockPos.of(position)));
        if (cached == null) return new byte[0];
        byte[] colors = {0, 1, 2, 3, 4, 5, 6};
        var palette = new java.awt.image.IndexColorModel(8, colors.length, colors, colors, colors);
        var image = new BufferedImage(columns, rows, BufferedImage.TYPE_BYTE_INDEXED, palette);
        var graphics = image.createGraphics();
        try {
            graphics.scale(columns / (double) horizontal, rows / (double) span);
            graphics.translate(-x, -z);
            for (int band = 0; band < cached.areas.size(); band++) {
                int index = coverageBand(cached.kind, band);
                graphics.setColor(new Color(index, index, index));
                graphics.fill(cached.areas.get(band));
            }
        } finally {
            graphics.dispose();
        }
        byte[] packed = new byte[columns * rows];
        var raster = image.getRaster();
        for (int row = 0; row < rows; row++) for (int col = 0; col < columns; col++)
            packed[row * columns + col] = (byte) raster.getSample(col, row, 0);
        return packed;
    }

    private static void addCoverage(MapWorld world, Layers layers, String dimension, Tx tx) {
        CachedCoverage cached = COVERAGE_CACHE.get(coverageKey(dimension, tx.pos));
        if (cached == null || !cached.kind.equals(tx.kind)) return;
        Key key = Key.of("radio_cov_" + Long.toUnsignedString(tx.pos.asLong(), 16));
        SimpleLayerProvider coverage = SimpleLayerProvider.builder(coverageLabel(tx.pos, tx.frequencyKhz))
                .defaultHidden(true).layerPriority(30).zIndex(10).build();
        for (int i = 0; i < cached.bands.size(); i++) {
            var parts = cached.outlines.get(i);
            if (parts.isEmpty()) continue;
            boolean fm = tx.kind.equals("FM");
            Color color = new Color(com.radiomod.network.TabletMapPayloads.coverageColor(coverageBand(tx.kind, i)));
            String tooltip = tx.kind + " " + formatFrequency(tx.frequencyKhz) + " MHz"
                    + (fm ? " · ≥" + FM_THRESHOLDS[i] + " dBµV" : "");
            coverage.addMarker(Key.of("radio_area_" + i), Marker.multiPolygon(parts)
                    .markerOptions(MarkerOptions.builder().stroke(false).fill(true).fillColor(color)
                            .fillOpacity(fm ? .38 : .42).clickTooltip(tooltip).build()));
        }
        if (!coverage.registeredMarkers().isEmpty()) {
            world.layerRegistry().register(key, coverage);
            layers.coverage.add(key);
            layers.coverageLabels.add(coverageLabel(tx.pos, tx.frequencyKhz));
        }
    }

    private static CoverageSource coverageSource(ServerLevel level, BlockEntity entity) {
        if (entity instanceof TransmitterBlockEntity fm) {
            return source(level, fm, fm.getAntennaPos(), "FM", fm.getFrequencyKhz(), fm.getPowerW(),
                    fm.hasAntennaConnected(), fm.isDirectionalEnabled(), fm.getDirectionDegrees(),
                    null, 0, fm::antennaGainToward);
        }
        if (entity instanceof DabTransmitterBlockEntity dab) {
            return source(level, dab, dab.getAntennaPos(), "DAB", dab.getFrequencyKhz(), dab.getPowerW(),
                    dab.hasAntennaConnected(), dab.isDirectionalEnabled(), dab.getDirectionDegrees(),
                    dab.getErrorCorrection(), 0, dab::antennaGainToward);
        }
        if (entity instanceof DrmTransmitterBlockEntity drm) {
            return source(level, drm, drm.getAntennaPos(), "DRM", drm.getFrequencyKhz(), drm.getPowerW(),
                    drm.hasAntennaConnected(), false, 0, null, drm.getMinimumSnrDb(), drm::antennaGainToward);
        }
        return null;
    }

    private static CoverageSource source(ServerLevel level, BlockEntity entity, BlockPos antenna, String kind,
                                         int frequency, int power, boolean linked, boolean directional, int azimuth,
                                         DabErrorCorrection protection, double minimumSnr,
                                         java.util.function.ToDoubleFunction<Vec3> gainAt) {
        Vec3 position = MovingRadioPositions.world(level, linked ? antenna : entity.getBlockPos());
        double[] gain = new double[360];
        for (int i = 0; i < gain.length; i++) {
            double angle = i * Math.PI / 180;
            gain[i] = gainAt.applyAsDouble(position.add(Math.cos(angle) * 1024, 0, Math.sin(angle) * 1024));
        }
        return new CoverageSource(entity.getBlockPos(), position, kind, frequency, power, linked, directional,
                azimuth, protection, minimumSnr, DrmSignal.isNight(level), gain);
    }

    private static void loadCoverageCache(Path path) {
        if (path.equals(coverageCachePath)) return;
        coverageCachePath = path;
        COVERAGE_CACHE.clear();
        if (!Files.isRegularFile(path)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("version").getAsInt() != COVERAGE_CACHE_VERSION) return;
            for (Map.Entry<String, com.google.gson.JsonElement> entry : root.getAsJsonObject("entries").entrySet()) {
                JsonObject data = entry.getValue().getAsJsonObject();
                String kind = data.get("kind").getAsString();
                if (!List.of("FM", "DAB", "DRM").contains(kind)) throw new IllegalArgumentException("Invalid coverage type");
                List<List<Rectangle>> bands = new ArrayList<>();
                for (var values : data.getAsJsonArray("bands")) {
                    List<Rectangle> rectangles = new ArrayList<>();
                    for (var bounds : values.getAsJsonArray()) {
                        JsonArray rect = bounds.getAsJsonArray();
                        if (rect.size() != 4) throw new IllegalArgumentException("Invalid coverage rectangle");
                        rectangles.add(new Rectangle(rect.get(0).getAsInt(), rect.get(1).getAsInt(),
                                rect.get(2).getAsInt(), rect.get(3).getAsInt()));
                    }
                    bands.add(List.copyOf(rectangles));
                }
                if (bands.size() != (kind.equals("FM") ? FM_THRESHOLDS.length : 1))
                    throw new IllegalArgumentException("Invalid coverage band count");
                COVERAGE_CACHE.put(entry.getKey(), new CachedCoverage(kind, List.copyOf(bands)));
            }
        } catch (IOException | RuntimeException invalid) {
            COVERAGE_CACHE.clear();
            Radio.LOGGER.warn("Ignoring invalid Squaremap coverage cache: {}", invalid.toString());
        }
    }

    private static void saveCoverageCache(Path path, Map<String, CachedCoverage> coverage) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", COVERAGE_CACHE_VERSION);
        JsonObject entries = new JsonObject();
        coverage.keySet().stream().sorted().forEach(key -> {
            CachedCoverage cached = coverage.get(key);
            JsonObject data = new JsonObject();
            data.addProperty("kind", cached.kind);
            JsonArray bands = new JsonArray();
            for (List<Rectangle> rectangles : cached.bands) {
                JsonArray band = new JsonArray();
                for (Rectangle rectangle : rectangles) {
                    JsonArray bounds = new JsonArray();
                    bounds.add(rectangle.x1()); bounds.add(rectangle.z1());
                    bounds.add(rectangle.x2()); bounds.add(rectangle.z2());
                    band.add(bounds);
                }
                bands.add(band);
            }
            data.add("bands", bands);
            entries.add(key, data);
        });
        root.add("entries", entries);
        Path tmp = Files.createTempFile(path.getParent(), "radio-coverage-", ".tmp");
        try {
            Files.writeString(tmp, root.toString(), StandardCharsets.UTF_8);
            try { Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(tmp); }
    }

    private static final class Generation {
        final CoverageTarget target;
        final CoverageSource source;
        final TerrainSurvey.Dimension terrain;
        final CoverageScale scale;
        final boolean full;
        final List<List<Rectangle>> bands = new ArrayList<>();
        final int startX;
        final int startZ;
        int row;

        Generation(CoverageTarget target, CoverageSource source, TerrainSurvey.Dimension terrain,
                   CoverageScale scale, boolean full) {
            this.target = target;
            this.source = source;
            this.terrain = terrain;
            this.scale = scale;
            this.full = full;
            startX = (int) Math.floor(source.position.x) - GRID_RADIUS - GRID_STEP / 2;
            startZ = (int) Math.floor(source.position.z) - GRID_RADIUS - GRID_STEP / 2;
            int count = source.kind.equals("FM") ? FM_THRESHOLDS.length : 1;
            for (int i = 0; i < count; i++) bands.add(new ArrayList<>());
        }

        void sample(int rows) {
            int end = Math.min(row + rows, GRID_SIZE);
            for (; row < end; row++) {
                if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Coverage interrupted");
                if (full && playersOnline) return;
                int z = startZ + row * GRID_STEP;
                int band = -1;
                int from = startX;
                for (int column = 0; column <= GRID_SIZE; column++) {
                    int x = startX + column * GRID_STEP;
                    int next = column == GRID_SIZE ? -1
                            : coverageBand(source, terrain, scale, x + GRID_STEP / 2, z + GRID_STEP / 2);
                    if (next == band) continue;
                    if (band >= 0) bands.get(band).add(new Rectangle(from, z, x, z + GRID_STEP));
                    band = next;
                    from = x;
                }
            }
        }
    }

    private static int coverageBand(CoverageSource source, TerrainSurvey.Dimension terrain,
                                    CoverageScale scale, int x, int z) {
        short ground = terrain.height(Math.floorDiv(x, TerrainRegion.CELL_SIZE), Math.floorDiv(z, TerrainRegion.CELL_SIZE));
        if (ground == TerrainRegion.UNKNOWN) return -1;
        Vec3 tx = source.position;
        Vec3 rx = new Vec3(x, ground, z);
        boolean fm = source.kind.equals("FM");
        boolean dab = source.kind.equals("DAB");
        int frequency = source.frequency;
        double angle = Math.toDegrees(Math.atan2(z - tx.z, x - tx.x));
        double gain = source.gain[Math.floorMod((int) Math.round(angle), source.gain.length)];
        double noise = SignalMath.calculateNoiseFloorDbuv(rx, scale.noiseMin, scale.noiseMax);
        double signal;
        if (!fm && !dab) {
            var paths = DrmSignal.paths(tx, rx, frequency, source.power, source.linked, source.night,
                    scale.kilometersPerBlock);
            double direct = paths.ground() + gain;
            double loss = TerrainSurvey.coverageLoss(terrain, tx, rx, frequency, (direct - noise) * .48);
            signal = Math.max(direct - loss, paths.sky() + gain);
            return signal >= 5 && (signal - noise) * .48 >= source.minimumSnr ? 0 : -1;
        }
        signal = (fm ? SignalMath.calculateSignalDbuv(source.power, frequency, frequency, source.linked,
                source.directional, source.azimuth, tx, rx, 0, false, scale.kilometersPerBlock)
                : SignalMath.calculateDabSignalDbuv(source.power, frequency, frequency, source.linked,
                source.directional, source.azimuth, tx, rx, 0, false, scale.kilometersPerBlock)) + gain;
        if (signal < (fm ? FM_THRESHOLDS[0] : source.protection.getMinimumSignalDbuv())) return -1;
        double snr = fm ? SignalMath.calculateSnrDb(signal, noise) : SignalMath.calculateDabSnrDb(signal, noise);
        signal -= TerrainSurvey.coverageLoss(terrain, tx, rx, frequency, snr);
        if (dab) return source.protection.decodeState(signal, SignalMath.calculateDabSnrDb(signal, noise)) > 0 ? 0 : -1;
        for (int band = FM_THRESHOLDS.length - 1; band >= 0; band--) {
            if (signal >= FM_THRESHOLDS[band]) return band;
        }
        return -1;
    }

    private static void registerIcon(Squaremap map, Site site) throws IOException {
        int tier = iconTier(site.power);
        for (boolean selected : new boolean[]{false, true}) {
            Key key = iconKey(site, selected);
            if (map.iconRegistry().hasEntry(key)) continue;
            String name = ICONS[tier * 2 + (selected ? 1 : 0)];
            try (InputStream stream = SquaremapIntegration.class.getResourceAsStream("/assets/radio/squaremap/" + name)) {
                if (stream == null) throw new IOException("Missing " + name);
                BufferedImage image = ImageIO.read(stream);
                map.iconRegistry().register(key, image);
            }
        }
    }
    private static int iconTier(int power) { return power < 500 ? 0 : power < 5_000 ? 1 : 2; }
    private static Key iconKey(Site site, boolean selected) {
        return Key.of("radio_tx_" + (selected ? "sel_" : "") + site.id + "_" + iconTier(site.power));
    }

    private static String formatFrequency(int khz) {
        return String.format(java.util.Locale.ROOT, "%.3f", khz / 1000.0);
    }
    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
    private static JsonObject siteJson(String dimension, Site site) {
        JsonObject json = new JsonObject();
        json.addProperty("id", site.id); json.addProperty("x", site.center.getX());
        json.addProperty("y", site.center.getY()); json.addProperty("z", site.center.getZ());
        json.addProperty("power", site.power); json.addProperty("icon", iconKey(site, false).getKey());
        json.addProperty("name", site.name);
        json.addProperty("selectedIcon", iconKey(site, true).getKey());
        JsonArray programmes = new JsonArray();
        for (Programme p : site.programmes) {
            JsonObject item = new JsonObject();
            item.addProperty("name", p.name); item.addProperty("code", p.code);
            item.addProperty("country", p.country); item.addProperty("frequency", p.frequencyKhz);
            item.addProperty("power", p.powerW); item.addProperty("type", p.type);
            item.addProperty("coverage", LAYERS.get(dimension).coverageLabels.contains(p.coverage) ? p.coverage : "");
            item.addProperty("logo", p.logo); item.addProperty("mux", p.mux);
            item.addProperty("pty", p.pty); item.addProperty("coding", p.coding);
            item.addProperty("bitrate", p.bitrate); item.addProperty("protection", p.protection);
            item.addProperty("remarks", p.remarks); item.addProperty("stream", p.streamUrl);
            item.addProperty("hasAudio", p.hasAudio);
            programmes.add(item);
        }
        json.add("programmes", programmes);
        return json;
    }
    private static void copyResource(Path target, String resource) throws IOException {
        try (InputStream stream = SquaremapIntegration.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Missing " + resource);
            Files.copy(stream, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
    private static void inject(Path index) throws IOException {
        if (!Files.isRegularFile(index)) return;
        String html = Files.readString(index, StandardCharsets.UTF_8);
        if (html.contains("radio-map/radio-map.js")) return;
        String injection = "<link rel=\"stylesheet\" href=\"radio-map/radio-map.css\">\n"
                + "<script defer src=\"radio-map/radio-map.js\"></script>\n";
        if (!html.contains("</head>")) return;
        Files.writeString(index, html.replace("</head>", injection + "</head>"), StandardCharsets.UTF_8);
    }

    private record Programme(String name, String code, String country, int frequencyKhz, int powerW,
                             String type, String coverage, String logo, String mux, String pty,
                             String coding, int bitrate, String protection, String remarks, String streamUrl,
                             boolean hasAudio) {
        private Programme(String name, String code, String country, int frequencyKhz, int powerW,
                          String type, String coverage) {
            this(name, code, country, frequencyKhz, powerW, type, coverage,
                    "", "", "", "", 0, "", "", "", false);
        }
    }
    private record Tx(BlockPos pos, String kind, int frequencyKhz, int power, boolean antenna,
                      boolean directional, int azimuth, List<Programme> programmes, BlockEntity entity) { }
    private record Site(String id, BlockPos center, int power, String name, List<Programme> programmes) { }
    private record CachedCoverage(String kind, List<List<Rectangle>> bands,
                                  List<java.awt.geom.Area> areas, List<List<MultiPolygon.MultiPolygonPart>> outlines) {
        CachedCoverage(String kind, List<List<Rectangle>> bands) {
            this(kind, bands, CoverageOutline.areas(bands));
        }

        private CachedCoverage(String kind, List<List<Rectangle>> bands, List<java.awt.geom.Area> areas) {
            this(kind, bands, areas, areas.stream().map(CoverageOutline::parts).toList());
        }
    }
    private record CoverageTarget(ResourceKey<Level> dimension, BlockPos pos) { }
    private record CoverageScale(double kilometersPerBlock, double noiseMin, double noiseMax) { }
    private record CoverageSource(BlockPos pos, Vec3 position, String kind, int frequency, int power,
                                  boolean linked, boolean directional, int azimuth,
                                  DabErrorCorrection protection, double minimumSnr, boolean night, double[] gain) { }
    private static final class Layers {
        final SimpleLayerProvider sites = SimpleLayerProvider.builder("Radio transmitters").layerPriority(20).zIndex(50).build();
        final List<Key> coverage = new ArrayList<>();
        final java.util.Set<String> coverageLabels = new java.util.HashSet<>();
        void clear(MapWorld world) {
            sites.clearMarkers();
            for (Key key : coverage) if (world.layerRegistry().hasEntry(key)) world.layerRegistry().unregister(key);
            coverage.clear();
            coverageLabels.clear();
        }
    }
}
