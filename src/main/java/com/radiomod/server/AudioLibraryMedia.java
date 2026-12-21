package com.radiomod.server;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class AudioLibraryMedia {
    public static final int MAX_TRACKS = com.radiomod.network.AudioLibraryActionPayload.MAX_PLAYLIST_TRACKS;
    private static final int OPUS_KBPS = 128;
    private static final Gson JSON = new Gson();
    private static final ConcurrentHashMap<Path, Info> METADATA = new ConcurrentHashMap<>();
    private static final Info EMPTY = new Info("", List.of(), 0);
    public record Artwork(String artist, String title, String url) { }
    record Track(String text, double seconds, Artwork artwork) {
        Track(String text, double seconds) { this(text, seconds, null); }
        Track withDuration(double duration) { return new Track(text, duration, artwork); }
    }
    record Info(String kind, List<Track> tracks, double loopSeconds, boolean shuffleEachPass) {
        Info(String kind, List<Track> tracks, double loopSeconds) { this(kind, tracks, loopSeconds, false); }
    }

    record Playback(double seekSeconds, double remainingSeconds, double nextElapsed, Track track) { }

    private AudioLibraryMedia() { }

    static Info song(String title) { return new Info("Song", List.of(new Track(title, 0)), 0); }

    private static Path metadataPath(Path audio) { return audio.resolveSibling(audio.getFileName() + ".json"); }

    private static Info read(Path audio) {
        return METADATA.computeIfAbsent(audio, file -> {
            Path metadata = metadataPath(file);
            if (!Files.isRegularFile(metadata)) {
                String filename = file.getFileName().toString();
                try {
                    String title = ServerAudioProxy.readAudioNames(file.getParent()).getProperty(
                            filename.substring(0, filename.length() - 6), "");
                    return song(title);
                } catch (IOException ignored) {
                    return EMPTY;
                }
            }
            try (var reader = Files.newBufferedReader(metadata)) {
                Info info = JSON.fromJson(reader, Info.class);
                return info == null || info.tracks() == null ? EMPTY : info;
            } catch (IOException | RuntimeException ignored) {
                return EMPTY;
            }
        });
    }

    static void store(Path audio, Info info) throws IOException {
        Path staging = Files.createTempFile(audio.getParent(), "media-", ".tmp");
        try {
            Files.writeString(staging, JSON.toJson(info));
            Files.move(staging, metadataPath(audio), StandardCopyOption.REPLACE_EXISTING);
            METADATA.put(audio, info);
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    static void delete(Path audio) throws IOException {
        METADATA.remove(audio);
        Files.deleteIfExists(metadataPath(audio));
    }

    static void invalidate(Path audio) { METADATA.remove(audio); }

    static void clear() { METADATA.clear(); }

    public static boolean isPlaylist(String source) {
        Path audio = ServerAudioProxy.resolveUploadedAudio(source);
        return audio != null && isPlaylist(audio);
    }

    static boolean isPlaylist(Path audio) { return "Playlist".equals(read(audio).kind()); }

    static Info libraryInfo(UUID owner, UUID id) {
        Path audio = ServerAudioProxy.resolveUploadedAudio(source(owner, id));
        return audio == null ? EMPTY : read(audio);
    }

    public static boolean isLibrarySource(String url) { return url != null && url.startsWith("radio-file://"); }

    public static String nowPlaying(String source) {
        Track track = currentTrack(source);
        if (track == null) return "";
        Artwork imported = track.artwork();
        if (imported == null || !isPlaylist(source)) return track.text();
        return com.radiomod.signal.DabArtworkAssets.playlistText(imported, track.text());
    }

    public static Artwork nowPlayingArtwork(String source) {
        Track track = currentTrack(source);
        return track == null ? null : track.artwork();
    }

    private static Track currentTrack(String source) {
        if (!isLibrarySource(source)) return null;
        Path file = ServerAudioProxy.resolveUploadedAudio(source);
        if (file == null) return null;
        Info info = read(file);
        List<Track> tracks = info.tracks();
        if (!tracks.isEmpty() && !"Playlist".equals(info.kind())) return tracks.getFirst();
        try {
            if (!tracks.isEmpty() && info.loopSeconds() > 0) {
                double elapsed = ServerAudioProxy.elapsedSeconds(source, file);
                if (info.shuffleEachPass()) return shuffledPlayback(file, elapsed).track();
                double position = elapsed % info.loopSeconds();
                for (Track track : tracks) {
                    if (position < track.seconds()) return track;
                    position -= track.seconds();
                }
                return tracks.getLast();
            }
        } catch (IOException ignored) { }
        return null;
    }

    private static String source(UUID owner, UUID id) { return "radio-file://" + owner + "/" + id; }

    static void createPlaylist(UUID owner, String name, List<UUID> ids) throws IOException {
        if (name.isBlank() || ids.isEmpty() || ids.size() > MAX_TRACKS)
            throw new IOException("Enter a name and add up to " + MAX_TRACKS + " songs");
        Path ownerDirectory = ServerAudioProxy.ownerDirectory(owner);
        if (ownerDirectory == null) throw new IOException("Audio proxy is unavailable");
        var segments = new ArrayList<Segment>();
        var tracks = new ArrayList<Track>();
        var names = ServerAudioProxy.readAudioNames(ownerDirectory);
        double total = 0;
        for (UUID id : ids) {
            Path file = ServerAudioProxy.resolveUploadedAudio(source(owner, id));
            if (file == null) throw new IOException("An entry is missing from your library");
            Info info = read(file);
            boolean playlist = "Playlist".equals(info.kind());
            double duration = ServerAudioProxy.uploadedDuration(file);
            String fallback = names.getProperty(id.toString(), id.toString());
            if (playlist) tracks.addAll(playlistTracks(info, duration));
            else {
                Track track = info.tracks().isEmpty() ? null : info.tracks().getFirst();
                tracks.add(track == null || track.text().isBlank()
                        ? new Track(fallback, duration) : track.withDuration(duration));
            }
            if (tracks.size() > MAX_TRACKS) throw new IOException("A playlist can contain up to " + MAX_TRACKS + " songs");
            segments.add(new Segment(file, 0, duration));
            total += duration;
        }
        savePlaylist(owner, name, segments, tracks, total);
    }

    private static List<Track> playlistTracks(Info info, double duration) throws IOException {
        var tracks = new ArrayList<>(info.tracks());
        if (tracks.isEmpty() || tracks.size() > MAX_TRACKS)
            throw new IOException("Playlist has no valid saved track list");
        double last = duration;
        for (int i = 0; i < tracks.size() - 1; i++) {
            double length = tracks.get(i).seconds();
            if (!(length > 0) || !Double.isFinite(length)) throw new IOException("Invalid playlist track timing");
            last -= length;
        }
        if (!(last > 0) || !Double.isFinite(last)) throw new IOException("Invalid playlist track timing");
        tracks.set(tracks.size() - 1, tracks.getLast().withDuration(last));
        return tracks;
    }

    static void shufflePlaylist(UUID owner, UUID id) throws IOException {
        Path file = ServerAudioProxy.resolveUploadedAudio(source(owner, id));
        if (file == null) throw new IOException("Playlist was not found in your library");
        Info info = read(file);
        if (!"Playlist".equals(info.kind()) || info.tracks().size() < 2)
            throw new IOException("Select a playlist with at least two songs");
        double duration = ServerAudioProxy.uploadedDuration(file);
        var tracks = playlistTracks(info, duration);
        String name = ServerAudioProxy.readAudioNames(file.getParent()).getProperty(id.toString(), "Playlist");
        String suffix = " (Shuffle)";
        savePlaylist(owner, name.substring(0, Math.min(80 - suffix.length(), name.length())) + suffix,
                List.of(new Segment(file, 0, duration)), tracks, duration, true);
    }

    static boolean shufflesEachPass(Path file) {
        return read(file).shuffleEachPass();
    }

    static Playback shuffledPlayback(Path file, double elapsed) throws IOException {
        Info info = read(file);
        List<Track> tracks = playlistTracks(info, info.loopSeconds());
        double duration = info.loopSeconds();
        long pass = (long) Math.floor(elapsed / duration);
        double position = elapsed - pass * duration;
        double[] starts = new double[tracks.size()];
        for (int i = 1; i < starts.length; i++) starts[i] = starts[i - 1] + tracks.get(i - 1).seconds();
        var order = new ArrayList<Integer>();
        for (int i = 0; i < tracks.size(); i++) order.add(i);
        long seed = file.getFileName().toString().hashCode();
        // Rotate the first song between passes, then deterministically shuffle the rest.
        int first = Math.floorMod(pass + seed, tracks.size());
        Collections.swap(order, 0, first);
        Collections.shuffle(order.subList(1, order.size()), new java.util.Random(seed ^ pass));
        double end = pass * duration;
        for (int index : order) {
            Track track = tracks.get(index);
            end += track.seconds();
            if (position < track.seconds())
                return new Playback(starts[index] + position, track.seconds() - position, Math.nextUp(end + 0.000001), track);
            position -= track.seconds();
        }
        // Floating-point rounding at the pass boundary.
        return shuffledPlayback(file, Math.nextUp((pass + 1) * duration));
    }

    private record Segment(Path file, double start, double seconds) { }

    private static void savePlaylist(UUID owner, String name, List<Segment> segments, List<Track> tracks, double total)
            throws IOException {
        savePlaylist(owner, name, segments, tracks, total, false);
    }

    private static void savePlaylist(UUID owner, String name, List<Segment> segments, List<Track> tracks,
                                     double total, boolean shuffleEachPass) throws IOException {
        if (total * (OPUS_KBPS * 1000 / 8.0) > com.radiomod.Config.getMaxAudioStorageBytes())
            throw new IOException("Playlist exceeds your audio storage quota");
        Path output = ServerAudioProxy.createTemporaryUpload(owner);
        try {
            Path workspace = Files.createTempDirectory(output.getParent(), "playlist-").toAbsolutePath();
            try {
                StringBuilder manifest = new StringBuilder("ffconcat version 1.0\n");
                for (int i = 0; i < segments.size(); i++) {
                    Segment segment = segments.get(i);
                    String filename = "part-" + i + ".flac";
                    List<String> command = ffmpeg();
                    command.addAll(ServerAudioProxy.LOCAL_AUDIO_INPUT);
                    if (segment.start() > 0) command.addAll(List.of("-ss", timestamp(segment.start())));
                    command.addAll(List.of("-i", segment.file().toAbsolutePath().toString(), "-t",
                            timestamp(segment.seconds()), "-map", "0:a:0", "-map_metadata", "-1",
                            "-ar", "48000", "-ac", "2", "-c:a", "flac", filename));
                    run(command, workspace, 300);
                    manifest.append("file ").append(filename).append('\n');
                }
                Files.writeString(workspace.resolve("tracks.ffconcat"), manifest);
                List<String> command = ffmpeg();
                command.addAll(List.of("-protocol_whitelist", "file", "-format_whitelist", "concat,flac",
                        "-safe", "1", "-f", "concat", "-i", "tracks.ffconcat", "-map", "0:a:0",
                        "-map_metadata", "-1", "-c:a", "libopus", "-b:a", OPUS_KBPS + "k", "-vbr", "off",
                        "-f", "ogg", output.toAbsolutePath().toString()));
                run(command, workspace, 1800);
                ServerAudioProxy.finishUploadedAudio(owner, output, Files.size(output), name, UUID.randomUUID(),
                        new Info("Playlist", List.copyOf(tracks), total, shuffleEachPass));
            } finally {
                deleteWorkspace(workspace);
            }
        } finally {
            Files.deleteIfExists(output);
        }
    }

    private static String timestamp(double seconds) {
        return String.format(Locale.ROOT, "%.6f", seconds);
    }

    static int importYouTube(UUID owner, YouTubeAudioImport.Request request, YouTubeAudioImport.Progress progress)
            throws IOException {
        return importMedia(owner, request, null, progress);
    }

    static int importCsv(UUID owner, String name, String csv, YouTubeAudioImport.Progress progress) throws IOException {
        return importMedia(owner, null, CsvPlaylistImport.parse(name, csv), progress);
    }

    private static int importMedia(UUID owner, YouTubeAudioImport.Request request,
                                    YouTubeAudioImport.Collection csv, YouTubeAudioImport.Progress progress) throws IOException {
        Path ownerDirectory = ServerAudioProxy.ownerDirectory(owner);
        if (ownerDirectory == null) throw new IOException("Audio proxy is unavailable");
        Files.createDirectories(ownerDirectory);
        Path workspace = Files.createTempDirectory(ownerDirectory, "youtube-").toAbsolutePath();
        try {
            progress.update("Checking YouTube tools…", -1);
            var tool = YouTubeAudioImport.command();
            boolean playlist = csv != null || request.playlist();
            progress.update(playlist ? "Reading playlist…" : "Preparing download…", -1);
            var collection = csv == null ? YouTubeAudioImport.list(tool, request, workspace) : csv;
            var segments = new ArrayList<Segment>();
            var tracks = new ArrayList<Track>();
            int count = collection.videos().size();
            double aggregateSeconds = 0;
            long aggregateBytes = 0;
            int skipped = 0;
            String firstFailure = "";
            for (int index = 0; index < count; index++) {
                int completed = index;
                String label = count == 1 ? "Downloading audio…" : "Downloading track " + (index + 1) + " / " + count;
                progress.update(label, completed * 95 / count);
                Path directory = Files.createDirectory(workspace.resolve("track-" + index));
                var video = collection.videos().get(index);
                YouTubeAudioImport.Metadata metadata;
                Path input;
                double seconds;
                try {
                    if (video == null) throw new IOException("Track metadata is unavailable");
                    if (video.url().isBlank()) {
                        progress.update("Matching track " + (index + 1) + " / " + count + "…", completed * 95 / count);
                        video = YouTubeAudioImport.match(tool, video, directory);
                        progress.update(label, completed * 95 / count);
                    }
                    metadata = YouTubeAudioImport.download(tool, video, directory,
                            percent -> progress.update(label, (completed * 100 + percent) * 95 / (count * 100)));
                    try (var contents = Files.list(directory)) {
                        input = contents.filter(path -> path.getFileName().toString()
                                .matches("video\\.(m4a|webm|mp4|ogg|opus|aac|mp3)"))
                                .findFirst().orElseThrow(() -> new IOException("YouTube returned no downloadable audio"));
                    }
                    seconds = ServerAudioProxy.uploadedDuration(input);
                } catch (IOException | RuntimeException unavailable) {
                    if (!playlist || Thread.currentThread().isInterrupted()) throw unavailable;
                    skipped++;
                    if (firstFailure.isBlank()) firstFailure = java.util.Objects.toString(unavailable.getMessage(), "Track unavailable");
                    com.radiomod.Radio.LOGGER.warn("Skipping playlist track {} of {}: {}", index + 1, count, unavailable.getMessage());
                    deleteWorkspace(directory);
                    continue;
                }
                long size = Files.size(input);
                aggregateBytes += size;
                if (size > AudioUploadManager.MAX_BYTES || aggregateBytes > 2L * com.radiomod.Config.getMaxAudioStorageBytes())
                    throw new IOException("YouTube audio exceeds the download size limit");
                aggregateSeconds += seconds;
                if (aggregateSeconds * (OPUS_KBPS * 1000 / 8.0) > com.radiomod.Config.getMaxAudioStorageBytes())
                    throw new IOException("Playlist exceeds your audio storage quota");
                segments.add(new Segment(input, 0, seconds));
                tracks.add(new Track(metadata.text(), seconds,
                        new Artwork(metadata.artist(), metadata.title(), metadata.thumbnail())));
            }
            if (tracks.isEmpty()) throw new IOException("No songs could be imported. " + firstFailure);
            progress.update("Encoding and saving…", 95);
            if (playlist) {
                String name = collection.title().isBlank() ? "YouTube playlist" : collection.title();
                savePlaylist(owner, name, segments, tracks, aggregateSeconds);
            } else {
                Path output = ServerAudioProxy.createTemporaryUpload(owner);
                try {
                    List<String> command = ffmpeg();
                    command.addAll(ServerAudioProxy.LOCAL_AUDIO_INPUT);
                    command.addAll(List.of("-i", segments.getFirst().file().toString(), "-map", "0:a:0", "-map_metadata", "-1"));
                    encode(command, output);
                    run(command, workspace, 300);
                    String metadata = tracks.getFirst().text();
                    ServerAudioProxy.finishUploadedAudio(owner, output, Files.size(output), metadata, null,
                            new Info("YouTube", List.of(tracks.getFirst().withDuration(0)), 0));
                } finally {
                    Files.deleteIfExists(output);
                }
            }
            return skipped;
        } finally {
            deleteWorkspace(workspace);
        }
    }

    private static void deleteWorkspace(Path workspace) throws IOException {
        try (var paths = Files.walk(workspace)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                if (Files.isRegularFile(path)) ServerAudioProxy.forgetAudioDuration(path);
                Files.deleteIfExists(path);
            }
        }
    }

    private static List<String> ffmpeg() {
        return new ArrayList<>(List.of(ServerAudioProxy.ffmpeg(), "-nostdin", "-hide_banner", "-loglevel", "error", "-y"));
    }

    private static void encode(List<String> command, Path output) {
        command.addAll(List.of("-vn", "-c:a", "libmp3lame", "-b:a", "128k", "-ar", "44100", "-ac", "2",
                "-f", "mp3", output.toAbsolutePath().toString()));
    }

    private static void run(List<String> command, Path directory, int timeout) throws IOException {
        Path log = Files.createTempFile(directory, "media-", ".log");
        Process process = null;
        try {
            process = new ProcessBuilder(command).directory(directory.toAbsolutePath().toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) throw new IOException("Audio processing timed out");
            if (process.exitValue() != 0) {
                try (var lines = Files.lines(log)) {
                    String error = lines.filter(line -> line.startsWith("ERROR:")).findFirst().orElse("Audio processing failed");
                    throw new IOException(error.substring(0, Math.min(240, error.length())));
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Audio processing stopped", interrupted);
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
            Files.deleteIfExists(log);
        }
    }
}
