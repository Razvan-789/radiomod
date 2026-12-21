package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record DabLogoPayload(int menuId, int ensemble, int service, String sid, boolean mot, byte[] png)
        implements CustomPacketPayload {
    public static final int MAX_BYTES = 128 * 1024;
    public static final Type<DabLogoPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "dab_logo_upload"));
    public static final StreamCodec<ByteBuf, DabLogoPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DabLogoPayload::menuId,
            ByteBufCodecs.VAR_INT, DabLogoPayload::ensemble,
            ByteBufCodecs.VAR_INT, DabLogoPayload::service,
            ByteBufCodecs.stringUtf8(8), DabLogoPayload::sid,
            ByteBufCodecs.BOOL, DabLogoPayload::mot,
            ByteBufCodecs.byteArray(MAX_BYTES), DabLogoPayload::png,
            DabLogoPayload::new);

    @Override public Type<DabLogoPayload> type() { return TYPE; }

    public record Result(int menuId, boolean mot, String reference) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "dab_logo_result"));
        public static final StreamCodec<ByteBuf, Result> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Result::menuId,
                ByteBufCodecs.BOOL, Result::mot,
                ByteBufCodecs.stringUtf8(80), Result::reference,
                Result::new);

        @Override public Type<Result> type() { return TYPE; }
    }
}
