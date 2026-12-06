package com.radiomod.network;

import com.radiomod.Radio;
import com.radiomod.signal.DabArtwork.HudImage;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SyncDx3LogoPayload(int containerId, int[] pixels, byte[] mot) implements CustomPacketPayload {
    public static final Type<SyncDx3LogoPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_dx3_logo"));
    public static final StreamCodec<ByteBuf, SyncDx3LogoPayload> STREAM_CODEC = StreamCodec.of(
            SyncDx3LogoPayload::write, SyncDx3LogoPayload::read);
    private static final java.util.Map<net.minecraft.server.level.ServerPlayer, HudImage> HUD_LOGOS =
            new java.util.WeakHashMap<>();
    private static final StreamCodec<ByteBuf, byte[]> MOT_IMAGE = ByteBufCodecs.byteArray(350_000);
    private static final byte[] NO_MOT = new byte[0];
    private static final int PIXELS = 64 * 64;

    public SyncDx3LogoPayload(int containerId, int[] pixels) {
        this(containerId, pixels, NO_MOT);
    }

    public static void clearHud(net.minecraft.server.level.ServerPlayer player) {
        HUD_LOGOS.remove(player);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new SyncDx3LogoPayload(0, null));
    }

    public static void syncHud(net.minecraft.server.level.ServerPlayer player, HudImage image) {
        if (java.util.Objects.equals(HUD_LOGOS.get(player), image)) return;
        if (image == null) HUD_LOGOS.remove(player);
        else HUD_LOGOS.put(player, image);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new SyncDx3LogoPayload(0, image == null ? null : image.pixels(), image == null || !image.slideshow() ? NO_MOT : image.mot()));
    }

    private static void write(ByteBuf buffer, SyncDx3LogoPayload payload) {
        buffer.writeInt(payload.containerId);
        MOT_IMAGE.encode(buffer, payload.mot);
        buffer.writeBoolean(payload.pixels != null && payload.pixels.length == PIXELS);
        if (payload.pixels != null && payload.pixels.length == PIXELS) {
            for (int pixel : payload.pixels) {
                buffer.writeInt(pixel);
            }
        }
    }

    private static SyncDx3LogoPayload read(ByteBuf buffer) {
        int id = buffer.readInt();
        byte[] mot = MOT_IMAGE.decode(buffer);
        if (!buffer.readBoolean()) {
            return new SyncDx3LogoPayload(id, null, mot);
        }
        int[] pixels = new int[PIXELS];
        for (int index = 0; index < PIXELS; index++) {
            pixels[index] = buffer.readInt();
        }
        return new SyncDx3LogoPayload(id, pixels, mot);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
