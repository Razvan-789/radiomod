package com.radiomod.client;

import com.radiomod.Radio;
import com.radiomod.network.UploadAudioChunkPayload;
import com.radiomod.network.AudioLibraryActionPayload;
import com.radiomod.server.AudioUploadManager;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/** Native file picker and paced client-to-server audio transfer. */
public final class LocalAudioUpload {
    private static final Set<String> EXTENSIONS = Set.of("mp3", "wav", "ogg", "opus", "flac", "aac", "m4a", "mp4");
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    private LocalAudioUpload() {
    }

    public static void chooseAndUpload(int containerId, String target) {
        if (!BUSY.compareAndSet(false, true)) {
            message("An audio upload is already in progress");
            return;
        }
        Thread worker = new Thread(() -> {
            try {
                String selectedPath = TinyFileDialogs.tinyfd_openFileDialog(
                        "Choose station audio", null, null, null, false);
                if (selectedPath == null) {
                    return;
                }
                File selected = new File(selectedPath);
                String uploadName = selected.getName().substring(0, Math.min(80, selected.getName().length()));
                String name = selected.getName().toLowerCase(Locale.ROOT);
                int dot = name.lastIndexOf('.');
                if (dot < 0 || !EXTENSIONS.contains(name.substring(dot + 1))) {
                    message("Choose an MP3, WAV, OGG, Opus, FLAC, AAC, M4A or MP4 audio file");
                    return;
                }
                long size = Files.size(selected.toPath());
                if (size < 1 || size > AudioUploadManager.MAX_BYTES) {
                    message("Audio file must be 1 byte to 128 MiB");
                    return;
                }
                message("Uploading " + selected.getName() + " — keep this screen open");
                AtomicBoolean cancelled = new AtomicBoolean();
                Minecraft minecraft = Minecraft.getInstance();
                try (InputStream input = Files.newInputStream(selected.toPath())) {
                    for (int offset = 0; offset < size && !cancelled.get();) {
                        int start = offset;
                        byte[] chunk = input.readNBytes((int) Math.min(AudioUploadManager.CHUNK_BYTES, size - offset));
                        if (chunk.length == 0) {
                            throw new IOException("Audio file changed during upload");
                        }
                        minecraft.execute(() -> {
                            if (minecraft.player == null || minecraft.player.containerMenu.containerId != containerId) {
                                cancelled.set(true);
                                return;
                            }
                            PacketDistributor.sendToServer(new UploadAudioChunkPayload(containerId, target, uploadName,
                                    start, (int) size, chunk));
                        });
                        offset += chunk.length;
                        Thread.sleep(20L);
                    }
                }
                if (cancelled.get()) {
                    message("Audio upload cancelled because the station screen closed");
                } else {
                    Thread.sleep(250L);
                }
            } catch (Exception ex) {
                Radio.LOGGER.error("Local audio upload failed", ex);
                String detail = ex.getMessage();
                message("Audio upload failed: " + (detail == null || detail.isBlank()
                        ? ex.getClass().getSimpleName() : detail));
            } finally {
                BUSY.set(false);
            }
        }, "radio-local-audio-upload");
        worker.setDaemon(true);
        worker.start();
    }

    public static void choosePlaylistCsv(int containerId) {
        if (!BUSY.compareAndSet(false, true)) {
            message("A file picker or upload is already in progress");
            return;
        }
        Thread worker = new Thread(() -> {
            try {
                String selected = TinyFileDialogs.tinyfd_openFileDialog("Choose playlist CSV", null, null, null, false);
                if (selected == null) return;
                var file = java.nio.file.Path.of(selected);
                String filename = file.getFileName().toString();
                if (!filename.toLowerCase(Locale.ROOT).endsWith(".csv")) throw new IOException("Choose a CSV file");
                byte[] bytes;
                try (var input = Files.newInputStream(file)) {
                    bytes = input.readNBytes(AudioLibraryActionPayload.MAX_CSV_BYTES + 1);
                }
                if (bytes.length > AudioLibraryActionPayload.MAX_CSV_BYTES) throw new IOException("CSV exceeds 64 KiB");
                String csv = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                        .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
                String name = filename.substring(0, Math.min(80, filename.length() - 4));
                Minecraft minecraft = Minecraft.getInstance();
                minecraft.execute(() -> {
                    if (minecraft.player == null || minecraft.player.containerMenu.containerId != containerId) return;
                    PacketDistributor.sendToServer(new AudioLibraryActionPayload(containerId, "csv", csv, name, 0));
                });
            } catch (IOException | RuntimeException failure) {
                message("CSV import failed: " + failure.getMessage());
            } finally {
                BUSY.set(false);
            }
        }, "radio-csv-picker");
        worker.setDaemon(true);
        worker.start();
    }

    public static void chooseLogo(net.minecraft.client.gui.screens.Screen parent, int containerId,
                                  int ensemble, int service, String sid, boolean mot) {
        if (!BUSY.compareAndSet(false, true)) return;
        Thread worker = new Thread(() -> {
            try {
                String selected = TinyFileDialogs.tinyfd_openFileDialog("Choose DAB logo", null, null, null, false);
                if (selected == null) return;
                byte[] bytes;
                try (var input = Files.newInputStream(java.nio.file.Path.of(selected))) {
                    bytes = input.readNBytes(8 * 1024 * 1024 + 1);
                }
                if (bytes.length > 8 * 1024 * 1024) throw new IOException("Image exceeds 8 MiB");
                var image = com.radiomod.server.DabLogoStorage.decode(bytes, 4096);
                double scale = Math.min(1, 128.0 / Math.max(image.getWidth(), image.getHeight()));
                var logo = new java.awt.image.BufferedImage(Math.max(1, (int) Math.round(image.getWidth() * scale)),
                        Math.max(1, (int) Math.round(image.getHeight() * scale)), java.awt.image.BufferedImage.TYPE_INT_ARGB);
                var graphics = logo.createGraphics();
                try {
                    graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                            java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.drawImage(image, 0, 0, logo.getWidth(), logo.getHeight(), null);
                } finally {
                    graphics.dispose();
                }
                var output = new java.io.ByteArrayOutputStream();
                javax.imageio.ImageIO.write(logo, "png", output);
                Minecraft minecraft = Minecraft.getInstance();
                minecraft.execute(() -> {
                    if (minecraft.screen == parent)
                        PacketDistributor.sendToServer(new com.radiomod.network.DabLogoPayload(containerId,
                                ensemble, service, sid, mot, output.toByteArray()));
                });
            } catch (IOException | RuntimeException failure) {
                message("Logo upload failed: " + failure.getMessage());
            } finally {
                BUSY.set(false);
            }
        }, "radio-logo-picker");
        worker.setDaemon(true);
        worker.start();
    }

    private static void message(String text) {
        Minecraft.getInstance().execute(() -> {
            if (Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(Component.literal(text), false);
            }
        });
    }
}
