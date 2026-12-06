package com.radiomod.client;

import com.radiomod.client.screen.SpectrumAnalyserScreen;
import com.radiomod.client.screen.WebTabletScreen;
import com.radiomod.client.screen.MagicDabScreen;
import com.radiomod.network.SyncSpectrumPayload;
import com.radiomod.signal.SpectrumAnalyserState;
import net.minecraft.client.Minecraft;

/** Owns analyser playback while its screen is open or its FM/DAB receiver remains in inventory. */
public final class SpectrumAnalyserAudio {
    private SpectrumAnalyserAudio() { }

    public static boolean ownsBackgroundAudio(Minecraft minecraft) {
        if (minecraft.player == null || (minecraft.screen instanceof WebTabletScreen || minecraft.screen instanceof MagicDabScreen)) return false;
        SyncSpectrumPayload sample = SpectrumAnalyserState.freshClient();
        return sample != null && (sample.band() == 0 || sample.band() == 1)
                && SpectrumAnalyserState.hasAnalyser(minecraft.player);
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.screen instanceof SpectrumAnalyserScreen
                || (minecraft.screen instanceof WebTabletScreen || minecraft.screen instanceof MagicDabScreen)) return;
        if (!ownsBackgroundAudio(minecraft)) {
            WebTabletAudio.get().stop();
            return;
        }
        playScreen(minecraft, SpectrumAnalyserState.freshClient());
    }

    public static void playScreen(Minecraft minecraft, SyncSpectrumPayload sample) {
        if (sample == null) {
            WebTabletAudio.get().stop();
        } else if (sample.digitalAudio()) {
            if (sample.signalPresent() && !sample.audioUrl().isBlank())
                WebTabletAudio.get().play(minecraft, true, true, sample.tunedSignalTenths() / 10.0,
                        sample.snrTenths() / 10.0, sample.audioUrl(), sample.sourceUrl());
            else if (!sample.signalPresent() && sample.band() != 0)
                WebTabletAudio.get().play(minecraft, false, false, 0, 0, "", "");
            else WebTabletAudio.get().stop();
        } else if (sample.band() == 0) {
            playFm(minecraft, sample);
        } else {
            WebTabletAudio.get().stop();
        }
    }

    private static void playFm(Minecraft minecraft, SyncSpectrumPayload sample) {
        if (sample == null) return;
        boolean playable = sample.signalPresent() && !sample.audioUrl().isBlank();
        double strength = sample.tunedSignalTenths() / 10.0;
        var mix = com.radiomod.signal.FmAudioProfile.sample(playable, strength, sample.snrTenths() / 10.0,
                sample.bandwidthKhz(), sample.multipathTenths() / 10.0);
        WebTabletAudio.get().playProfile(minecraft, playable, sample.audioUrl(), sample.sourceUrl(), mix);
    }
}
