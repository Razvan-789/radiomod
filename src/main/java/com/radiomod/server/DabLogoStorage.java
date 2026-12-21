package com.radiomod.server;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

public final class DabLogoStorage {
    private static final String PREFIX = "radio-logo:";
    private static volatile Path directory;

    private DabLogoStorage() { }

    public static void setDirectory(Path path) { directory = path; }
    public static boolean isReference(String value) { return value.startsWith(PREFIX); }

    public static String store(byte[] bytes) throws IOException {
        Path root = directory;
        if (root == null) throw new IOException("Logo storage is unavailable");
        BufferedImage image = decode(bytes, 128);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        byte[] png = output.toByteArray();
        String id = UUID.nameUUIDFromBytes(png).toString();
        Files.createDirectories(root);
        Path file = root.resolve(id + ".png");
        if (!Files.isRegularFile(file)) Files.write(file, png);
        return PREFIX + id;
    }

    public static byte[] read(String reference) throws IOException {
        Path root = directory;
        String id = reference.substring(PREFIX.length());
        if (root == null || !id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
            throw new IOException("Invalid uploaded logo");
        return Files.readAllBytes(root.resolve(id + ".png"));
    }

    public static BufferedImage decode(byte[] bytes, int maxSize) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Choose a PNG or JPEG image");
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg"))
                    throw new IOException("Choose a PNG or JPEG image");
                reader.setInput(input, true, true);
                if (reader.getWidth(0) > maxSize || reader.getHeight(0) > maxSize)
                    throw new IOException("Image dimensions exceed " + maxSize + " pixels");
                BufferedImage decoded = reader.read(0);
                BufferedImage rgba = new BufferedImage(decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_ARGB);
                var graphics = rgba.createGraphics();
                try { graphics.drawImage(decoded, 0, 0, null); }
                finally { graphics.dispose(); }
                return rgba;
            } finally {
                reader.dispose();
            }
        }
    }
}
