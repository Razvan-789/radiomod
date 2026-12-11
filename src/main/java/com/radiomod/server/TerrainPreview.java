package com.radiomod.server;

import com.google.gson.Gson;
import com.radiomod.Radio;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.level.ChunkPos;

final class TerrainPreview implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private final HttpServer http;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), task -> {
                Thread thread = new Thread(task, "radio-terrain-preview");
                thread.setDaemon(true);
                return thread;
            });

    private TerrainPreview(TerrainSurvey survey, int port, byte[] page) throws IOException {
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 16);
        http.setExecutor(executor);
        String authorityPort = port == 80 ? "" : ":" + port;
        http.createContext("/", exchange -> {
            try (exchange) {
                String host = exchange.getRequestHeaders().getFirst("Host");
                if (!("127.0.0.1" + authorityPort).equals(host) && !("localhost" + authorityPort).equalsIgnoreCase(host)) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                if (!exchange.getRequestMethod().equals("GET")) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                switch (exchange.getRequestURI().getPath()) {
                    case "/" -> send(exchange, "text/html; charset=utf-8", page);
                    case "/state" -> send(exchange, "application/json; charset=utf-8", JSON.toJson(
                            new State(survey.dimensions.keySet().stream().sorted().toList(),
                                    survey.markers(), survey.paused())).getBytes(StandardCharsets.UTF_8));
                    case "/tile" -> tile(exchange, survey);
                    default -> exchange.sendResponseHeaders(404, -1);
                }
            }
        });
        http.start();
    }

    static TerrainPreview open(TerrainSurvey survey, int port) {
        if (port == 0) return null;
        try (var page = TerrainPreview.class.getResourceAsStream("/radio-terrain/index.html")) {
            if (page == null) throw new IOException("Terrain preview is missing from the mod jar");
            TerrainPreview preview = new TerrainPreview(survey, port, page.readAllBytes());
            Radio.LOGGER.info("Radio+ terrain preview listening at http://127.0.0.1:{}/", port);
            return preview;
        } catch (IOException failure) {
            Radio.LOGGER.warn("Could not start Radio+ terrain preview on localhost:{}", port, failure);
            return null;
        }
    }

    private static void tile(HttpExchange exchange, TerrainSurvey survey) throws IOException {
        try {
            String query = exchange.getRequestURI().getRawQuery();
            String[] parts = query == null ? new String[0] : query.split("&", -1);
            if (parts.length != 3) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            var dimension = survey.dimensions.get(URLDecoder.decode(parts[0], StandardCharsets.UTF_8));
            int x = Integer.parseInt(parts[1]);
            int z = Integer.parseInt(parts[2]);
            TerrainRegion tile = dimension == null ? null : dimension.tiles().get(ChunkPos.asLong(x, z));
            if (tile == null || !tile.hasTerrain) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            String etag = "\"" + tile.modified + "-" + tile.size + "\"";
            exchange.getResponseHeaders().set("ETag", etag);
            if (etag.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.sendResponseHeaders(304, -1);
                return;
            }
            ByteBuffer data = ByteBuffer.allocate(tile.heights.length * Short.BYTES);
            for (short height : tile.heights) data.putShort(height);
            send(exchange, "application/octet-stream", data.array());
        } catch (IllegalArgumentException failure) {
            exchange.sendResponseHeaders(400, -1);
        }
    }

    private static void send(HttpExchange exchange, String type, byte[] data) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cross-Origin-Resource-Policy", "same-origin");
        exchange.sendResponseHeaders(200, data.length);
        exchange.getResponseBody().write(data);
    }

    @Override
    public void close() {
        http.stop(0);
        executor.shutdownNow();
    }

    private record State(java.util.List<String> dimensions, java.util.List<TerrainSurvey.Marker> markers,
                         boolean paused) { }
}
