package com.radiomod.signal;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.BreakIterator;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

public final class DabArtworkAssets {
    private static final int MAX_DOWNLOAD = 3 * 1024 * 1024;
    private static final int COVER_ART_ATTEMPTS = 4;
    private static final Pattern VIDEO_SUFFIX = Pattern.compile(
            "(?iu)\\s*(?:[\\[(]\\s*(?:official\\s+)?(?:music\\s+video|lyrics?\\s+video|lyrics?|video|audio|visualizer)\\s*[\\])]"
                    + "|\\s+[-–—]\\s+(?:official\\s+)?(?:music\\s+video|lyrics?\\s+video|lyrics?|video|audio|visualizer))\\s*$");
    private static final Object MUSICBRAINZ_REQUESTS = new Object();
    private static long lastMusicBrainzRequest;
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), task -> {
                Thread thread = new Thread(task, "Radio+ DAB artwork");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private static final Map<String, Cached> CACHE = new LinkedHashMap<>(128, .75f, true);
    private static final Map<List<String>, TrackLookup> ITUNES = new LinkedHashMap<>(128, .75f, true);
    private record Cached(long createdAt, CompletableFuture<Asset> result) {}
    record Asset(byte[] bytes, int[] thumbnail, int[] listThumbnail, int[] largeThumbnail, boolean retryArtwork) {}
    record Track(String artist, String title, String artwork) {}
    private record TrackLookup(long createdAt, CompletableFuture<Track> result) {}
    private record TrackCover(Track track, BufferedImage image) {}

    private DabArtworkAssets() {}

    public static String playlistText(com.radiomod.server.AudioLibraryMedia.Artwork imported, String fallback) {
        String[] fields = importedTrackFields(imported, fallback);
        if (fields == null) return fallback;
        var lookup = itunesTrack(fields[0], fields[1]);
        Track track = lookup.getNow(null);
        return track == null ? fields[0] + " - " + fields[1] : track.artist() + " - " + track.title();
    }

    private static String[] importedTrackFields(com.radiomod.server.AudioLibraryMedia.Artwork imported, String fallback) {
        if (imported == null || imported.title().isBlank()) return trackFields(fallback);
        String title = VIDEO_SUFFIX.matcher(imported.title().strip()).replaceFirst("").strip();
        if (imported.artist().isBlank()) {
            String[] fields = trackFields(title);
            return fields == null ? trackFields(fallback) : fields;
        }
        String[] split = title.split("(?U)\\s+[-–—]\\s+", 2);
        if (split.length == 2 && normalize(split[0]).equals(normalize(imported.artist()))) title = split[1].strip();
        return title.isBlank() ? trackFields(fallback) : new String[]{imported.artist().strip(), title};
    }

    static Asset logo(String url) {
        if (url.isBlank()) return null;
        return cached("logo:" + url, () -> {
            BufferedImage input = image(url);
            if (input == null) return null;
            BufferedImage logo = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = graphics(logo);
            fit(g, input, 0, 0, 128, 128);
            g.dispose();
            return new Asset(encode(logo, "png"), pixels(logo, 16), pixels(logo, 32), pixels(logo, 64), false);
        });
    }

    private static int[] pixels(BufferedImage source, int size) {
        BufferedImage thumb = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(thumb);
        fit(g, source, 0, 0, size, size);
        g.dispose();
        return thumb.getRGB(0, 0, size, size, null, 0, size);
    }

    private static String[] trackFields(String text) {
        String[] parts = text.strip().split("(?U)\\s+[-–—]\\s+", -1);
        if (parts.length != 2 && parts.length != 3) return null;
        String first = parts[parts.length - 2].replaceFirst("^['\"“‘]+", "").replaceFirst("['\"”’]+$", "").strip();
        String second = parts[parts.length - 1].replaceFirst("^['\"“‘]+", "").replaceFirst("['\"”’]+$", "").strip();
        return first.isBlank() || second.isBlank() ? null : new String[]{first, second};
    }

    static Asset slideshow(String key, String url, String dls, String label, String logoUrl, boolean hd,
                           boolean coverArt, com.radiomod.server.AudioLibraryMedia.Artwork libraryArt,
                           boolean playlist) {
        String[] broadcast = playlist ? trackFields(dls) : null;
        String[] fields = broadcast != null ? broadcast : importedTrackFields(libraryArt, dls);
        var lookup = coverArt && fields != null
                ? itunesTrack(fields[0], fields[1]) : null;
        if (lookup != null && !lookup.isDone()) return null;
        Track itunes = lookup == null ? null : lookup.getNow(null);
        return cached("mot:" + key + "\n" + itunes, () -> {
            int w = hd ? 640 : 320, h = hd ? 480 : 240;
            if (coverArt) {
                TrackCover trackCover = cover(itunes);
                boolean retryArtwork = fields != null && trackCover == null;
                if (trackCover == null && libraryArt != null) {
                    BufferedImage imported = image(libraryArt.url());
                    if (imported != null) {
                        Track metadata = fields == null
                                ? new Track(libraryArt.artist(), libraryArt.title(), libraryArt.url())
                                : new Track(fields[0], fields[1], libraryArt.url());
                        trackCover = new TrackCover(metadata, imported);
                    }
                }
                if (fields != null && trackCover == null) trackCover = musicBrainzCover(fields);
                BufferedImage logo = image(logoUrl);
                BufferedImage mainImage = trackCover != null ? trackCover.image() : logo;
                if (mainImage == null) mainImage = image(url);
                Track metadata = itunes != null ? itunes : trackCover == null ? null : trackCover.track();
                BufferedImage slide = card(mainImage, logo, label, dls, metadata, w, h);
                return new Asset(encode(slide, "jpg"), null, null, pixels(slide, 64), retryArtwork);
            }
            BufferedImage input = image(url);
            if (input == null) return null;
            BufferedImage slide = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = graphics(slide);
            fit(g, input, 0, 0, w, h);
            g.dispose();
            return new Asset(encode(slide, "jpg"), null, null, pixels(slide, 64), false);
        });
    }

    private static synchronized Asset cached(String key, Supplier<Asset> loader) {
        long now = System.currentTimeMillis();
        Cached entry = CACHE.get(key);
        if (entry != null) {
            Asset asset = entry.result().getNow(null);
            long age = now - entry.createdAt();
            if (!entry.result().isDone() || (asset == null ? age < 60_000
                    : !asset.retryArtwork() || age < TimeUnit.MINUTES.toMillis(10))) return asset;
        }
        try {
            CompletableFuture<Asset> result = CompletableFuture.supplyAsync(loader, WORKER)
                    .exceptionally(error -> null);
            CACHE.put(key, new Cached(now, result));
            if (CACHE.size() > 160) CACHE.remove(CACHE.keySet().iterator().next());
            return null;
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            return null;
        }
    }

    static synchronized CompletableFuture<Track> itunesTrack(String artist, String title) {
        var key = List.of(normalize(artist), normalize(title));
        long now = System.currentTimeMillis();
        var entry = ITUNES.get(key);
        if (entry != null) {
            Track track = entry.result().getNow(null);
            if (!entry.result().isDone() || (track != null && !track.artwork().isBlank())
                    || now - entry.createdAt() < TimeUnit.MINUTES.toMillis(10)) return entry.result();
        }
        try {
            var result = CompletableFuture.supplyAsync(() -> searchItunes(new String[]{artist, title}), WORKER)
                    .exceptionally(error -> null);
            ITUNES.put(key, new TrackLookup(now, result));
            if (ITUNES.size() > 512) ITUNES.remove(ITUNES.keySet().iterator().next());
            return result;
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private static Track searchItunes(String[] fields) {
        Track best = null;
        var queries = List.of(fields[0] + " " + fields[1], fields[1] + " " + fields[0], fields[1]);
        for (int i = 0; i < queries.size(); i++) {
            String query = queries.get(i);
            String search = query.replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").strip();
            if (search.isEmpty()) continue;
            try {
                String term = URLEncoder.encode(search, StandardCharsets.UTF_8);
                String options = i == 2 ? "&attribute=songTerm&limit=100" : "&limit=50";
                byte[] data = download("https://itunes.apple.com/search?country=US&media=music&entity=song" + options + "&term=" + term);
                Track match = matchTrack(fields, new String(data, StandardCharsets.UTF_8));
                if (match != null && !match.artwork().isBlank()) return match;
                if (best == null) best = match;
            } catch (IOException | RuntimeException ignored) {
                // Try the alternate search order before falling back.
            }
        }
        return best;
    }

    private static TrackCover cover(Track track) {
        if (track == null || track.artwork().isBlank()) return null;
        String enlarged = track.artwork().replace("100x100", "600x600");
        BufferedImage cover = image(enlarged);
        if (cover == null && !enlarged.equals(track.artwork())) cover = image(track.artwork());
        return cover == null ? null : new TrackCover(track, cover);
    }

    private static Track matchTrack(String[] fields, String response) {
        var results = JsonParser.parseString(response).getAsJsonObject().getAsJsonArray("results");
        if (results == null) return null;
        Track best = null;
        int bestScore = 0;
        for (var element : results) {
            JsonObject result = element.getAsJsonObject();
            if (!result.has("artistName") || !result.has("trackName")) continue;
            String artist = result.get("artistName").getAsString();
            String title = result.get("trackName").getAsString();
            String normalizedTitle = normalize(title);
            if (normalizedTitle.isEmpty()) continue;
            int score = 0;
            if (normalizedTitle.equals(normalize(fields[1]))) score = artistMatch(artist, fields[0]);
            if (normalizedTitle.equals(normalize(fields[0]))) score = Math.max(score, artistMatch(artist, fields[1]));
            if (score == 0) continue;
            String artwork = appleArtworkUrl(result);
            score += artwork.isEmpty() ? 0 : 3;
            if (score <= bestScore) continue;
            best = new Track(artist, title, artwork);
            bestScore = score;
        }
        return best;
    }

    private static String appleArtworkUrl(JsonObject result) {
        var value = result.get("artworkUrl100");
        if (value == null || !value.isJsonPrimitive()) return "";
        try {
            URI uri = URI.create(value.getAsString());
            return "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getHost().endsWith(".mzstatic.com")
                    ? uri.toString() : "";
        } catch (IllegalArgumentException ignored) {
            return "";
        }
    }

    private static TrackCover musicBrainzCover(String[] fields) {
        try {
            String query = "(" + recordingQuery(fields[0], fields[1]) + ") OR ("
                    + recordingQuery(fields[1], fields[0]) + ")";
            String url = "https://musicbrainz.org/ws/2/recording?fmt=json&limit=12&query="
                    + URLEncoder.encode(query, StandardCharsets.UTF_8);
            byte[] data = musicBrainzSearch(url);
            for (Track track : musicBrainzTracks(fields, new String(data, StandardCharsets.UTF_8))) {
                BufferedImage cover = image(track.artwork());
                if (cover != null) return new TrackCover(track, cover);
            }
        } catch (IOException | RuntimeException ignored) {
            // The logo and DLS card still works when either service is unavailable.
        }
        return null;
    }

    private static byte[] musicBrainzSearch(String url) throws IOException {
        synchronized (MUSICBRAINZ_REQUESTS) {
            long interval = TimeUnit.SECONDS.toNanos(1);
            long now = System.nanoTime();
            long wait = interval - (now - lastMusicBrainzRequest);
            if (lastMusicBrainzRequest != 0 && wait > 0) {
                try {
                    TimeUnit.NANOSECONDS.sleep(wait);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("MusicBrainz lookup interrupted", interrupted);
                }
            }
            lastMusicBrainzRequest = System.nanoTime();
            return download(url);
        }
    }

    private static String recordingQuery(String artist, String title) {
        return "artist:" + lucenePhrase(artist) + " AND recording:" + lucenePhrase(title);
    }

    private static String lucenePhrase(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static List<Track> musicBrainzTracks(String[] fields, String response) {
        var recordings = JsonParser.parseString(response).getAsJsonObject().getAsJsonArray("recordings");
        if (recordings == null) return List.of();
        var groups = new LinkedHashSet<Track>();
        var releases = new LinkedHashSet<Track>();
        for (var element : recordings) {
            var recording = element.getAsJsonObject();
            String title = recording.get("title").getAsString();
            var credits = recording.getAsJsonArray("artist-credit");
            var editions = recording.getAsJsonArray("releases");
            if (credits == null || editions == null) continue;
            for (int direction = 0; direction < 2; direction++) {
                if (!normalize(title).equals(normalize(fields[1 - direction]))) continue;
                String artist = null;
                for (var credit : credits) {
                    var name = credit.getAsJsonObject().get("name");
                    if (name != null && artistMatch(name.getAsString(), fields[direction]) > 0) {
                        artist = name.getAsString();
                        break;
                    }
                }
                if (artist == null) continue;
                for (var edition : editions) {
                    var release = edition.getAsJsonObject();
                    var group = release.getAsJsonObject("release-group");
                    if (group != null) addCover(groups, artist, title, "release-group", group);
                    addCover(releases, artist, title, "release", release);
                }
            }
        }
        return java.util.stream.Stream.concat(groups.stream().limit(2),
                        java.util.stream.Stream.concat(releases.stream(), groups.stream().skip(2)))
                .limit(COVER_ART_ATTEMPTS).toList();
    }

    private static void addCover(LinkedHashSet<Track> candidates, String artist, String title,
                                 String type, JsonObject entity) {
        if (!entity.has("id")) return;
        String id = entity.get("id").getAsString();
        if (id.matches("[0-9a-fA-F-]{36}")) {
            candidates.add(new Track(artist, title, "https://coverartarchive.org/" + type + "/" + id + "/front-500"));
        }
    }

    private static int artistMatch(String credit, String broadcastArtist) {
        String artist = normalize(broadcastArtist);
        if (artist.isEmpty()) return 0;
        if (normalize(credit).equals(artist)) return 2;
        for (String part : credit.split("(?i)\\s+(?:&|and|x|feat\\.?|ft\\.?|featuring|with)\\s+|,\\s+")) {
            if (normalize(part).equals(artist)) return 1;
        }
        return 0;
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
                .replaceAll("\\p{M}|[^\\p{L}\\p{N}]", "");
    }

    private static BufferedImage card(BufferedImage cover, BufferedImage logo, String label, String dls, Track track, int w, int h) {
        BufferedImage card = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(card);
        int footer = h / 4;
        Color base = logoBackground(logo);
        g.setColor(base.darker());
        g.fillRect(0, 0, w, h - footer);
        if (cover != null) {
            BufferedImage backdrop = new BufferedImage(12, 12, BufferedImage.TYPE_INT_RGB);
            Graphics2D small = graphics(backdrop);
            small.drawImage(cover, 0, 0, 12, 12, null);
            small.dispose();
            g.drawImage(backdrop, 0, 0, w, h - footer, null);
            g.setColor(new Color(0, 0, 0, 105));
            g.fillRect(0, 0, w, h - footer);
            fit(g, cover, 0, 0, w, h - footer);
        }
        g.setColor(base);
        g.fillRect(0, h - footer, w, footer);
        int left = w / 4;
        if (logo != null) fit(g, logo, 8, h - footer, left - 12, footer);
        g.setClip(8, h - footer, w - 16, footer);
        int brightness = (base.getRed() * 299 + base.getGreen() * 587 + base.getBlue() * 114) / 1000;
        g.setColor(brightness > 145 ? Color.BLACK : Color.WHITE);
        if (logo == null) {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, footer / 5));
            g.drawString(clip(g, label, left - 12), 8, h - footer / 2);
        }
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, footer / 3));
        if (track == null) {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, footer / 4));
            drawDls(g, dls.isBlank() ? "No programme text" : dls, left, h - footer, w - left - 8, footer);
        } else {
            g.drawString(clip(g, track.title(), w - left - 8), left, h - footer / 2);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, footer / 4));
            g.drawString(clip(g, track.artist(), w - left - 8), left, h - footer / 6);
        }
        g.dispose();
        return card;
    }

    private static void drawDls(Graphics2D g, String dls, int x, int y, int width, int height) {
        var metrics = g.getFontMetrics();
        if (metrics.stringWidth(dls) <= width) {
            g.drawString(dls, x, y + (height - metrics.getHeight()) / 2 + metrics.getAscent());
            return;
        }
        var breaks = BreakIterator.getLineInstance(Locale.ROOT);
        breaks.setText(dls);
        int end = breaks.first();
        for (int next = breaks.next(); next != BreakIterator.DONE
                && metrics.stringWidth(dls.substring(0, next).stripTrailing()) <= width; next = breaks.next()) {
            end = next;
        }
        if (end == 0) {
            end = dls.length();
            while (end > 0 && metrics.stringWidth(dls.substring(0, end)) > width) {
                end = dls.offsetByCodePoints(end, -1);
            }
        }
        int baseline = y + (height - 2 * metrics.getHeight()) / 2 + metrics.getAscent();
        g.drawString(dls.substring(0, end).stripTrailing(), x, baseline);
        g.drawString(clip(g, dls.substring(end).stripLeading(), width), x, baseline + metrics.getHeight());
    }

    private static Color logoBackground(BufferedImage logo) {
        if (logo == null) return new Color(22, 24, 31);
        Map<Integer, Integer> colors = new LinkedHashMap<>();
        for (int y = 0; y <= 8; y++) {
            for (int x = 0; x <= 8; x++) {
                int pixel = logo.getRGB((logo.getWidth() - 1) * x / 8, (logo.getHeight() - 1) * y / 8);
                if (pixel >>> 24 >= 128) colors.merge(pixel & 0xFFFFFF, 1, Integer::sum);
            }
        }
        return colors.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(entry -> new Color(entry.getKey())).orElse(new Color(22, 24, 31));
    }

    private static String clip(Graphics2D g, String value, int width) {
        if (g.getFontMetrics().stringWidth(value) <= width) return value;
        int end = value.length();
        while (end > 0 && g.getFontMetrics().stringWidth(value.substring(0, end) + "…") > width)
            end = value.offsetByCodePoints(end, -1);
        return value.substring(0, end) + "…";
    }

    private static Graphics2D graphics(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    private static void fit(Graphics2D g, BufferedImage image, int x, int y, int w, int h) {
        double scale = Math.min((double) w / image.getWidth(), (double) h / image.getHeight());
        int iw = (int) Math.round(scale * image.getWidth()), ih = (int) Math.round(scale * image.getHeight());
        g.drawImage(image, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih, null);
    }

    private static byte[] encode(BufferedImage image, String format) {
        try {
            var out = new ByteArrayOutputStream();
            if (ImageIO.write(image, format, out)) return out.toByteArray();
        } catch (IOException ignored) {
            // The receiver will try again when the cache entry expires.
        }
        return null;
    }

    private static BufferedImage image(String url) {
        if (url.isBlank()) return null;
        try {
            if (com.radiomod.server.DabLogoStorage.isReference(url))
                return com.radiomod.server.DabLogoStorage.decode(com.radiomod.server.DabLogoStorage.read(url), 128);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(download(url)))) {
            if (input == null) return null;
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(input);
                if (reader.getWidth(0) > 2048 || reader.getHeight(0) > 2048) return null;
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static byte[] download(String url) throws IOException {
        URI uri = URI.create(url);
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())))
            throw new IOException("Unsupported artwork URL");
        var connection = uri.toURL().openConnection();
        if ("musicbrainz.org".equals(uri.getHost())) {
            String version = net.neoforged.fml.ModList.get().getModContainerById(com.radiomod.Radio.MODID)
                    .map(mod -> mod.getModInfo().getVersion().toString()).orElse("dev");
            connection.setRequestProperty("User-Agent",
                    "RadioPlus/" + version + " (https://github.com/Razvan-789/radiomod)");
        }
        connection.setConnectTimeout(4000);
        connection.setReadTimeout(4000);
        try (var stream = connection.getInputStream()) {
            byte[] data = stream.readNBytes(MAX_DOWNLOAD + 1);
            if (data.length > MAX_DOWNLOAD) throw new IOException("Artwork download exceeds size limit");
            return data;
        }
    }
}
