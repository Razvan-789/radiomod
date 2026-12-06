package com.radiomod.signal;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.item.RadioItem;
import com.radiomod.server.ServerAudioProxy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
public final class FmPlusReception {
    public record Service(TransmitterBlockEntity tx,int index,double signal,double snr) {
        public net.minecraft.nbt.CompoundTag metadata(){return tx.fmPlus.services[index];}
        public int bitrate(){return tx.fmPlus.bitrate()/tx.fmPlus.channels();}
        public String source(){return tx.fmPlus.isDataOnly() ? tx.getStreamUrl() : metadata().getString("stream");}
        public String token(){return tx.fmPlus.isDataOnly() ? ServerAudioProxy.buildProxyToken(source())
                : tx.fmPlus.opus?ServerAudioProxy.buildOpusEquivalentMp3ProxyToken(source(),bitrate()):ServerAudioProxy.buildDabProxyToken(source(),false,bitrate());}
        public String radiotext() {
            String text = switch (metadata().getString("rtmode")) {
                case "url" -> DynamicRadioTextResolver.text(metadata().getString("rturl"));
                case "icy" -> DynamicRadioTextResolver.icyText(source());
                default -> metadata().getString("rt");
            };
            return text.substring(0, Math.min(256, text.length()));
        }
        public double analogSignal(Player player) {
            return FmPlusReception.analogSignal(player, tx);
        }
    }
    public static double signal(Player p,TransmitterBlockEntity tx){
        double multipath = ReceptionEnvironment.sample(p.level(), p.position()).multipath();
        return analogSignal(p, tx) + multipath * 1.5 + tx.fmPlus.injectionDb;
    }
    public static double analogSignal(Player p, TransmitterBlockEntity tx) {
        double rf=SignalMath.calculateSignalDbuv(tx.getPowerW(),tx.getFrequencyKhz(),tx.getFrequencyKhz(),tx.hasAntennaConnected(),tx.isDirectionalEnabled(),tx.getDirectionDegrees(),Vec3.atCenterOf(tx.getBlockPos()),p.position(),SignalMath.countOverheadBlocks(p.level(),p.position()),p.isUnderWater())+tx.antennaGainToward(p.position());
        rf = MeteorScatter.signal(p.level(), tx, p.position(), tx.getFrequencyKhz(), rf, p.isUnderWater());
        return SignalMath.applyFmEnvironment(p.level(), p.position(), rf);
    }
    public static double snr(Player player, TransmitterBlockEntity tx, double signal) {
        return snr(player.level(), player.position(), player.isUnderWater(), tx, signal,
                ReceptionEnvironment.speedBlocksPerSecond(player));
    }

    public static double snr(net.minecraft.world.level.Level level, Vec3 receiver, boolean underwater,
                             TransmitterBlockEntity tx, double signal, double speed) {
        double penalty = FmPlusMobility.penaltyDb(speed, tx.fmPlus.bits());
        double noise = SignalMath.calculateNoiseFloorDbuv(receiver);
        double interference = FmSidebandInterference.digitalFloor(level, receiver, underwater, tx, noise);
        double margin = signal - interference;
        double snr = margin <= 0 ? margin : 35.0 * (1.0 - Math.exp(-margin / 25.0));
        return snr
                + Math.min(2.5, ReceptionEnvironment.sample(level, receiver).multipath() * .45)
                - penalty;
    }
    public static boolean canDecode(Player player, TransmitterBlockEntity tx, double signal, double snr) {
        return signal >= 0 && snr >= tx.fmPlus.minimumSnr()
                && FmPlusMobility.keepsLock(ReceptionEnvironment.speedBlocksPerSecond(player), tx.fmPlus.bits());
    }
    public static Service selected(Player p){
        return selected(p, true);
    }
    public static Service selected(Player p, boolean requireDecode){
        String mux=RadioItem.getDabStationMux(p);if(!mux.startsWith("FM+:"))return null;
        try{
            int freq=Integer.parseInt(mux.substring(4)),index=Integer.parseInt(RadioItem.getDabStationSid(p)); Service best=null;
            for(var pos:SignalNetwork.getTransmitters(p.level()))if(p.level().getBlockEntity(pos) instanceof TransmitterBlockEntity tx&&tx.fmPlus.enabled&&tx.getFrequencyKhz()==freq&&index>=0&&index<tx.fmPlus.channels()){
                double signal=signal(p,tx),snr=snr(p,tx,signal);
                if ((!requireDecode || canDecode(p, tx, signal, snr)) && (best == null || signal > best.signal()))
                    best = new Service(tx, index, signal, snr);
            }return best;
        }catch(NumberFormatException ignored){return null;}
    }
}
