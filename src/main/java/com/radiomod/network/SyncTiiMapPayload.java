package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public record SyncTiiMapPayload(int containerId, String dimension, Vec3 receiver, int frequency,
                                String ensemble, int eid, double snr, double kilometersPerBlock,
                                boolean fm, double signalDbuv, List<Transmitter> transmitters,
                                int x, int z, int span, int horizontalSpan, short[] heights)
        implements CustomPacketPayload {
    public static final int COLUMNS = 320;
    public static final int ROWS = 160;
    public static final short UNKNOWN = Short.MIN_VALUE;
    public static final int MAX_TRANSMITTERS = 32;
    public static final int MIN_SPAN = 128;
    public static final int MAX_SPAN = 32768;

    public record Transmitter(String code, String location, Vec3 position, double relativeDb, double snr,
                              double signalDbuv, int rdsBer) { }

    public static final Type<SyncTiiMapPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_tii_map"));
    public static final StreamCodec<ByteBuf, SyncTiiMapPayload> STREAM_CODEC = StreamCodec.of(
            SyncTiiMapPayload::write, SyncTiiMapPayload::read);

    private static void write(ByteBuf buf, SyncTiiMapPayload data) {
        buf.writeInt(data.containerId);
        ByteBufCodecs.stringUtf8(256).encode(buf, data.dimension);
        vector(buf, data.receiver);
        buf.writeInt(data.frequency);
        ByteBufCodecs.stringUtf8(64).encode(buf, data.ensemble);
        buf.writeInt(data.eid);
        buf.writeDouble(data.snr);
        buf.writeDouble(data.kilometersPerBlock);
        buf.writeBoolean(data.fm);
        if (data.fm) buf.writeDouble(data.signalDbuv);
        buf.writeByte(data.transmitters.size());
        for (Transmitter tx : data.transmitters) {
            ByteBufCodecs.stringUtf8(16).encode(buf, tx.code);
            ByteBufCodecs.stringUtf8(64).encode(buf, tx.location);
            vector(buf, tx.position);
            buf.writeDouble(tx.relativeDb);
            buf.writeDouble(tx.snr);
            if (data.fm) {
                buf.writeDouble(tx.signalDbuv);
                buf.writeByte(tx.rdsBer);
            }
        }
        buf.writeInt(data.x);
        buf.writeInt(data.z);
        buf.writeInt(data.span);
        buf.writeInt(data.horizontalSpan);
        if (data.span != 0) for (short elevation : data.heights) buf.writeShort(elevation);
    }

    private static SyncTiiMapPayload read(ByteBuf buf) {
        int id = buf.readInt();
        String dimension = ByteBufCodecs.stringUtf8(256).decode(buf);
        Vec3 receiver = vector(buf);
        int frequency = buf.readInt();
        String ensemble = ByteBufCodecs.stringUtf8(64).decode(buf);
        int eid = buf.readInt();
        double snr = buf.readDouble();
        double kilometers = buf.readDouble();
        boolean fm = buf.readBoolean();
        double signal = fm ? buf.readDouble() : Double.NaN;
        int count = buf.readUnsignedByte();
        if (count > MAX_TRANSMITTERS) throw new IllegalArgumentException("Invalid TII count");
        List<Transmitter> transmitters = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            transmitters.add(new Transmitter(ByteBufCodecs.stringUtf8(16).decode(buf),
                    ByteBufCodecs.stringUtf8(64).decode(buf), vector(buf), buf.readDouble(), buf.readDouble(),
                    fm ? buf.readDouble() : Double.NaN, fm ? buf.readByte() : -1));
        }
        int x = buf.readInt(), z = buf.readInt(), span = buf.readInt(), horizontalSpan = buf.readInt();
        short[] heights = new short[span == 0 ? 0 : COLUMNS * ROWS];
        for (int i = 0; i < heights.length; i++) heights[i] = buf.readShort();
        return new SyncTiiMapPayload(id, dimension, receiver, frequency, ensemble, eid, snr, kilometers,
                fm, signal, List.copyOf(transmitters), x, z, span, horizontalSpan, heights);
    }

    private static void vector(ByteBuf buf, Vec3 point) {
        buf.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    private static Vec3 vector(ByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    @Override public Type<SyncTiiMapPayload> type() { return TYPE; }
}
