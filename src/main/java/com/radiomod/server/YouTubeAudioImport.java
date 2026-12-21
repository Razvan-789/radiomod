package com.radiomod.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

final class YouTubeAudioImport {
    private static final String MANIFEST = "/radio-youtube-tools/tools.properties";
    private static final long MAX_TOOL_BYTES = 64L * 1024 * 1024;
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern LIST_ID = Pattern.compile("[A-Za-z0-9_-]{8,100}");
    private static final Pattern PROGRESS = Pattern.compile("^RADIO_PROGRESS: *([0-9]+(?:\\.[0-9]+)?)%.*");

    record Request(String url, boolean playlist, String spotifyId) {
        Request(String url, boolean playlist) { this(url, playlist, null); }
    }
    record Video(String url, String title, double seconds, String artist) {
        Video(String url, String title, double seconds) { this(url, title, seconds, ""); }
    }
    record Collection(String title, List<Video> videos) { }
    record Metadata(String artist, String title, String thumbnail) {
        String text() { return artist.isBlank() ? title : artist + " - " + title; }
    }

    @FunctionalInterface
    interface Progress {
        void update(String status, int percentage);
    }

    private YouTubeAudioImport() { }

    static Request parse(String value) throws IOException {
        try {
            URI uri = URI.create(value.strip());
            String spotify = SpotifyPlaylistImport.playlistId(uri);
            if (spotify != null) return new Request("", true, spotify);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getPort() != -1)
                throw new IllegalArgumentException();
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getPath();
            if (!List.of("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be").contains(host))
                throw new IllegalArgumentException();
            String list = "";
            String video = "";
            if (uri.getRawQuery() != null) {
                for (String part : uri.getRawQuery().split("&")) {
                    if (part.startsWith("list=")) list = part.substring(5);
                    if (part.startsWith("v=")) video = part.substring(2);
                }
            }
            if (LIST_ID.matcher(list).matches() && (path.equals("/playlist") || path.equals("/watch")))
                return new Request("https://" + (host.equals("music.youtube.com") ? host : "www.youtube.com")
                        + "/playlist?list=" + list, true);
            if (host.equals("youtu.be") || path.startsWith("/shorts/") || path.startsWith("/live/"))
                video = path.substring(path.lastIndexOf('/') + 1);
            else if (!path.equals("/watch")) throw new IllegalArgumentException();
            if (VIDEO_ID.matcher(video).matches()) return new Request(videoUrl(video), false);
        } catch (RuntimeException ignored) { }
        throw new IOException("Enter a public Spotify playlist or a YouTube video, playlist, or Music album link");
    }

    private static String videoUrl(String id) { return "https://www.youtube.com/watch?v=" + id; }

    static List<String> command() throws IOException {
        return command(net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("radio-tools").resolve("youtube"));
    }

    static List<String> command(Path directory) throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        boolean arm = arch.equals("aarch64") || arch.equals("arm64");
        if (!arm && !arch.equals("amd64") && !arch.equals("x86_64"))
            throw new IOException("YouTube tools are unavailable for " + arch);
        String binary;
        String js;
        if (os.startsWith("windows")) {
            binary = arm ? "yt-dlp_arm64.exe" : "yt-dlp.exe";
            js = "qjs-windows-x86_64.exe";
        } else if (os.startsWith("mac") || os.startsWith("darwin")) {
            binary = "yt-dlp_macos";
            js = arm ? "qjs-darwin-arm64" : "qjs-darwin-x86_64";
        } else if (os.startsWith("linux")) {
            binary = arm ? "yt-dlp_linux_aarch64" : "yt-dlp_linux";
            js = arm ? "qjs-linux-aarch64" : "qjs-linux-x86_64";
        } else throw new IOException("YouTube tools are unavailable for " + os);
        var manifest = new Properties();
        try (var input = YouTubeAudioImport.class.getResourceAsStream(MANIFEST)) {
            if (input == null) throw new IOException("YouTube tool manifest is missing");
            manifest.load(input);
        }
        Path executable = install(binary, directory, manifest);
        Path runtime = install(js, directory, manifest);
        return new ArrayList<>(List.of(executable.toString(), "--ignore-config", "--no-cache-dir",
                "--no-js-runtimes", "--js-runtimes", "quickjs:" + runtime, "--no-warnings",
                "--socket-timeout", "15", "--retries", "1"));
    }

    private static Path install(String name, Path directory, Properties manifest) throws IOException {
        String expected = manifest.getProperty(name);
        if (expected == null) throw new IOException("Missing checksum for " + name);
        Files.createDirectories(directory);
        Path target = directory.resolve(name + "-" + expected.substring(0, 12) + (name.endsWith(".exe") ? ".exe" : ""));
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            if (Files.isRegularFile(target)) {
                try (var stream = new DigestInputStream(Files.newInputStream(target), hash)) {
                    stream.transferTo(java.io.OutputStream.nullOutputStream());
                }
                if (HexFormat.of().formatHex(hash.digest()).equals(expected)) {
                    makeExecutable(target, name);
                    return target.toAbsolutePath();
                }
            }
            Path temporary = Files.createTempFile(directory, "tool-", ".tmp");
            try {
                boolean quickJs = name.startsWith("qjs-");
                String repository = quickJs ? "quickjs-ng/quickjs" : "yt-dlp/yt-dlp";
                String version = manifest.getProperty(quickJs ? "quickjs.version" : "yt-dlp.version");
                var release = URI.create("https://github.com/" + repository + "/releases/download/" + version + "/" + name);
                downloadTool(release, temporary, hash);
                if (!HexFormat.of().formatHex(hash.digest()).equals(expected))
                    throw new IOException(name + " failed checksum verification");
                makeExecutable(temporary, name);
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
            return target.toAbsolutePath();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 unavailable", impossible);
        }
    }

    private static void downloadTool(URI release, Path destination, MessageDigest hash) throws IOException {
        var connection = (javax.net.ssl.HttpsURLConnection) release.toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(15_000);
        long started = System.nanoTime();
        try (var input = new DigestInputStream(connection.getInputStream(), hash);
             var output = Files.newOutputStream(destination)) {
            long length = connection.getContentLengthLong();
            if (length > MAX_TOOL_BYTES) throw new IOException("YouTube tool download is too large");
            byte[] buffer = new byte[64 * 1024];
            long received = 0;
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (Thread.currentThread().isInterrupted())
                    throw new InterruptedIOException("YouTube tool setup stopped");
                if (System.nanoTime() - started > TimeUnit.MINUTES.toNanos(3))
                    throw new IOException("YouTube tool download timed out");
                received += count;
                if (received > MAX_TOOL_BYTES) throw new IOException("YouTube tool download is too large");
                output.write(buffer, 0, count);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void makeExecutable(Path file, String name) throws IOException {
        if (!name.endsWith(".exe") && !Files.isExecutable(file) && !file.toFile().setExecutable(true, true))
            throw new IOException("Could not make " + name + " executable");
    }

    static Collection list(List<String> tool, Request request, Path directory) throws IOException {
        if (request.spotifyId() != null) return SpotifyPlaylistImport.read(request.spotifyId());
        if (!request.playlist()) return new Collection("", List.of(new Video(request.url(), "", 0)));
        var command = new ArrayList<>(tool);
        command.addAll(List.of("--flat-playlist", "--ignore-errors", "--dump-single-json", "--playlist-end",
                Integer.toString(AudioLibraryMedia.MAX_TRACKS + 1), "--", request.url()));
        Path json = directory.resolve("playlist.json");
        run(command, directory, json, 90, index -> { });
        try (var reader = Files.newBufferedReader(json)) {
            JsonObject data = JsonParser.parseReader(reader).getAsJsonObject();
            var entries = data.getAsJsonArray("entries");
            if (entries == null || entries.isEmpty()) throw new IOException("YouTube playlist is empty or unavailable");
            if (entries.size() > AudioLibraryMedia.MAX_TRACKS)
                throw new IOException("A playlist can contain up to " + AudioLibraryMedia.MAX_TRACKS + " tracks");
            var videos = new ArrayList<Video>();
            for (var entry : entries) {
                if (!entry.isJsonObject()) {
                    videos.add(null);
                    continue;
                }
                var track = entry.getAsJsonObject();
                String id = tag(track, "id");
                if (!VIDEO_ID.matcher(id).matches()) {
                    videos.add(null);
                    continue;
                }
                var duration = track.get("duration");
                double seconds = duration != null && duration.isJsonPrimitive() ? duration.getAsDouble() : 0;
                videos.add(new Video(videoUrl(id), tag(track, "title"), seconds));
            }
            return new Collection(tag(data, "title"), java.util.Collections.unmodifiableList(videos));
        }
    }

    static Video match(List<String> tool, Video track, Path directory) throws IOException {
        var command = new ArrayList<>(tool);
        command.addAll(List.of("--flat-playlist", "--dump-single-json", "--",
                "ytsearch8:" + track.artist() + " " + track.title()));
        Path json = directory.resolve("matches.json");
        run(command, directory, json, 90, progress -> { });
        try (var reader = Files.newBufferedReader(json)) {
            var entries = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("entries");
            double bestScore = Double.POSITIVE_INFINITY;
            Video best = null;
            if (entries != null) for (var entry : entries) {
                if (!(entry instanceof JsonObject candidate)) continue;
                String id = tag(candidate, "id");
                if (!VIDEO_ID.matcher(id).matches()) continue;
                String title = searchKey(tag(candidate, "title"));
                String channel = searchKey(tag(candidate, "channel") + " " + tag(candidate, "uploader"));
                String artist = searchKey(track.artist().split(",")[0]);
                String expectedTitle = searchKey(track.title());
                if (expectedTitle.isBlank() || artist.isBlank() || !title.contains(expectedTitle)
                        || !(title.contains(artist) || channel.contains(artist))) continue;
                boolean alternate = false;
                for (String version : List.of(" live ", " cover ", " karaoke ", " remix ", " sped up ", " slowed ")) {
                    if ((" " + title + " ").contains(version) && !(" " + expectedTitle + " ").contains(version))
                        alternate = true;
                }
                if (alternate) continue;
                var duration = candidate.get("duration");
                if (duration == null || !duration.isJsonPrimitive()) continue;
                double seconds = duration.getAsDouble();
                if (seconds <= 0 || !Double.isFinite(seconds)) continue;
                double delta = track.seconds() > 0 ? Math.abs(track.seconds() - seconds) : 0;
                if (track.seconds() > 0 && delta > Math.max(12, track.seconds() * .1)) continue;
                if (delta < bestScore) {
                    bestScore = delta;
                    best = new Video(videoUrl(id), track.title(), seconds, track.artist());
                }
            }
            if (best != null) return best;
        }
        throw new IOException("No matching YouTube audio found for " + track.artist() + " - " + track.title());
    }

    private static String searchKey(String value) {
        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
                .replaceAll("\\p{M}", "").replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    static Metadata download(List<String> tool, Video video, Path directory, java.util.function.IntConsumer progress)
            throws IOException {
        var command = new ArrayList<>(tool);
        command.addAll(List.of("--no-playlist", "--newline", "--progress", "--progress-delta", "1",
                "--progress-template", "download:RADIO_PROGRESS:%(progress._percent_str)s",
                "--max-filesize", Integer.toString(AudioUploadManager.MAX_BYTES),
                "--match-filters", "!is_live & duration <= 7200", "--format", "bestaudio",
                "--write-info-json", "--output", "video.%(ext)s", "--", video.url()));
        run(command, directory, directory.resolve("download.log"), 300, progress);
        try (var reader = Files.newBufferedReader(directory.resolve("video.info.json"))) {
            var data = JsonParser.parseReader(reader).getAsJsonObject();
            String title = tag(data, "track");
            if (title.isBlank()) title = tag(data, "title");
            if (title.isBlank()) title = video.title().isBlank() ? "YouTube audio" : video.title();
            return video.artist().isBlank() ? new Metadata(tag(data, "artist"), title, thumbnail(data))
                    : new Metadata(video.artist(), video.title(), thumbnail(data));
        }
    }

    private static String thumbnail(JsonObject data) {
        String primary = tag(data, "thumbnail", 2048);
        if (supportedThumbnail(primary)) return primary;
        if (data.get("thumbnails") instanceof com.google.gson.JsonArray thumbnails) {
            for (int i = thumbnails.size() - 1; i >= 0; i--) {
                if (thumbnails.get(i) instanceof JsonObject candidate) {
                    String url = tag(candidate, "url", 2048);
                    if (supportedThumbnail(url)) return url;
                }
            }
        }
        return "";
    }

    private static boolean supportedThumbnail(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getPort() == -1 && uri.getRawUserInfo() == null
                    && host != null && (host.endsWith(".ytimg.com") || host.equals("lh3.googleusercontent.com"))
                    && !uri.getPath().endsWith(".webp");
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static String tag(JsonObject data, String field) { return tag(data, field, 256); }

    private static String tag(JsonObject data, String field, int maxLength) {
        var value = data.get(field);
        if (value == null || !value.isJsonPrimitive()) return "";
        String text = value.getAsString().replaceAll("\\p{Cntrl}", " ").strip();
        return text.substring(0, Math.min(maxLength, text.length()));
    }

    private static void run(List<String> command, Path directory, Path log, int timeout,
                            java.util.function.IntConsumer progress) throws IOException {
        Path errors = log.resolveSibling(log.getFileName() + ".err");
        Process process = new ProcessBuilder(command).directory(directory.toFile())
                .redirectOutput(log.toFile()).redirectError(errors.toFile()).start();
        long started = System.nanoTime();
        boolean download = log.getFileName().toString().equals("download.log");
        // Read a live file by byte position so a line split across writes remains intact.
        try (var lines = new java.io.RandomAccessFile(log.toFile(), "r")) {
            while (!process.waitFor(250, TimeUnit.MILLISECONDS)) {
                if (System.nanoTime() - started > TimeUnit.SECONDS.toNanos(timeout))
                    throw new IOException("YouTube import timed out");
                if (download) reportProgress(lines, progress);
            }
            if (process.exitValue() != 0) {
                try (var linesOfError = Files.lines(errors)) {
                    String detail = linesOfError.filter(line -> line.startsWith("ERROR:")).findFirst()
                            .orElse("yt-dlp could not complete the download");
                    throw new IOException(detail.substring(0, Math.min(240, detail.length())));
                }
            }
            if (download) reportProgress(lines, progress);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException("YouTube import stopped", stopped);
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    private static void reportProgress(java.io.RandomAccessFile lines, java.util.function.IntConsumer update)
            throws IOException {
        for (long start = lines.getFilePointer(); start < lines.length(); start = lines.getFilePointer()) {
            String line = lines.readLine();
            if (line == null) return;
            long end = lines.getFilePointer();
            lines.seek(end - 1);
            if (lines.read() != '\n') {
                lines.seek(start);
                return;
            }
            var match = PROGRESS.matcher(line);
            if (match.matches()) update.accept(Math.clamp((int) Double.parseDouble(match.group(1).trim()), 0, 100));
        }
    }
}
