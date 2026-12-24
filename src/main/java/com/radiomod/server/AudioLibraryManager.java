package com.radiomod.server;

import com.radiomod.Radio;
import com.radiomod.Config;
import com.radiomod.menu.DabServerMenu;
import com.radiomod.menu.RecorderMenu;
import com.radiomod.menu.TransmitterMenu;
import com.radiomod.menu.DrmTransmitterMenu;
import com.radiomod.network.AudioLibraryActionPayload;
import com.radiomod.network.SyncAudioLibraryPayload;
import com.radiomod.network.SyncAudioImportPayload;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-owned file catalog. Every action checks the open menu and the file owner. */
public final class AudioLibraryManager {
    private static final int PAGE_SIZE = 8;
    private static final Map<UUID, ArrayDeque<Job>> PENDING = new HashMap<>();
    private static ThreadPoolExecutor mediaWorker;

    private static final class Job {
        volatile SyncAudioImportPayload progress = new SyncAudioImportPayload(true, -1, "Queued…");
        SyncAudioImportPayload lastSent;
        ServerPlayer lastViewer;

        void update(String status, int percentage) {
            progress = new SyncAudioImportPayload(true, percentage, status);
        }
    }

    public static void tick(ServerPlayer player) {
        var queue = PENDING.get(player.getUUID());
        Job job = queue == null ? null : queue.peekFirst();
        if (job != null && (job.lastViewer != player || !job.progress.equals(job.lastSent))) {
            var progress = job.progress;
            int waiting = queue.size() - 1;
            String status = waiting == 0 ? progress.status() : progress.status() + " · " + waiting + " queued";
            PacketDistributor.sendToPlayer(player, new SyncAudioImportPayload(true, progress.percentage(),
                    status.substring(0, Math.min(256, status.length()))));
            job.lastSent = progress;
            job.lastViewer = player;
        }
    }

    private AudioLibraryManager() {}

    public static void handle(ServerPlayer player, AudioLibraryActionPayload request) {
        if (player.containerMenu.containerId != request.containerId() || !validMenu(player) || !player.containerMenu.stillValid(player)) {
            return;
        }
        try {
            switch (request.action()) {
                case "list" -> sendPage(player, request.page());
                case "rename", "delete" -> {
                    if (!(player.containerMenu instanceof RecorderMenu)) {
                        return;
                    }
                    UUID id = UUID.fromString(request.id());
                    if (request.action().equals("rename")) {
                        ServerAudioProxy.renameUploadedAudio(player.getUUID(), id, request.name());
                    } else {
                        ServerAudioProxy.deleteUploadedAudio(player.getUUID(), id);
                    }
                    sendPage(player, request.page());
                }
                case "playlist", "youtube", "shuffle", "csv" -> {
                    if (player.containerMenu instanceof RecorderMenu) queueCreation(player, request);
                }
                case "select", "select_plus" -> {
                    UUID id = UUID.fromString(request.id());
                    if (!ServerAudioProxy.ownsUploadedAudio(player.getUUID(), id)) {
                        throw new IOException("Audio file was not found in your library");
                    }
                    // Playlists share their saved clock. Individual tracks can start per station.
                    String source = ServerAudioProxy.restartUploadedAudioClock(
                            "radio-file://" + player.getUUID() + "/" + id);
                    if (request.action().equals("select_plus")) {
                        if (player.containerMenu instanceof TransmitterMenu fm)
                            fm.setLibraryFmPlusSource(request.page(), source);
                    } else if (player.containerMenu instanceof TransmitterMenu fm) {
                        fm.setUploadedAudioSource(source);
                    } else if (player.containerMenu instanceof DrmTransmitterMenu drm) {
                        drm.setUploadedAudioSource(source);
                    } else if (player.containerMenu instanceof DabServerMenu dab
                            && dab.getMode() == DabServerMenu.MODE_STATION_DETAIL) {
                        dab.setUploadedAudioSource(source);
                    }
                }
                default -> { }
            }
        } catch (IOException | IllegalArgumentException ex) {
            Radio.LOGGER.warn("Audio library action {} failed for {}", request.action(), player.getUUID(), ex);
            String detail = ex.getMessage();
            player.displayClientMessage(Component.literal("Audio library: "
                    + (detail == null || detail.isBlank() ? ex.getClass().getSimpleName() : detail)), false);
        }
    }

    public static void sendPage(ServerPlayer player, int requestedPage) throws IOException {
        if (!validMenu(player)) {
            return;
        }
        List<ServerAudioProxy.StoredAudio> entries = ServerAudioProxy.listUploadedAudio(player.getUUID());
        int pageCount = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
        StringBuilder encoded = new StringBuilder();
        int end = Math.min(entries.size(), (page + 1) * PAGE_SIZE);
        for (int index = page * PAGE_SIZE; index < end; index++) {
            ServerAudioProxy.StoredAudio entry = entries.get(index);
            var info = AudioLibraryMedia.libraryInfo(player.getUUID(), entry.id());
            String kind = info.kind() == null || info.kind().isBlank() ? "Song" : info.kind();
            if (info.shuffleEachPass()) kind = "Shuffle";
            int songs = ("Playlist".equals(kind) || "Shuffle".equals(kind)) ? info.tracks().size() : 1;
            encoded.append(entry.id()).append('|').append(entry.bytes()).append('|')
                    .append(Base64.getUrlEncoder().withoutPadding()
                            .encodeToString(entry.name().getBytes(StandardCharsets.UTF_8)))
                    .append('|').append(kind).append('|').append(songs)
                    .append('\n');
        }
        PacketDistributor.sendToPlayer(player,
                new SyncAudioLibraryPayload(player.containerMenu.containerId, page, pageCount,
                        encoded.toString(), entries.stream().mapToLong(ServerAudioProxy.StoredAudio::bytes).sum(),
                        Config.getMaxAudioStorageBytes()));
    }

    private static void queueCreation(ServerPlayer player, AudioLibraryActionPayload request) throws IOException {
        if (!ServerAudioProxy.canPlayUploadedAudio()) throw new IOException("FFmpeg and the audio proxy are required");
        boolean playlist = request.action().equals("playlist");
        boolean shuffle = request.action().equals("shuffle");
        boolean csv = request.action().equals("csv");
        if (csv && (request.id().getBytes(StandardCharsets.UTF_8).length > AudioLibraryActionPayload.MAX_CSV_BYTES
                || request.name().length() > 80)) throw new IOException("CSV import is too large");
        var imports = new java.util.ArrayList<String>();
        if (!playlist && !shuffle && !csv) {
            String[] links = request.name().strip().split("\\s+");
            if (links.length > 8) throw new IOException("Queue up to eight links at a time");
            imports.addAll(List.of(links));
        }
        UUID shuffleId = shuffle ? UUID.fromString(request.id()) : null;
        List<UUID> tracks = playlist && !request.id().isBlank()
                ? Arrays.stream(request.id().split(",")).map(UUID::fromString).toList() : List.of();
        String name = request.name().strip();
        if (playlist && (tracks.isEmpty() || tracks.size() > AudioLibraryMedia.MAX_TRACKS
                || name.isBlank() || name.length() > 80)) throw new IOException("Enter a name and add up to " + AudioLibraryMedia.MAX_TRACKS + " songs");
        UUID owner = player.getUUID();
        Job job = new Job();
        var queue = PENDING.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
        queue.addLast(job);
        var server = player.getServer();
        try {
            worker().execute(() -> {
                String result = shuffle ? "Shuffled copy saved" : "Playlist saved";
                boolean success = false;
                try {
                    if (playlist) {
                        job.update("Encoding playlist…", -1);
                        AudioLibraryMedia.createPlaylist(owner, name, tracks);
                    } else if (shuffle) {
                        job.update("Shuffling playlist…", -1);
                        AudioLibraryMedia.shufflePlaylist(owner, shuffleId);
                    } else if (csv) {
                        int skipped = AudioLibraryMedia.importCsv(owner, name, request.id(), job::update);
                        result = playlistStatus(skipped);
                    } else {
                        result = importBatch(owner, imports, job);
                    }
                    success = true;
                } catch (IOException | RuntimeException failure) {
                    Radio.LOGGER.warn("Could not create library audio for {}", owner, failure);
                    String message = failure.getMessage();
                    result = message == null ? "Audio processing failed" : message;
                }
                String status = result;
                boolean finished = success;
                server.execute(() -> {
                    if (PENDING.get(owner) != queue || !queue.remove(job)) return;
                    if (queue.isEmpty()) PENDING.remove(owner);
                    ServerPlayer viewer = server.getPlayerList().getPlayer(owner);
                    if (viewer == null) return;
                    if (queue.isEmpty()) {
                        PacketDistributor.sendToPlayer(viewer, new SyncAudioImportPayload(false, finished ? 100 : -1,
                                status.substring(0, Math.min(256, status.length()))));
                    } else tick(viewer);
                    viewer.displayClientMessage(Component.literal("Audio library: " + status), false);
                    if (!(viewer.containerMenu instanceof RecorderMenu)) return;
                    try {
                        sendPage(viewer, 0);
                    } catch (IOException failure) {
                        Radio.LOGGER.warn("Could not refresh audio library for {}", owner, failure);
                    }
                });
            });
        } catch (RejectedExecutionException full) {
            queue.removeLastOccurrence(job);
            if (queue.isEmpty()) PENDING.remove(owner);
            throw new IOException("The audio import queue is full");
        }
        if (queue.size() > 1) {
            queue.getFirst().lastSent = null;
            player.displayClientMessage(Component.literal("Audio library: Added to queue (" + (queue.size() - 1) + " waiting)"), false);
        }
        tick(player);
    }

    private static String playlistStatus(int skipped) {
        return skipped == 0 ? "Playlist saved" : "Playlist saved · " + skipped + " unavailable song(s) skipped";
    }

    private static String importBatch(UUID owner, List<String> imports, Job job) throws IOException {
        int completed = 0;
        int skipped = 0;
        String firstFailure = "";
        boolean savedPlaylist = false;
        for (int i = 0; i < imports.size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Audio import stopped");
            int index = i;
            String prefix = imports.size() == 1 ? "" : (index + 1) + "/" + imports.size() + " · ";
            try {
                var request = YouTubeAudioImport.parse(imports.get(i));
                skipped += AudioLibraryMedia.importYouTube(owner, request, (status, percentage) ->
                        job.update(prefix + status, percentage < 0 ? -1 : (index * 100 + percentage) / imports.size()));
                completed++;
                savedPlaylist = request.playlist();
            } catch (IOException | RuntimeException failure) {
                if (imports.size() == 1) throw failure;
                Radio.LOGGER.warn("Audio import {} of {} failed for {}", i + 1, imports.size(), owner, failure);
                if (firstFailure.isBlank()) firstFailure = java.util.Objects.toString(failure.getMessage(), "Audio processing failed");
            }
        }
        if (completed == 0) throw new IOException(firstFailure);
        if (imports.size() == 1) return savedPlaylist ? playlistStatus(skipped) : "YouTube audio saved";
        String status = completed == imports.size() ? "Saved all " + completed + " imports"
                : "Saved " + completed + "/" + imports.size() + " imports";
        if (skipped > 0) status += " · " + skipped + " unavailable song(s) skipped";
        return firstFailure.isBlank() ? status : status + ". " + firstFailure;
    }

    private static ThreadPoolExecutor worker() {
        if (mediaWorker == null) {
            mediaWorker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(8), task -> {
                        Thread thread = new Thread(task, "radio-library-media");
                        thread.setDaemon(true);
                        return thread;
                    });
        }
        return mediaWorker;
    }

    private static CompletableFuture<String> dependencyCheck;

    public static synchronized CompletableFuture<String> recheckDependencies() {
        if (dependencyCheck != null && !dependencyCheck.isDone()) return dependencyCheck;
        dependencyCheck = CompletableFuture.supplyAsync(() -> {
            var problems = new java.util.ArrayList<String>();
            if (!ServerAudioProxy.recheckFfmpeg()) {
                problems.add("Missing FFmpeg. Install it manually on the host for audio playback and processing");
            }
            try {
                YouTubeAudioImport.command();
            } catch (IOException | RuntimeException failure) {
                problems.add(java.util.Objects.toString(failure.getMessage(), "Could not check yt-dlp and QuickJS"));
            }
            if (problems.isEmpty()) return "FFmpeg, yt-dlp and QuickJS are available.";
            String message = String.join(". ", problems) + ".";
            Radio.LOGGER.warn("Radio+ dependencies: {}", message);
            return message;
        });
        return dependencyCheck;
    }

    public static void logMissingImportTools() {
        CompletableFuture.runAsync(() -> {
            try {
                YouTubeAudioImport.command();
            } catch (IOException | RuntimeException failure) {
                Radio.LOGGER.warn("Radio+ optional import tools: {}", failure.getMessage());
            }
        });
    }

    public static void stop() {
        if (mediaWorker != null) {
            mediaWorker.shutdownNow();
            mediaWorker = null;
        }
        PENDING.clear();
    }

    private static boolean validMenu(ServerPlayer player) {
        return player.containerMenu instanceof RecorderMenu
                || player.containerMenu instanceof TransmitterMenu
                || player.containerMenu instanceof DrmTransmitterMenu
                || player.containerMenu instanceof DabServerMenu dab
                    && dab.getMode() == DabServerMenu.MODE_STATION_DETAIL;
    }
}
