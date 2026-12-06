package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SyncMagicDabLogoPayload(int containerId, String imageId, byte[] png)
        implements CustomPacketPayload {
    public static final Type<SyncMagicDabLogoPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_magic_dab_logo"));
    public static final StreamCodec<ByteBuf, SyncMagicDabLogoPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SyncMagicDabLogoPayload::containerId,
            ByteBufCodecs.stringUtf8(40), SyncMagicDabLogoPayload::imageId,
            ByteBufCodecs.byteArray(70_000), SyncMagicDabLogoPayload::png, SyncMagicDabLogoPayload::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
