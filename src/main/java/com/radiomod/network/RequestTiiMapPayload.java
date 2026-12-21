package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record RequestTiiMapPayload(int containerId, int x, int z, int span, int aspect) implements CustomPacketPayload {
    public static final int PINNED_HUD = -1;
    public static final Type<RequestTiiMapPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "request_tii_map"));
    public static final StreamCodec<ByteBuf, RequestTiiMapPayload> STREAM_CODEC = StreamCodec.of(
            (buf, data) -> {
                buf.writeInt(data.containerId);
                buf.writeInt(data.x);
                buf.writeInt(data.z);
                buf.writeInt(data.span);
                buf.writeShort(data.aspect);
            }, buf -> new RequestTiiMapPayload(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readUnsignedShort()));

    public boolean validViewport() {
        return aspect >= 1024 && aspect <= 4096 && (span == -1 || span == 0 || span >= SyncTiiMapPayload.MIN_SPAN && span <= SyncTiiMapPayload.MAX_SPAN
                && Math.abs((long) x) <= 30_100_000 && Math.abs((long) z) <= 30_100_000);
    }

    @Override public Type<RequestTiiMapPayload> type() { return TYPE; }
}
