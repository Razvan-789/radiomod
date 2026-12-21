package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SyncAudioImportPayload(boolean active, int percentage, String status) implements CustomPacketPayload {
    public static final Type<SyncAudioImportPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_audio_import"));
    public static final StreamCodec<ByteBuf, SyncAudioImportPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, SyncAudioImportPayload::active,
            ByteBufCodecs.INT, SyncAudioImportPayload::percentage,
            ByteBufCodecs.stringUtf8(256), SyncAudioImportPayload::status,
            SyncAudioImportPayload::new);

    @Override public Type<SyncAudioImportPayload> type() { return TYPE; }
}
