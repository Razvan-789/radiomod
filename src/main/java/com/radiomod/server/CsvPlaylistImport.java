package com.radiomod.server;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class CsvPlaylistImport {
    // Commas and newlines inside quoted fields are part of the value. A doubled quote escapes a quote.
    private static final Pattern FIELD = Pattern.compile("\\G(?:\"((?:[^\"]++|\"\")*+)\"|([^,\\r\\n\"]*))(,|\\r\\n|\\n|\\r|\\z)");

    private CsvPlaylistImport() { }

    static YouTubeAudioImport.Collection parse(String name, String csv) throws IOException {
        var matcher = FIELD.matcher(csv.startsWith("\uFEFF") ? csv.substring(1) : csv);
        var row = new ArrayList<String>();
        var tracks = new ArrayList<YouTubeAudioImport.Video>();
        int title = -1, artist = -1, end = 0;
        while (matcher.find() && matcher.end() > end) {
            end = matcher.end();
            row.add(matcher.group(1) == null ? matcher.group(2).strip() : matcher.group(1).replace("\"\"", "\"").strip());
            if (matcher.group(3).equals(",") && end < matcher.regionEnd()) continue;
            if (row.stream().anyMatch(value -> !value.isBlank())) {
                if (title < 0) {
                    title = column(row, "title", "track", "track name", "name", "song", "song title");
                    artist = column(row, "artist", "artists", "artist name", "artist name(s)", "artist names");
                    if (title < 0 || artist < 0) throw new IOException("CSV needs Title and Artist columns");
                } else {
                    if (row.size() <= Math.max(title, artist) || row.get(title).isBlank() || row.get(artist).isBlank())
                        throw new IOException("Missing title or artist for song " + (tracks.size() + 1));
                    if (tracks.size() >= AudioLibraryMedia.MAX_TRACKS)
                        throw new IOException("A playlist can contain up to " + AudioLibraryMedia.MAX_TRACKS + " songs");
                    tracks.add(new YouTubeAudioImport.Video("", metadata(row.get(title)), 0, metadata(row.get(artist))));
                }
            }
            row.clear();
        }
        if (end != matcher.regionEnd()) throw new IOException("Invalid CSV quoting");
        if (tracks.isEmpty()) throw new IOException("CSV has no songs");
        return new YouTubeAudioImport.Collection(name.isBlank() ? "CSV playlist" : name, List.copyOf(tracks));
    }

    private static int column(List<String> row, String... names) {
        for (int i = 0; i < row.size(); i++) {
            String normalized = row.get(i).toLowerCase(Locale.ROOT).replace('_', ' ');
            if (List.of(names).contains(normalized)) return i;
        }
        return -1;
    }

    private static String metadata(String field) {
        String cleaned = field.replaceAll("\\p{Cntrl}", " ").strip();
        return cleaned.substring(0, Math.min(256, cleaned.length()));
    }
}
