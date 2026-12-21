package com.radiomod.server;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.SimpleBitStorage;

final class TerrainRegion {
    static final int GRID_SIZE = 128;
    static final int CELL_SIZE = 4;
    static final short UNKNOWN = Short.MIN_VALUE;
    private static final int FORMAT = 0x52485401;

    final int x;
    final int z;
    final short[] heights = new short[GRID_SIZE * GRID_SIZE];
    final long modified;
    final long size;
    boolean hasTerrain;

    TerrainRegion(int x, int z, long modified, long size) {
        this.x = x;
        this.z = z;
        this.modified = modified;
        this.size = size;
        Arrays.fill(heights, UNKNOWN);
    }

    TerrainRegion(TerrainRegion source, long modified, long size) {
        this(source.x, source.z, modified, size);
        System.arraycopy(source.heights, 0, heights, 0, heights.length);
        hasTerrain = source.hasTerrain;
    }

    boolean matches(int localX, int localZ, short[] cells) {
        for (int row = 0; row < 4; row++) {
            int offset = (localZ + row) * GRID_SIZE + localX;
            if (!Arrays.equals(heights, offset, offset + 4, cells, row * 4, row * 4 + 4)) return false;
        }
        return true;
    }

    void fillMissingChunks(TerrainRegion previous, int[] occupiedSlots) {
        for (int slot : occupiedSlots) {
            int startX = (slot & 31) * 4;
            int startZ = (slot >>> 5) * 4;
            for (int z = startZ; z < startZ + 4; z++) {
                for (int x = startX; x < startX + 4; x++) {
                    int index = z * GRID_SIZE + x;
                    if (heights[index] == UNKNOWN) heights[index] = previous.heights[index];
                    hasTerrain |= heights[index] != UNKNOWN;
                }
            }
        }
    }

    /** Header entries are discovery hints. Minecraft's storage worker resolves all actual chunk reads. */
    static int[] occupiedSlots(Path source) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(4096);
        try (FileChannel file = FileChannel.open(source)) {
            while (header.hasRemaining() && file.read(header) > 0) {
                // A region header can require more than one read.
            }
        }
        header.flip();
        int[] slots = new int[1024];
        int count = 0;
        for (int slot = 0; header.remaining() >= Integer.BYTES; slot++) {
            if (header.getInt() >>> 8 >= 2) slots[count++] = slot;
        }
        return Arrays.copyOf(slots, count);
    }

    void addChunk(int slot, CompoundTag tag, int minY, int bits) {
        if (!tag.getString("Status").equals("minecraft:full")) return;
        long[] packed = tag.getCompound("Heightmaps").getLongArray("MOTION_BLOCKING_NO_LEAVES");
        if (packed.length == 0) return;
        int valuesPerLong = Long.SIZE / bits;
        if (packed.length != (256 + valuesPerLong - 1) / valuesPerLong) return;
        SimpleBitStorage columns = new SimpleBitStorage(bits, 256, packed);
        int startX = (slot & 31) * 4;
        int startZ = (slot >>> 5) * 4;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int index = (startZ + z / CELL_SIZE) * GRID_SIZE + startX + x / CELL_SIZE;
                heights[index] = (short) Math.max(heights[index], minY + columns.get(z * 16 + x));
            }
        }
        hasTerrain = true;
    }

    static TerrainRegion read(Path path, int x, int z, int minY, int bits) throws IOException {
        if (!Files.isRegularFile(path)) return null;
        try (var in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(path)))) {
            if (in.readInt() != FORMAT || in.readInt() != minY || in.readInt() != bits) return null;
            TerrainRegion tile = new TerrainRegion(x, z, in.readLong(), in.readLong());
            for (int index = 0; index < tile.heights.length; index++) {
                short height = in.readShort();
                tile.heights[index] = height;
                tile.hasTerrain |= height != UNKNOWN;
            }
            return tile;
        }
    }

    void write(Path path, int minY, int bits) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try (var out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(temporary)))) {
            out.writeInt(FORMAT);
            out.writeInt(minY);
            out.writeInt(bits);
            out.writeLong(modified);
            out.writeLong(size);
            for (short height : heights) out.writeShort(height);
        }
        Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
