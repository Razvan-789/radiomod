package com.radiomod.network;

import com.google.gson.Gson;
import com.radiomod.Radio;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SyncMagicDabPayload(int containerId, View view, byte[] mot)
        implements CustomPacketPayload {
    public record View(int channel, String ensemble, String eid, String sid, String serviceName, String dls,
                       String stream, String source, boolean connected, double rf, double snr, double noise,
                       int spiRate, int spiUnits, String spiProtection, int ping, int viewers, long decodedAt,
                       List<Service> services, List<Carrier> carriers, List<Tii> tii, double[] history,
                       List<String> alternatives, String country, int overhead, int motProgress,
                       int scanningChannel, List<ScanResult> scanResults, List<ScanChange> scanChanges,
                       List<String> favourites) {}
    public record ScanResult(int channel, String eid, String ensemble, int serviceCount, double snr,
                             List<String> tii, long seenAt) {}
    public record ScanChange(int channel, String description, long at) {}
    public record Service(String key, String sid, String name, String ensemble, int channel, String dls,
                          String pty, String language, int bitrate, int audio, int pad, String codec,
                          String protection, int start, int units, int subchannel, String applications,
                          boolean locked, double snr, String logo, String encoding) {
        public Service withReception(boolean locked, double snr, String dls) {
            return new Service(key, sid, name, ensemble, channel, dls, pty, language, bitrate, audio, pad,
                    codec, protection, start, units, subchannel, applications, locked, snr, logo, encoding);
        }
    }
    public record Carrier(int frequency, double level) {}
    public record Tii(String code, double relativeDb) {}

    private static final Gson JSON = new Gson();
    private static final StreamCodec<ByteBuf, String> VIEW = ByteBufCodecs.stringUtf8(1_000_000);
    private static final StreamCodec<ByteBuf, byte[]> ART = ByteBufCodecs.byteArray(350_000);
    public static final Type<SyncMagicDabPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Radio.MODID, "sync_magic_dab"));
    public static final StreamCodec<ByteBuf, SyncMagicDabPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeInt(payload.containerId);
                VIEW.encode(buffer, JSON.toJson(payload.view));
                ART.encode(buffer, payload.mot);
            },
            buffer -> new SyncMagicDabPayload(buffer.readInt(), JSON.fromJson(VIEW.decode(buffer), View.class),
                    ART.decode(buffer)));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
