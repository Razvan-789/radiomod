package com.radiomod.signal;

import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;

/** Downloads both DX3 logo sizes without waiting on a server tick. */
public final class FmPlusLogos {
    private static final int MAX_BYTES = 1_000_000;
    private static final long RETRY_MS = 30_000;
    private static final Map<String, Request> CACHE = new HashMap<>();
    private static final java.util.concurrent.Executor WORKERS = Executors.newFixedThreadPool(2, task -> {
        Thread worker = new Thread(task, "radio-fmplus-logo");
        worker.setDaemon(true);
        return worker;
    });

    private record Logo(int[] thumbnail, int[] pixels) { }
    private record Request(long started, CompletableFuture<Logo> result) { }

    private FmPlusLogos() { }

    public static int[] thumbnail(String url) {
        Logo logo = logo(url);
        return logo == null ? null : logo.thumbnail();
    }

    public static int[] pixels(String url) {
        Logo logo = logo(url);
        return logo == null ? null : logo.pixels();
    }

    private static synchronized Logo logo(String url) {
        url = url.trim();
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null;
        long now = System.currentTimeMillis();
        Request request = CACHE.get(url);
        if (request != null) {
            Logo logo = request.result().getNow(null);
            if (logo != null || !request.result().isDone() || now - request.started() < RETRY_MS) return logo;
        } else if (CACHE.size() >= 512) {
            var completed = CACHE.entrySet().stream().filter(entry -> entry.getValue().result().isDone()).findFirst();
            if (completed.isEmpty()) return null;
            CACHE.remove(completed.get().getKey());
        }
        String source = url;
        CACHE.put(url, new Request(now, CompletableFuture.supplyAsync(() -> download(source), WORKERS)));
        return null;
    }

    private static Logo download(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(6_000);
            connection.setRequestProperty("User-Agent", "RadioMod");
            try (var input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) return null;
                // Check dimensions before ImageIO allocates the decoded image.
                try (var image = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                    if (image == null) return null;
                    var readers = ImageIO.getImageReaders(image);
                    if (!readers.hasNext()) return null;
                    var reader = readers.next();
                    try {
                        reader.setInput(image);
                        if (reader.getWidth(0) > 1024 || reader.getHeight(0) > 1024) return null;
                    } finally {
                        reader.dispose();
                    }
                }
                int[] pixels = Dx3Catalog.motPixels(bytes, 64);
                if (pixels == null) return null;
                return new Logo(Dx3Catalog.motPixels(bytes, 16), pixels);
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
