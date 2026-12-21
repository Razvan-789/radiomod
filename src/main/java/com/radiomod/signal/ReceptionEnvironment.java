package com.radiomod.signal;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Small, cached receiver-site survey. Only already-loaded chunks are inspected. */
public final class ReceptionEnvironment {
    public record Sample(double multipath) { }
    private static final int[][] OFFSETS = {{0, 0}, {16, 0}, {-16, 0}, {0, 16}, {0, -16}};
    private static final Map<Level, Cache> CACHE = new WeakHashMap<>();
    private static final Map<Player, Motion> MOTION = new WeakHashMap<>();

    private ReceptionEnvironment() { }

    public static synchronized Sample sample(Level level, Vec3 receiver) {
        if (OrbitFm.isOrbit(level)) return new Sample(4.5);
        BlockPos pos = BlockPos.containing(receiver);
        Cache cache = CACHE.computeIfAbsent(level, ignored -> new Cache());
        long period = level.getGameTime() / 10;
        if (cache.period != period) {
            cache.period = period;
            cache.samples.clear();
        }
        return cache.samples.computeIfAbsent(pos.asLong(), ignored -> inspect(level, pos));
    }

    public static synchronized double speedBlocksPerSecond(Player player) {
        Entity moving = player.getVehicle() == null ? player : player.getVehicle();
        double velocity = moving.getDeltaMovement().length() * 20.0;
        Vec3 position = MovingRadioPositions.world(player.level(), player.position());
        long tick = player.level().getGameTime();
        Motion previous = MOTION.get(player);
        if (previous != null && tick == previous.tick) return Math.max(velocity, previous.speed);
        double displacement = previous != null && tick > previous.tick && tick - previous.tick <= 20
                ? position.distanceTo(previous.position) * 20.0 / (tick - previous.tick) : 0;
        double speed = Math.max(velocity, displacement);
        MOTION.put(player, new Motion(tick, position, speed));
        return speed;
    }

    private static Sample inspect(Level level, BlockPos receiver) {
        double mountain = 0, forest = 0, weight = 0;
        for (int[] offset : OFFSETS) {
            BlockPos point = receiver.offset(offset[0], 0, offset[1]);
            if (!level.hasChunkAt(point)) continue;
            String biome = level.getBiome(point).unwrapKey()
                    .map(key -> key.location().getPath().toLowerCase(Locale.ROOT)).orElse("");
            double w = offset[0] == 0 && offset[1] == 0 ? 2 : 1;
            weight += w;
            if (biome.contains("mountain") || biome.contains("peak") || biome.contains("slope")
                    || biome.contains("highland") || biome.contains("windswept") || biome.contains("grove"))
                mountain += w;
            if (biome.contains("forest") || biome.contains("woods") || biome.contains("taiga")
                    || biome.contains("jungle")) forest += w;
        }
        // Mountain-side reflections fade above the peaks. Forests have a smaller effect.
        double altitude = receiver.getY() >= 270 ? 0 : Math.clamp((270 - receiver.getY()) / 50.0, 0, 1);
        double multipath = weight == 0 ? 0 : altitude * (5.0 * mountain / weight + 1.5 * forest / weight);

        return new Sample(multipath);
    }

    private static final class Cache {
        private long period = Long.MIN_VALUE;
        private final Map<Long, Sample> samples = new HashMap<>();
    }

    private record Motion(long tick, Vec3 position, double speed) { }
}
