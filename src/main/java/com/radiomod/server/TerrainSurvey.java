package com.radiomod.server;

import com.radiomod.Config;
import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.blockentity.DrmTransmitterBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.ChunkScanAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

public final class TerrainSurvey {
    private static final Pattern REGION_NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int MAX_TRACE_CELLS = 4096;
    private static final int TRACE_CELLS_PER_TICK = 8192;
    private static final int MAX_CACHED_PATHS = 8192;
    private static final int MAX_DEFERRED_PATHS = 128;
    private static final int PATH_REUSE_BLOCKS = 32;
    private static final int PATH_REUSE_HEIGHT = 8;
    private static final double ENDPOINT_CLEARANCE = 12.0;
    private static final double ENDPOINT_BLEND = 64.0;
    private static final int LOCAL_RADIUS = 12;
    private static final int LOCAL_CHUNKS_PER_TICK = 4;
    private static final long LOCAL_DISK_READ_DELAY_MS = 15;
    private static final List<ChunkPos> LOCAL_OFFSETS = localOffsets();
    private static volatile TerrainSurvey active;

    final Map<String, Dimension> dimensions = new ConcurrentHashMap<>();
    private final LinkedHashMap<PathKey, TraceResult> pathLoss = new LinkedHashMap<>(256, 0.75f, true);
    private final LinkedHashMap<PathKey, PathSample> nearbyLoss = new LinkedHashMap<>(256, 0.75f, true);
    private final Map<PathKey, CompletableFuture<TraceResult>> deferredPaths = new LinkedHashMap<>();
    private final ThreadPoolExecutor pathWorker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_DEFERRED_PATHS), task -> {
                Thread thread = new Thread(task, "radio-terrain-paths");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
    private final Thread worker;
    private final TerrainPreview preview;
    private final boolean dedicated;
    private volatile List<Marker> markers = List.of();
    private volatile List<ListeningPath> listeningPaths = List.of();
    private final Map<UUID, ListeningPath> playback = new HashMap<>();
    private volatile boolean paused = true;
    private volatile boolean running = true;
    private final AtomicLong terrainRevision = new AtomicLong();
    private int traceBudget;
    private int ticks;
    private int localCursor;
    private ChunkPos localCenter;
    private ServerLevel localLevel;

    private TerrainSurvey(MinecraftServer server) {
        dedicated = server.isDedicatedServer();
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
        if (Config.TERRAIN_SURVEY.get()) active = new TerrainSurvey(server);
    }

    public static void stop() {
        TerrainSurvey survey = active;
        active = null;
        if (survey == null) return;
        survey.running = false;
        survey.worker.interrupt();
        survey.pathWorker.shutdownNow();
        if (survey.preview != null) survey.preview.close();
    }

    public static void tick(MinecraftServer server) {
        TerrainSurvey survey = active;
        if (survey == null) return;
        survey.paused = survey.dedicated && server.getPlayerCount() != 0;
        if (!survey.dedicated && !server.getPlayerList().getPlayers().isEmpty()) {
            survey.sampleLocalTerrain(server.getPlayerList().getPlayers().getFirst());
        }
        survey.traceBudget = TRACE_CELLS_PER_TICK;
        survey.collectPaths();
        if (survey.preview != null && ++survey.ticks % 20 == 1) survey.updateMarkers(server);
    }

    private static List<ChunkPos> localOffsets() {
        List<ChunkPos> offsets = new ArrayList<>();
        for (int z = -LOCAL_RADIUS; z <= LOCAL_RADIUS; z++) {
            for (int x = -LOCAL_RADIUS; x <= LOCAL_RADIUS; x++) offsets.add(new ChunkPos(x, z));
        }
        offsets.sort(java.util.Comparator.comparingInt(pos -> pos.x * pos.x + pos.z * pos.z));
        return List.copyOf(offsets);
    }

    private void sampleLocalTerrain(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        ChunkPos center = player.chunkPosition();
        if (localLevel != level || localCenter == null || center.getChessboardDistance(localCenter) > 2) {
            localLevel = level;
            localCenter = center;
            localCursor = 0;
        }
        var dimension = dimensions.get(level.dimension().location().toString());
        if (dimension == null) return;
        for (int i = 0; i < LOCAL_CHUNKS_PER_TICK; i++) {
            ChunkPos offset = LOCAL_OFFSETS.get(localCursor);
            localCursor = (localCursor + 1) % LOCAL_OFFSETS.size();
            int x = localCenter.x + offset.x, z = localCenter.z + offset.z;
            var chunk = level.getChunkSource().getChunkNow(x, z);
            if (chunk == null) continue;
            short[] cells = new short[16];
            java.util.Arrays.fill(cells, TerrainRegion.UNKNOWN);
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    int index = (dz / 4) * 4 + dx / 4;
                    cells[index] = (short) Math.max(cells[index],
                            chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, dx, dz) + 1);
                }
            }
            long key = ChunkPos.asLong(x >> 5, z >> 5);
            TerrainRegion previous = dimension.liveTiles.get(key);
            int localX = (x & 31) * 4, localZ = (z & 31) * 4;
            if (previous != null && previous.matches(localX, localZ, cells)) continue;
            TerrainRegion tile = new TerrainRegion(x >> 5, z >> 5, System.nanoTime(), 0);
            if (previous != null) System.arraycopy(previous.heights, 0, tile.heights, 0, tile.heights.length);
            for (int row = 0; row < 4; row++)
                System.arraycopy(cells, row * 4, tile.heights, (localZ + row) * TerrainRegion.GRID_SIZE + localX, 4);
            tile.hasTerrain = true;
            dimension.liveTiles.put(key, tile);
            if (dimension.liveTiles.size() > 128) {
                dimension.liveTiles.keySet().stream().filter(other -> other != key)
                        .min(java.util.Comparator.comparingLong(other -> dimension.liveTiles.get(other).modified))
                        .ifPresent(dimension.liveTiles::remove);
            }
            terrainRevision.incrementAndGet();
        }
    }

    private void updateMarkers(MinecraftServer server) {
        List<Marker> result = new ArrayList<>();
        List<ListeningPath> paths = new ArrayList<>();
        playback.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        for (ServerLevel level : server.getAllLevels()) {
            String dimension = level.dimension().location().toString();
            for (ServerPlayer player : level.players()) {
                result.add(new Marker(dimension, "Player", player.getGameProfile().getName(),
                        player.getX(), player.getY(), player.getZ()));
                ListeningPath path = playback.get(player.getUUID());
                if (path != null && path.dimension.equals(dimension)) paths.add(path);
            }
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
        listeningPaths = List.copyOf(paths);
    }

    List<Marker> markers() { return markers; }

    List<ListeningPath> listeningPaths() { return listeningPaths; }

    public static void clearPlayback(ServerPlayer player) {
        TerrainSurvey survey = active;
        if (survey != null && survey.preview != null) survey.playback.remove(player.getUUID());
    }

    /** Records the source already selected by playback on the server thread. */
    public static void recordPlayback(ServerPlayer player, BlockEntity transmitter, Vec3 receiver, String label) {
        TerrainSurvey survey = active;
        if (survey == null || survey.preview == null || transmitter == null) return;
        Vec3 source;
        int frequencyKhz;
        switch (transmitter) {
            case TransmitterBlockEntity fm -> {
                source = fm.getLevel() == null || !fm.hasAntennaConnected() ? FmReception.position(fm)
                        : MovingRadioPositions.world(fm.getLevel(), fm.getAntennaPos());
                frequencyKhz = fm.getFrequencyKhz();
            }
            case DabTransmitterBlockEntity dab -> {
                source = MovingRadioPositions.world(dab.getLevel(),
                        dab.hasAntennaConnected() ? dab.getAntennaPos() : dab.getBlockPos());
                frequencyKhz = dab.getFrequencyKhz();
            }
            case DrmTransmitterBlockEntity drm -> {
                source = MovingRadioPositions.world(drm.getLevel(),
                        drm.hasAntennaConnected() ? drm.getAntennaPos() : drm.getBlockPos());
                frequencyKhz = drm.getFrequencyKhz();
            }
            default -> { return; }
        }
        survey.playback.put(player.getUUID(), new ListeningPath(player.getGameProfile().getName(), player.level().dimension().location().toString(),
                label, frequencyKhz, source, receiver));
    }

    boolean paused() { return paused; }

    private void awaitIdle() throws InterruptedException {
        while (paused) Thread.sleep(100);
        if (!running) throw new InterruptedException();
    }

    private void scan() {
        try {
            for (Dimension dimension : dimensions.values()) restoreCachedTerrain(dimension);
            while (running) {
                for (Dimension dimension : dimensions.values()) scanDimension(dimension);
                Thread.sleep(60_000);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private void restoreCachedTerrain(Dimension dimension) throws InterruptedException {
        if (!Files.isDirectory(dimension.cache)) return;
        try (var files = Files.newDirectoryStream(dimension.cache, "r.*.bin")) {
            for (Path cache : files) {
                if (!running || Thread.currentThread().isInterrupted()) throw new InterruptedException();
                String name = cache.getFileName().toString();
                String region = name.substring(0, name.length() - 4) + ".mca";
                var matcher = REGION_NAME.matcher(region);
                if (!matcher.matches() || !Files.isRegularFile(dimension.regions.resolve(region))) continue;
                try {
                    int x = Integer.parseInt(matcher.group(1)), z = Integer.parseInt(matcher.group(2));
                    var tile = TerrainRegion.read(cache, x, z, dimension.minY, dimension.bits);
                    if (tile != null && tile.hasTerrain) publish(dimension, ChunkPos.asLong(x, z), tile);
                } catch (IOException | NumberFormatException failure) {
                    Radio.LOGGER.debug("Could not restore radio terrain cache {}", cache, failure);
                }
            }
        } catch (IOException failure) {
            Radio.LOGGER.warn("Could not list radio terrain cache {}", dimension.cache, failure);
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
            if (dimension.tiles.keySet().removeIf(key -> !seen.contains(key))) terrainRevision.incrementAndGet();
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
            if (current != null && current.hasTerrain) publish(dimension, key, current);
        }
        if (current != null && current.hasTerrain && current.modified == modified && current.size == size) return;

        TerrainRegion tile = new TerrainRegion(x, z, modified, size);
        int[] occupiedSlots = TerrainRegion.occupiedSlots(file);
        for (int slot : occupiedSlots) {
            awaitIdle();
            ChunkPos pos = new ChunkPos(x * 32 + (slot & 31), z * 32 + (slot >>> 5));
            var visitor = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"),
                    new FieldSelector("Heightmaps", LongArrayTag.TYPE, "MOTION_BLOCKING_NO_LEAVES"));
            // Let storage set the pace while the server is empty, with one request in flight.
            dimension.scanner.scanChunk(pos, visitor).get();
            awaitIdle();
            if (visitor.getResult() instanceof CompoundTag tag)
                tile.addChunk(slot, tag, dimension.minY, dimension.bits);
            if (!dedicated) Thread.sleep(LOCAL_DISK_READ_DELAY_MS);
        }
        awaitIdle();
        var after = Files.readAttributes(file, BasicFileAttributes.class);
        if (!attrs.lastModifiedTime().equals(after.lastModifiedTime()) || size != after.size()) {
            if (!dedicated && (current == null || !current.hasTerrain) && tile.hasTerrain) {
                // Display the snapshot while saves are ongoing. The next pass rechecks the region.
                publish(dimension, key, new TerrainRegion(tile, -1, -1));
            }
            return;
        }
        if (current != null) tile.fillMissingChunks(current, occupiedSlots);
        publish(dimension, key, tile);
        tile.write(cache, dimension.minY, dimension.bits);
    }

    private void publish(Dimension dimension, long key, TerrainRegion tile) {
        dimension.tiles.put(key, tile);
        terrainRevision.incrementAndGet();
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
        if (terrain == null || terrain.tiles.isEmpty() && terrain.liveTiles.isEmpty()) return 0;
        Vec3 start = quantize(source);
        Vec3 end = quantize(receiver);
        long revision = terrainRevision.get();
        PathKey key = new PathKey(dimension, start, end, frequencyKhz);
        TraceResult cached = pathLoss.get(key);
        if (cached != null && cached.revision == revision) return cached.loss;
        int cost = Math.min(MAX_TRACE_CELLS, traceCost(start, end));
        if (cost > traceBudget) {
            if (deferredPaths.size() < MAX_DEFERRED_PATHS) {
                deferredPaths.computeIfAbsent(key, path -> CompletableFuture.supplyAsync(() -> {
                    long sampleRevision = terrainRevision.get();
                    return new TraceResult(trace(terrain, start, end, frequencyKhz, null), sampleRevision);
                }, pathWorker));
            }
            return cached == null ? nearbyPathLoss(key) : cached.loss;
        }
        traceBudget -= cost;
        double loss = trace(terrain, start, end, frequencyKhz, null);
        rememberPath(key, new TraceResult(loss, revision));
        return loss;
    }

    private void collectPaths() {
        for (var iterator = deferredPaths.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            var future = entry.getValue();
            if (!future.isDone()) continue;
            if (!future.isCompletedExceptionally()) rememberPath(entry.getKey(), future.join());
            iterator.remove();
        }
    }

    private void rememberPath(PathKey key, TraceResult result) {
        TraceResult previous = pathLoss.get(key);
        if (previous != null && previous.revision > result.revision) return;
        pathLoss.put(key, result);
        if (pathLoss.size() > MAX_CACHED_PATHS) pathLoss.pollFirstEntry();
        nearbyLoss.put(key.withReceiver(receiverBucket(key.receiver)), new PathSample(key.receiver, result.loss));
        if (nearbyLoss.size() > MAX_CACHED_PATHS) nearbyLoss.pollFirstEntry();
    }

    private double nearbyPathLoss(PathKey key) {
        Vec3 center = receiverBucket(key.receiver);
        double nearest = PATH_REUSE_BLOCKS * PATH_REUSE_BLOCKS;
        double loss = 0;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    PathSample sample = nearbyLoss.get(key.withReceiver(center.add(
                            x * PATH_REUSE_BLOCKS, y * PATH_REUSE_HEIGHT, z * PATH_REUSE_BLOCKS)));
                    if (sample == null || Math.abs(sample.receiver.y - key.receiver.y) > PATH_REUSE_HEIGHT) continue;
                    double distance = key.receiver.distanceToSqr(sample.receiver);
                    if (distance > nearest) continue;
                    nearest = distance;
                    loss = sample.loss;
                }
            }
        }
        return loss;
    }

    private static Vec3 receiverBucket(Vec3 point) {
        return new Vec3(Math.floor(point.x / PATH_REUSE_BLOCKS) * PATH_REUSE_BLOCKS,
                Math.floor(point.y / PATH_REUSE_HEIGHT) * PATH_REUSE_HEIGHT,
                Math.floor(point.z / PATH_REUSE_BLOCKS) * PATH_REUSE_BLOCKS);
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
        List<ProfileCell> cells = new ArrayList<>();
        double loss = trace(terrain, start, end, frequencyKhz, cells);
        return new Profile(start, end, Math.hypot(end.x - start.x, end.z - start.z), terrain.lossEnabled,
                loss, cells);
    }

    static Dimension coverageTerrain(ServerLevel level) {
        TerrainSurvey survey = active;
        if (survey == null) return null;
        Dimension terrain = survey.dimensions.get(level.dimension().location().toString());
        if (terrain == null || !terrain.lossEnabled || terrain.liveTiles.isEmpty()
                && terrain.tiles.values().stream().noneMatch(tile -> tile.hasTerrain))
            return null;
        return new Dimension(terrain.regions, terrain.cache, terrain.scanner, terrain.minY, terrain.bits,
                true, Map.copyOf(terrain.tiles), Map.copyOf(terrain.liveTiles));
    }

    static short[] mapHeights(ServerLevel level, int x, int z, int horizontalSpan, int verticalSpan,
                              int columns, int rows) {
        TerrainSurvey survey = active;
        Dimension terrain = survey == null ? null : survey.dimensions.get(level.dimension().location().toString());
        short[] heights = new short[columns * rows];
        for (int row = 0; row < rows; row++) {
            int worldZ = z + (int) ((row + 0.5) * verticalSpan / rows);
            for (int column = 0; column < columns; column++) {
                int worldX = x + (int) ((column + 0.5) * horizontalSpan / columns);
                heights[row * columns + column] = terrain == null ? TerrainRegion.UNKNOWN
                        : terrain.height(Math.floorDiv(worldX, TerrainRegion.CELL_SIZE),
                                Math.floorDiv(worldZ, TerrainRegion.CELL_SIZE));
            }
        }
        return heights;
    }

    static double coverageLoss(Dimension terrain, Vec3 source, Vec3 receiver, int frequencyKhz, double baselineSnr) {
        if (!(baselineSnr > -20)) return 0;
        Vec3 start = quantize(source);
        Vec3 end = quantize(receiver);
        return trace(terrain, start, end, frequencyKhz, null);
    }

    private static double trace(Dimension dimension, Vec3 start, Vec3 end, int frequencyKhz,
                                List<ProfileCell> profile) {
        double distance = Math.hypot(end.x - start.x, end.z - start.z);
        if (distance == 0 || (profile == null && distance <= ENDPOINT_CLEARANCE * 2)) return 0;
        double dx = end.x - start.x;
        double dz = end.z - start.z;
        double edge = ENDPOINT_CLEARANCE / distance;
        var diffraction = new TerrainDiffraction();
        double wavelength = 299_792.458 / frequencyKhz;
        if (traceCost(start, end) > MAX_TRACE_CELLS) {
            for (int i = 0; i < MAX_TRACE_CELLS; i++) {
                double enter = i / (double) MAX_TRACE_CELLS;
                double exit = (i + 1.0) / MAX_TRACE_CELLS;
                double t = (enter + exit) / 2;
                short height = dimension.height(Mth.floor((start.x + dx * t) / 4),
                        Mth.floor((start.z + dz * t) / 4));
                sampleObstruction(diffraction, profile, height, start.y, end.y, distance, wavelength, edge, enter, exit);
            }
            return diffraction.lossDb();
        }
        int x = Mth.floor(start.x / 4);
        int z = Mth.floor(start.z / 4);
        int stepX = Double.compare(dx, 0);
        int stepZ = Double.compare(dz, 0);
        double strideX = 4 / Math.abs(dx);
        double strideZ = 4 / Math.abs(dz);
        double nextX = strideX / 2;
        double nextZ = strideZ / 2;
        double enter = 0;
        while (enter < (profile == null ? 1 - edge : 1)) {
            double exit = Math.min(1, Math.min(nextX, nextZ));
            if (exit > enter && (Math.min(exit, 1 - edge) > Math.max(enter, edge) || profile != null)) {
                short height = dimension.height(x, z);
                sampleObstruction(diffraction, profile, height, start.y, end.y, distance, wavelength, edge, enter, exit);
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

    private static void sampleObstruction(TerrainDiffraction diffraction, List<ProfileCell> profile, short height,
                                          double startY, double endY, double distance, double wavelength,
                                          double edge, double enter, double exit) {
        double from = Math.max(enter, edge), to = Math.min(exit, 1 - edge);
        boolean checked = to > from;
        boolean known = height != TerrainRegion.UNKNOWN;
        double t = (from + to) / 2;
        double obstruction = checked && known ? height - Mth.lerp(t, startY, endY) : 0;
        if (obstruction > 0) {
            double endpointDistance = Math.min(t, 1 - t) * distance;
            double blend = Math.clamp((endpointDistance - ENDPOINT_CLEARANCE) / ENDPOINT_BLEND, 0, 1);
            double fresnelRadius = Math.sqrt(wavelength * distance * t * (1 - t));
            double v = obstruction * Math.sqrt(2) / fresnelRadius * blend * blend * (3 - 2 * blend);
            diffraction.add(v, fresnelRadius, (to - from) * distance);
        } else {
            diffraction.finishObstruction();
        }
        if (profile != null) profile.add(new ProfileCell(enter * distance, exit * distance,
                known ? (int) height : null, checked, obstruction > 0));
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

    record ListeningPath(String name, String dimension, String label, int frequencyKhz,
                         Vec3 source, Vec3 receiver) { }
    record Marker(String dimension, String kind, String name, double x, double y, double z) { }
    record Profile(Vec3 start, Vec3 end, double distance, boolean lossEnabled, double lossDb,
                   List<ProfileCell> cells) { }
    record ProfileCell(double from, double to, Integer height, boolean checked, boolean obstructed) { }
    private record PathKey(String dimension, Vec3 source, Vec3 receiver, int frequency) {
        PathKey withReceiver(Vec3 position) {
            return new PathKey(dimension, source, position, frequency);
        }
    }
    private record PathSample(Vec3 receiver, double loss) { }
    private record TraceResult(double loss, long revision) { }

    record Dimension(Path regions, Path cache, ChunkScanAccess scanner, int minY, int bits, boolean lossEnabled,
                     Map<Long, TerrainRegion> tiles, Map<Long, TerrainRegion> liveTiles) {
        Dimension(Path regions, Path cache, ChunkScanAccess scanner, int minY, int bits, boolean lossEnabled) {
            this(regions, cache, scanner, minY, bits, lossEnabled, new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
        }

        short height(int x, int z) {
            long key = ChunkPos.asLong(x >> 7, z >> 7);
            int cell = (z & 127) * 128 + (x & 127);
            TerrainRegion live = liveTiles.get(key);
            if (live != null && live.heights[cell] != TerrainRegion.UNKNOWN) return live.heights[cell];
            TerrainRegion saved = tiles.get(key);
            return saved == null ? TerrainRegion.UNKNOWN : saved.heights[cell];
        }
    }
}
