package com.radiomod.network;

import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SyncDabTiiEditorPayload(int containerId, UUID mux, List<Transmitter> transmitters, String status)
        implements CustomPacketPayload {
    public static final int MAX_TRANSMITTERS = 4096;
    public record Transmitter(BlockPos pos, String site, int frequencyKhz, String code) { }

    public static final Type<SyncDabTiiEditorPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_dab_tii_editor"));
    public static final StreamCodec<ByteBuf, SyncDabTiiEditorPayload> CODEC = StreamCodec.of(
            (buf, data) -> {
                buf.writeInt(data.containerId);
                buf.writeLong(data.mux.getMostSignificantBits());
                buf.writeLong(data.mux.getLeastSignificantBits());
                ByteBufCodecs.stringUtf8(96).encode(buf, data.status);
                buf.writeShort(data.transmitters.size());
                for (Transmitter tx : data.transmitters) {
                    buf.writeLong(tx.pos.asLong()).writeInt(tx.frequencyKhz);
                    ByteBufCodecs.stringUtf8(64).encode(buf, tx.site);
                    ByteBufCodecs.stringUtf8(4).encode(buf, tx.code);
                }
            }, buf -> {
                int id = buf.readInt();
                UUID mux = new UUID(buf.readLong(), buf.readLong());
                String status = ByteBufCodecs.stringUtf8(96).decode(buf);
                int count = buf.readUnsignedShort();
                if (count > MAX_TRANSMITTERS) throw new IllegalArgumentException("Invalid transmitter count");
                var transmitters = new ArrayList<Transmitter>(count);
                for (int i = 0; i < count; i++) {
                    var pos = BlockPos.of(buf.readLong());
                    int frequency = buf.readInt();
                    transmitters.add(new Transmitter(pos, ByteBufCodecs.stringUtf8(64).decode(buf), frequency,
                            ByteBufCodecs.stringUtf8(4).decode(buf)));
                }
                return new SyncDabTiiEditorPayload(id, mux, List.copyOf(transmitters), status);
            });

    @Override public Type<SyncDabTiiEditorPayload> type() { return TYPE; }
}
