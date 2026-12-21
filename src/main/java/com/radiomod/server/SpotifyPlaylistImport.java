package com.radiomod.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Reads the track metadata published by Spotify's public playlist embed. */
final class SpotifyPlaylistImport {
    private static final Pattern PLAYLIST = Pattern.compile("/(?:embed/)?playlist/([A-Za-z0-9]{22})/?");
    private static final Pattern EMBED_DATA = Pattern.compile(
            "<script\\b[^>]*\\bid=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", Pattern.DOTALL);
    private static final int MAX_PAGE_BYTES = 2 * 1024 * 1024;

    private SpotifyPlaylistImport() { }

    static String playlistId(URI link) {
        if (!"https".equalsIgnoreCase(link.getScheme()) || !"open.spotify.com".equalsIgnoreCase(link.getHost())
                || link.getRawUserInfo() != null || link.getPort() != -1) return null;
        var match = PLAYLIST.matcher(link.getPath());
        return match.matches() ? match.group(1) : null;
    }

    static YouTubeAudioImport.Collection read(String id) throws IOException {
        var connection = (javax.net.ssl.HttpsURLConnection) URI.create("https://open.spotify.com/embed/playlist/" + id)
                .toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        connection.setRequestProperty("Accept", "text/html");
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Spotify playlist page is unavailable");
            try (var body = connection.getInputStream()) {
                byte[] page = body.readNBytes(MAX_PAGE_BYTES + 1);
                if (page.length > MAX_PAGE_BYTES) throw new IOException("Spotify playlist page is too large");
                return parse(new String(page, StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    static YouTubeAudioImport.Collection parse(String html) throws IOException {
        var match = EMBED_DATA.matcher(html);
        if (!match.find()) throw new IOException("Spotify did not expose this playlist publicly");
        try {
            JsonObject entity = JsonParser.parseString(match.group(1)).getAsJsonObject()
                    .getAsJsonObject("props").getAsJsonObject("pageProps").getAsJsonObject("state")
                    .getAsJsonObject("data").getAsJsonObject("entity");
            var list = entity.getAsJsonArray("trackList");
            if (list == null || list.isEmpty()) throw new IOException("Spotify playlist is empty or unavailable");
            if (list.size() > AudioLibraryMedia.MAX_TRACKS)
                throw new IOException("A playlist can contain up to " + AudioLibraryMedia.MAX_TRACKS + " tracks");
            var tracks = new ArrayList<YouTubeAudioImport.Video>();
            for (JsonElement element : list) {
                if (!(element instanceof JsonObject track)) {
                    tracks.add(null);
                    continue;
                }
                String title = tag(track, "title"), artist = tag(track, "subtitle");
                if (!tag(track, "uri").startsWith("spotify:track:") || title.isBlank() || artist.isBlank()) {
                    tracks.add(null);
                    continue;
                }
                double seconds = track.get("duration") == null ? 0 : track.get("duration").getAsDouble() / 1000;
                tracks.add(new YouTubeAudioImport.Video("", title, seconds, artist));
            }
            String name = tag(entity, "title");
            return new YouTubeAudioImport.Collection(name.isBlank() ? "Spotify playlist" : name, java.util.Collections.unmodifiableList(tracks));
        } catch (RuntimeException invalid) {
            throw new IOException("Spotify returned unsupported playlist metadata", invalid);
        }
    }

    private static String tag(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()) return "";
        String value = element.getAsString().replaceAll("\\p{Cntrl}", " ").strip();
        return value.substring(0, Math.min(256, value.length()));
    }
}
