package com.radiomod.signal;

import com.radiomod.network.SyncDx3PlayerPayload;
import com.radiomod.signal.DabArtwork.HudImage;

/** Player metadata used by the DX3 pinned display after its menu closes. */
public final class Dx3PlayerState {
    private static volatile SyncDx3PlayerPayload latest;
    private static volatile long updatedAt;
    private static volatile HudImage artwork;

    private Dx3PlayerState() {
    }

    public static void update(SyncDx3PlayerPayload payload) {
        latest = payload;
        updatedAt = System.currentTimeMillis();
    }

    public static SyncDx3PlayerPayload getFresh() {
        return System.currentTimeMillis() - updatedAt <= 2500L ? latest : null;
    }

    public static void updateArtwork(int[] pixels, byte[] mot) {
        artwork = pixels == null && mot.length == 0 ? null : new HudImage(pixels, mot);
    }

    public static void clear() {
        latest = null;
        updatedAt = 0;
        artwork = null;
    }

    public static HudImage getArtwork() {
        return artwork;
    }
}
