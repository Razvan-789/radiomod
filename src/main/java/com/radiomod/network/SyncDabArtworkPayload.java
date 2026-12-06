package com.radiomod.network;

import com.radiomod.Radio;
import com.radiomod.signal.DabArtwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SyncDabArtworkPayload(int containerId, byte[] logo, byte[] mot, int progress, long cachedAtMillis)
        implements CustomPacketPayload {
    public static final Type<SyncDabArtworkPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_dab_artwork"));
    private static final StreamCodec<ByteBuf, byte[]> IMAGE = ByteBufCodecs.byteArray(350_000);
    public static final StreamCodec<ByteBuf, SyncDabArtworkPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SyncDabArtworkPayload::containerId,
            IMAGE, SyncDabArtworkPayload::logo, IMAGE, SyncDabArtworkPayload::mot,
            ByteBufCodecs.VAR_INT, SyncDabArtworkPayload::progress,
            ByteBufCodecs.VAR_LONG, SyncDabArtworkPayload::cachedAtMillis, SyncDabArtworkPayload::new);

    public DabArtwork.Frame frame() { return new DabArtwork.Frame(logo, mot, progress, cachedAtMillis); }
    @Override public Type<SyncDabArtworkPayload> type() { return TYPE; }
}
