package com.radiomod.server;

import com.radiomod.Config;
import com.radiomod.Radio;
import com.radiomod.signal.FmReception;
import com.radiomod.signal.MovingRadioPositions;
import com.radiomod.signal.SignalNetwork;
import com.radiomod.signal.VorNetwork;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.ChunkScanAccess;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

public final class TerrainSurvey {
    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int MAX_TRACE_CELLS = 4096;
    private static final int TRACE_CELLS_PER_TICK = 8192;
    private static final int MAX_CACHED_PATHS = 8192;
    private static final double ENDPOINT_CLEARANCE = 12.0;
    private static final double ENDPOINT_BLEND = 64.0;
    private static volatile TerrainSurvey active;

    final Map<String, Dimension> dimensions = new ConcurrentHashMap<>();
    private final LinkedHashMap<PathKey, Double> pathLoss = new LinkedHashMap<>(256, 0.75f, true);
    private final Thread worker;
    private final TerrainPreview preview;
    private volatile List<Marker> markers = List.of();
    private volatile boolean paused = true;
    private volatile boolean running = true;
    private volatile long terrainRevision;
    private long pathRevision;
    private int traceBudget;
    private int ticks;

    private TerrainSurvey(MinecraftServer server) {
        Path root = server.getWorldPath(LevelResource.ROOT);
        for (ServerLevel level : server.getAllLevels()) {
            String id = level.dimension().location().toString();
            Path regions = DimensionType.getStorageFolder(level.dimension(), root).resolve("region");
            Path cache = root.resolve("radio_terrain").resolve(level.dimension().location().getNamespace())
                    .resolve(level.dimension().location().getPath());
            dimensions.put(id, new Dimension(regions, cache, level.getChunkSource().chunkScanner(),
                    level.getMinBuildHeight(), Mth.ceillog2(level.getHeight() + 1),
                    !level.dimensionType().hasCeiling()));
        }
        preview = TerrainPreview.open(this, Config.TERRAIN_MAP_PORT.get());
        worker = new Thread(this::scan, "radio-terrain-survey");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    public static void start(MinecraftServer server) {
        if (server.isDedicatedServer() && Config.TERRAIN_SURVEY.get()) active = new TerrainSurvey(server);
    }

    public static void stop() {
        TerrainSurvey survey = active;
        active = null;
        if (survey == null) return;
        survey.running = false;
        survey.worker.interrupt();
        if (survey.preview != null) survey.preview.close();
    }

    public static void tick(MinecraftServer server) {
        TerrainSurvey survey = active;
        if (survey == null) return;
        survey.paused = server.getPlayerCount() != 0;
        survey.traceBudget = TRACE_CELLS_PER_TICK;
        if (survey.preview != null && ++survey.ticks % 20 == 1) survey.updateMarkers(server);
    }

    private void updateMarkers(MinecraftServer server) {
        List<Marker> result = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            String dimension = level.dimension().location().toString();
            level.players().forEach(player -> result.add(new Marker(dimension, "Player",
                    player.getGameProfile().getName(), player.getX(), player.getY(), player.getZ())));
            for (var pos : SignalNetwork.getTransmitters(level)) {
                if (!level.hasChunkAt(pos)) continue;
                String kind = switch (level.getBlockEntity(pos)) {
                    case com.radiomod.blockentity.TransmitterBlockEntity ignored -> "FM";
                    case com.radiomod.blockentity.DabTransmitterBlockEntity ignored -> "DAB";
                    case com.radiomod.blockentity.DrmTransmitterBlockEntity ignored -> "DRM";
                    case null, default -> "";
                };
                if (kind.isEmpty()) continue;
                Vec3 position = MovingRadioPositions.world(level, pos);
                result.add(new Marker(dimension, kind, kind + " transmitter", position.x, position.y, position.z));
            }
            for (var pos : VorNetwork.get(level)) {
                if (!level.hasChunkAt(pos)) continue;
                Vec3 position = MovingRadioPositions.world(level, pos);
                result.add(new Marker(dimension, "VOR", "VOR transmitter", position.x, position.y, position.z));
            }
            for (var broadcast : com.radiomod.signal.OrbitFm.broadcasts(level)) {
                Vec3 position = FmReception.position(broadcast);
                result.add(new Marker(dimension, "FM", "Orbital FM transmitter", position.x, position.y, position.z));
            }
        }
        markers = List.copyOf(result);
    }

    List<Marker> markers() { return markers; }

    boolean paused() { return paused; }

    private void awaitIdle() throws InterruptedException {
        while (paused) Thread.sleep(100);
        if (!running) throw new InterruptedException();
    }

    private void scan() {
        try {
            while (running) {
                for (Dimension dimension : dimensions.values()) scanDimension(dimension);
                Thread.sleep(60_000);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private void scanDimension(Dimension dimension) throws InterruptedException {
        awaitIdle();
        Set<Long> seen = new HashSet<>();
        if (!Files.isDirectory(dimension.regions)) return;
        try (var files = Files.newDirectoryStream(dimension.regions, "r.*.mca")) {
            for (Path file : files) {
                awaitIdle();
                var matcher = REGION_NAME.matcher(file.getFileName().toString());
                if (!matcher.matches()) continue;
                try {
                    int x = Integer.parseInt(matcher.group(1));
                    int z = Integer.parseInt(matcher.group(2));
                    long key = ChunkPos.asLong(x, z);
                    seen.add(key);
                    scanRegion(dimension, file, x, z, key);
                } catch (IOException | ExecutionException | NumberFormatException failure) {
                    Radio.LOGGER.warn("Could not index radio terrain region {}: {}", file, failure.toString());
                }
            }
            awaitIdle();
            if (dimension.tiles.keySet().removeIf(key -> !seen.contains(key))) terrainRevision++;
        } catch (IOException failure) {
            Radio.LOGGER.warn("Could not list radio terrain regions in {}", dimension.regions, failure);
        }
    }

    private void scanRegion(Dimension dimension, Path file, int x, int z, long key)
            throws IOException, InterruptedException, ExecutionException {
        var attrs = Files.readAttributes(file, BasicFileAttributes.class);
        long modified = attrs.lastModifiedTime().to(TimeUnit.NANOSECONDS);
        long size = attrs.size();
        Path cache = dimension.cache.resolve("r." + x + "." + z + ".bin");
        TerrainRegion current = dimension.tiles.get(key);
        if (current == null) {
            try {
                current = TerrainRegion.read(cache, x, z, dimension.minY, dimension.bits);
            } catch (IOException failure) {
                Radio.LOGGER.debug("Rebuilding unreadable radio terrain cache {}", cache, failure);
            }
            if (current != null) publish(dimension, key, current);
        }
        if (current != null && current.modified == modified && current.size == size) return;

        TerrainRegion tile = new TerrainRegion(x, z, modified, size);
        for (int slot : TerrainRegion.occupiedSlots(file)) {
            awaitIdle();
            ChunkPos pos = new ChunkPos(x * 32 + (slot & 31), z * 32 + (slot >>> 5));
            var visitor = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"),
                    new FieldSelector("Heightmaps", LongArrayTag.TYPE, "MOTION_BLOCKING_NO_LEAVES"));
            // Let storage set the pace while the server is empty, with one request in flight.
            dimension.scanner.scanChunk(pos, visitor).get();
            awaitIdle();
            if (visitor.getResult() instanceof CompoundTag tag)
                tile.addChunk(slot, tag, dimension.minY, dimension.bits);
        }
        awaitIdle();
        var after = Files.readAttributes(file, BasicFileAttributes.class);
        if (!attrs.lastModifiedTime().equals(after.lastModifiedTime()) || size != after.size()) return;
        publish(dimension, key, tile);
        tile.write(cache, dimension.minY, dimension.bits);
    }

    private void publish(Dimension dimension, long key, TerrainRegion tile) {
        dimension.tiles.put(key, tile);
        terrainRevision++;
    }

    /** RF calls are cache-only and run on the server thread. The caller supplies the baseline SNR. */
    public static double lossDb(Level level, Vec3 source, Vec3 receiver, int frequencyKhz, double baselineSnr) {
        TerrainSurvey survey = active;
        if (!(baselineSnr > -20) || survey == null || !(level instanceof ServerLevel serverLevel)
                || level.dimensionType().hasCeiling()
                || !serverLevel.getServer().isSameThread()) return 0;
        return survey.pathLoss(level.dimension().location().toString(), source, receiver, frequencyKhz);
    }

    private double pathLoss(String dimension, Vec3 source, Vec3 receiver, int frequencyKhz) {
        Dimension terrain = dimensions.get(dimension);
        if (terrain == null || terrain.tiles.isEmpty()) return 0;
        Vec3 start = quantize(source);
        Vec3 end = quantize(receiver);
        long revision = terrainRevision;
        if (pathRevision != revision) {
            pathLoss.clear();
            pathRevision = revision;
        }
        PathKey key = new PathKey(dimension, start, end, frequencyKhz);
        Double cached = pathLoss.get(key);
        if (cached != null) return cached;
        int cost = traceCost(start, end);
        if (cost > MAX_TRACE_CELLS || cost > traceBudget) return 0;
        traceBudget -= cost;
        double loss = trace(terrain, start, end, frequencyKhz, null);
        pathLoss.put(key, loss);
        if (pathLoss.size() > MAX_CACHED_PATHS) pathLoss.pollFirstEntry();
        return loss;
    }

    private static Vec3 quantize(Vec3 point) {
        return new Vec3(Math.floor(point.x / 4) * 4 + 2, Math.floor(point.y / 2) * 2 + 1,
                Math.floor(point.z / 4) * 4 + 2);
    }

    private static int traceCost(Vec3 start, Vec3 end) {
        return 2 + (int) ((Math.abs(end.x - start.x) + Math.abs(end.z - start.z)) / TerrainRegion.CELL_SIZE);
    }

    static Profile inspect(Dimension terrain, Vec3 source, Vec3 receiver, int frequencyKhz) {
        Vec3 start = quantize(source);
        Vec3 end = quantize(receiver);
        if (traceCost(start, end) > MAX_TRACE_CELLS) return null;
        List<ProfileCell> cells = new ArrayList<>();
        double loss = trace(terrain, start, end, frequencyKhz, cells);
        return new Profile(start, end, Math.hypot(end.x - start.x, end.z - start.z), terrain.lossEnabled,
                loss, cells);
    }

    static Dimension coverageTerrain(ServerLevel level) {
        TerrainSurvey survey = active;
        if (survey == null) return null;
        Dimension terrain = survey.dimensions.get(level.dimension().location().toString());
        if (terrain == null || !terrain.lossEnabled || terrain.tiles.values().stream().noneMatch(tile -> tile.hasTerrain))
            return null;
        return new Dimension(terrain.regions, terrain.cache, terrain.scanner, terrain.minY, terrain.bits,
                true, Map.copyOf(terrain.tiles));
    }

    static double coverageLoss(Dimension terrain, Vec3 source, Vec3 receiver, int frequencyKhz, double baselineSnr) {
        if (!(baselineSnr > -20)) return 0;
        Vec3 start = quantize(source);
        Vec3 end = quantize(receiver);
        return traceCost(start, end) <= MAX_TRACE_CELLS ? trace(terrain, start, end, frequencyKhz, null) : 0;
    }

    private static double trace(Dimension dimension, Vec3 start, Vec3 end, int frequencyKhz,
                                List<ProfileCell> profile) {
        double distance = Math.hypot(end.x - start.x, end.z - start.z);
        if (distance == 0 || (profile == null && distance <= ENDPOINT_CLEARANCE * 2)) return 0;
        double dx = end.x - start.x;
        double dz = end.z - start.z;
        int x = Mth.floor(start.x / 4);
        int z = Mth.floor(start.z / 4);
        int stepX = Double.compare(dx, 0);
        int stepZ = Double.compare(dz, 0);
        double strideX = 4 / Math.abs(dx);
        double strideZ = 4 / Math.abs(dz);
        double nextX = strideX / 2;
        double nextZ = strideZ / 2;
        double edge = ENDPOINT_CLEARANCE / distance;
        double enter = 0;
        var diffraction = new TerrainDiffraction();
        double wavelength = 299_792.458 / frequencyKhz;
        while (enter < (profile == null ? 1 - edge : 1)) {
            double exit = Math.min(1, Math.min(nextX, nextZ));
            double checkedStart = Math.max(enter, edge);
            double checkedEnd = Math.min(exit, 1 - edge);
            boolean checked = checkedEnd > checkedStart;
            if (exit > enter && (checked || profile != null)) {
                short height = dimension.height(x, z);
                boolean known = height != TerrainRegion.UNKNOWN;
                double t = (checkedStart + checkedEnd) / 2;
                double obstruction = checked && known ? height - Mth.lerp(t, start.y, end.y) : 0;
                if (obstruction > 0) {
                    double endpointDistance = Math.min(t, 1 - t) * distance;
                    double blend = Mth.clamp((endpointDistance - ENDPOINT_CLEARANCE) / ENDPOINT_BLEND, 0, 1);
                    double fresnelRadius = Math.sqrt(wavelength * distance * t * (1 - t));
                    double v = obstruction * Math.sqrt(2) / fresnelRadius * blend * blend * (3 - 2 * blend);
                    diffraction.add(v, fresnelRadius, (checkedEnd - checkedStart) * distance);
                } else {
                    diffraction.finishObstruction();
                }
                if (profile != null) {
                    profile.add(new ProfileCell(enter * distance, exit * distance,
                            known ? (int) height : null, checked, obstruction > 0));
                }
            }
            if (nextX <= exit) {
                nextX += strideX;
                x += stepX;
            }
            if (nextZ <= exit) {
                nextZ += strideZ;
                z += stepZ;
            }
            enter = exit;
        }
        return diffraction.lossDb();
    }

    private static final class TerrainDiffraction {
        private double peak;
        private double widthAtPeak;
        private double obscuredArea;
        private double strongest;

        void add(double obstruction, double fresnelRadius, double length) {
            obscuredArea += obstruction * length;
            if (obstruction > peak) {
                peak = obstruction;
                widthAtPeak = Math.max(32, 2 * fresnelRadius);
            }
        }

        void finishObstruction() {
            if (peak == 0) return;
            // A narrow spike in the coarse heightmap represents less blocked terrain than a broad ridge.
            double widthFraction = Math.min(1, obscuredArea / (peak * widthAtPeak));
            strongest = Math.max(strongest, peak * widthFraction * widthFraction * (3 - 2 * widthFraction));
            peak = 0;
            obscuredArea = 0;
        }

        double lossDb() {
            finishObstruction();
            if (strongest == 0) return 0;
            // Offset the diffraction curve so loss starts continuously at the sightline.
            double v = strongest - 0.78;
            return Math.max(0, 6.9 + 20 * Math.log10(Math.hypot(v, 1) + v));
        }
    }

    record Marker(String dimension, String kind, String name, double x, double y, double z) { }
    record Profile(Vec3 start, Vec3 end, double distance, boolean lossEnabled, double lossDb,
                   List<ProfileCell> cells) { }
    record ProfileCell(double from, double to, Integer height, boolean checked, boolean obstructed) { }
    private record PathKey(String dimension, Vec3 source, Vec3 receiver, int frequency) { }

    record Dimension(Path regions, Path cache, ChunkScanAccess scanner, int minY, int bits, boolean lossEnabled,
                     Map<Long, TerrainRegion> tiles) {
        Dimension(Path regions, Path cache, ChunkScanAccess scanner, int minY, int bits, boolean lossEnabled) {
            this(regions, cache, scanner, minY, bits, lossEnabled, new ConcurrentHashMap<>());
        }

        short height(int x, int z) {
            TerrainRegion tile = tiles.get(ChunkPos.asLong(x >> 7, z >> 7));
            return tile == null ? TerrainRegion.UNKNOWN : tile.heights[(z & 127) * 128 + (x & 127)];
        }
    }
}
