package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SetSatellitePayload(int containerId, int frequency, int milliwatts, String message)
        implements CustomPacketPayload {
    public static final Type<SetSatellitePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Radio.MODID, "set_satellite"));
    public static final StreamCodec<ByteBuf, SetSatellitePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetSatellitePayload::containerId, ByteBufCodecs.VAR_INT,
            SetSatellitePayload::frequency, ByteBufCodecs.VAR_INT, SetSatellitePayload::milliwatts,
            ByteBufCodecs.stringUtf8(160), SetSatellitePayload::message, SetSatellitePayload::new);

    @Override public Type<SetSatellitePayload> type() { return TYPE; }
}
