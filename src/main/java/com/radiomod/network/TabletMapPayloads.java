package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public final class TabletMapPayloads {
    public static final int COLUMNS = 256, ROWS = 192;
    private static final int CELLS = COLUMNS * ROWS;
    private static final int MAX_SITES = 1024;
    private static final StreamCodec<ByteBuf, String> STRING = ByteBufCodecs.stringUtf8(128);

    private static final int[] COVERAGE_COLORS = {0, 0x1EA0E2, 0x33CD6C, 0xFFCC2C, 0xF4533E, 0x6048E1, 0x17A7A2};

    private TabletMapPayloads() { }

    public static int coverageColor(int band) { return COVERAGE_COLORS[band]; }

    public record Request(int menuId, String dimension, int x, int z, int span, int aspect,
                          boolean transmitters, Long coverage) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "tablet_map_request"));
        public static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeInt(p.menuId);
                    STRING.encode(b, p.dimension);
                    b.writeInt(p.x).writeInt(p.z).writeInt(p.span).writeShort(p.aspect).writeBoolean(p.transmitters);
                    b.writeBoolean(p.coverage != null);
                    if (p.coverage != null) b.writeLong(p.coverage);
                }, b -> new Request(b.readInt(), STRING.decode(b), b.readInt(), b.readInt(), b.readInt(),
                        b.readUnsignedShort(), b.readBoolean(), b.readBoolean() ? b.readLong() : null));
        @Override public Type<Request> type() { return TYPE; }
    }

    public record Site(long pos, String label, int power, int frequency, String mode) { }

    public record View(int menuId, String dimension, int x, int z, int horizontal, int span,
                       boolean transmitters, Long coverage, short[] terrain, byte[] plot,
                       List<Site> sites, List<String> dimensions) implements CustomPacketPayload {
        public static final Type<View> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "tablet_map_view"));
        public static final StreamCodec<ByteBuf, View> CODEC = StreamCodec.of(View::write, View::read);

        private static void write(ByteBuf b, View p) {
            b.writeInt(p.menuId);
            STRING.encode(b, p.dimension);
            b.writeInt(p.x).writeInt(p.z).writeInt(p.horizontal).writeInt(p.span).writeBoolean(p.transmitters);
            b.writeBoolean(p.coverage != null);
            if (p.coverage != null) b.writeLong(p.coverage);
            for (short height : p.terrain) b.writeShort(height);
            b.writeBoolean(p.plot.length != 0);
            b.writeBytes(p.plot);
            b.writeShort(p.sites.size());
            for (Site site : p.sites) {
                b.writeLong(site.pos);
                STRING.encode(b, site.label);
                b.writeInt(site.power).writeInt(site.frequency);
                STRING.encode(b, site.mode);
            }
            b.writeShort(p.dimensions.size());
            for (String dimension : p.dimensions) STRING.encode(b, dimension);
        }

        private static View read(ByteBuf b) {
            int id = b.readInt();
            String dimension = STRING.decode(b);
            int x = b.readInt(), z = b.readInt(), horizontal = b.readInt(), span = b.readInt();
            boolean transmitters = b.readBoolean();
            Long coverage = b.readBoolean() ? b.readLong() : null;
            short[] terrain = new short[CELLS];
            for (int i = 0; i < CELLS; i++) terrain[i] = b.readShort();
            byte[] plot = new byte[b.readBoolean() ? CELLS : 0];
            b.readBytes(plot);
            int count = b.readUnsignedShort();
            if (count > MAX_SITES) throw new IllegalArgumentException("Too many transmitter sites");
            List<Site> sites = new ArrayList<>(count);
            for (int i = 0; i < count; i++)
                sites.add(new Site(b.readLong(), STRING.decode(b), b.readInt(), b.readInt(), STRING.decode(b)));
            int worlds = b.readUnsignedShort();
            if (worlds > 256) throw new IllegalArgumentException("Too many map dimensions");
            List<String> dimensions = new ArrayList<>(worlds);
            for (int i = 0; i < worlds; i++) dimensions.add(STRING.decode(b));
            return new View(id, dimension, x, z, horizontal, span, transmitters, coverage, terrain, plot, sites, dimensions);
        }

        @Override public Type<View> type() { return TYPE; }
    }
}
