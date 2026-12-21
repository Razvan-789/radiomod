package com.radiomod;

import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    public static final double BROADCAST_REFERENCE_KM_PER_BLOCK = 0.05;
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final double MIN_KILOMETERS_PER_BLOCK = 0.000001D;
    private static final double MAX_KILOMETERS_PER_BLOCK = 10.0D;

    public static final ModConfigSpec.DoubleValue KILOMETERS_PER_BLOCK = BUILDER
            .comment("Distance scaling between world blocks and real distance in kilometers.",
                    "Default 0.001 means 1 block = 1 meter.")
            .defineInRange("kilometersPerBlock", 0.001D, MIN_KILOMETERS_PER_BLOCK, MAX_KILOMETERS_PER_BLOCK);

    public static final ModConfigSpec.DoubleValue NOISE_FLOOR_MIN_DBUV = BUILDER
            .comment("Minimum receiver noise floor in dBuV.")
            .defineInRange("noiseFloorMinDbuv", -5.0D, -120.0D, 50.0D);

    public static final ModConfigSpec.DoubleValue NOISE_FLOOR_MAX_DBUV = BUILDER
            .comment("Maximum receiver noise floor in dBuV.")
            .defineInRange("noiseFloorMaxDbuv", -1.0D, -120.0D, 50.0D);

    public static final ModConfigSpec.IntValue MAX_AUDIO_STORAGE_MIB = BUILDER
            .comment("Maximum uploaded audio storage per player, per world, in MiB.",
                    "Existing files remain accessible if this is lowered below their current total.")
            .defineInRange("maxAudioStorageMiB", 512, 128, 16384);

    public static final ModConfigSpec.BooleanValue TERRAIN_SURVEY = BUILDER
            .comment("Survey terrain for maps and reception. Dedicated servers survey while empty. Singleplayer surveys at a reduced rate.")
            .define("terrainSurvey", true);
    public static final ModConfigSpec.IntValue TERRAIN_MAP_PORT = BUILDER
            .comment("Localhost port for the temporary terrain map. Set to 0 to disable the map.")
            .defineInRange("terrainMapPort", 28120, 0, 65535);

    static final ModConfigSpec SPEC = BUILDER.build();

    private static final ModConfigSpec.Builder CLIENT = new ModConfigSpec.Builder();
    public static final ModConfigSpec.EnumValue<Dx3Theme> DX3_THEME = CLIENT.defineEnum("dx3Theme", Dx3Theme.VIOLET);
    public static final ModConfigSpec.BooleanValue DX3_COMPACT_LIST = CLIENT.define("dx3CompactList", false);
    public static final ModConfigSpec.IntValue PORTABLE_RADIO_VOLUME = CLIENT.defineInRange("portableRadioVolume", 100, 0, 200);
    public static final ModConfigSpec.IntValue SPECTRUM_VOLUME = CLIENT.defineInRange("spectrumVolume", 100, 0, 200);
    public static final ModConfigSpec.IntValue WEB_RADIO_VOLUME = CLIENT.defineInRange("webRadioVolume", 100, 0, 200);
    public static final ModConfigSpec.ConfigValue<String> MAGIC_DAB_FAVORITES = CLIENT.define("magicDabFavorites", "");
    static final ModConfigSpec CLIENT_SPEC = CLIENT.build();

    private Config() {
    }

    public static double getKilometersPerBlock() {
        return KILOMETERS_PER_BLOCK.get();
    }

    public static double getBlocksPerKilometer() {
        return 1.0 / getKilometersPerBlock();
    }

    public static void setBlocksPerKilometer(double blocks) {
        KILOMETERS_PER_BLOCK.set(Math.clamp(1.0 / blocks, MIN_KILOMETERS_PER_BLOCK, MAX_KILOMETERS_PER_BLOCK));
        KILOMETERS_PER_BLOCK.save();
    }

    public static double getNoiseFloorMinDbuv() {
        return Math.min(NOISE_FLOOR_MIN_DBUV.get(), NOISE_FLOOR_MAX_DBUV.get());
    }

    public static double getNoiseFloorMaxDbuv() {
        return Math.max(NOISE_FLOOR_MIN_DBUV.get(), NOISE_FLOOR_MAX_DBUV.get());
    }

    public static long getMaxAudioStorageBytes() {
        return MAX_AUDIO_STORAGE_MIB.get().longValue() * 1024L * 1024L;
    }
}
