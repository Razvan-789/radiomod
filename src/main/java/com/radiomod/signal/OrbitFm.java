package com.radiomod.signal;

import com.radiomod.Radio;
import com.radiomod.blockentity.AntennaBlockEntity;
import com.radiomod.blockentity.DirectionalAntennaBlockEntity;
import com.radiomod.blockentity.LoopAntennaBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.blockentity.YagiAntennaBlockEntity;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** Keeps orbital broadcasts available from their last saved positions. */
public final class OrbitFm extends SavedData {
    static final ResourceKey<Level> ORBIT = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("karman", "orbit"));
    static final int DEFAULT_ENTRY_Y = 1_000;
    private final Map<UUID, Broadcast> broadcasts = new LinkedHashMap<>();
    private List<Broadcast> cachedBroadcasts = List.of();
    private Object observedContainer;
    private boolean unavailable;

    private OrbitFm() {}

    public static boolean enabled() { return ModList.get().isLoaded("karman"); }

    public static boolean isOrbit(Level level) { return level.dimension().equals(ORBIT) && enabled(); }

    static int entryY() {
        if (enabled() && KarmanConfigAccess.ENTRY_Y != null) {
            try {
                return (int) KarmanConfigAccess.ENTRY_Y.invoke(null);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Older Karman versions may not expose the configured height.
            }
        }
        return DEFAULT_ENTRY_Y;
    }

    private static final class KarmanConfigAccess {
        private static final Method ENTRY_Y = findEntryY();

        private static Method findEntryY() {
            try {
                return Class.forName("ro.lucasbele.karman.KarmanConfig").getMethod("orbitEntryY");
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }

    public static boolean avoidsChunkTickets(Level level, BlockPos pos) {
        return enabled() && (level.dimension().equals(ORBIT) || MovingRadioPositions.isOnContraption(level, pos));
    }

    private static OrbitFm get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(OrbitFm::new, OrbitFm::load), "radio_orbit_fm");
    }

    public static List<? extends TransmitterBlockEntity> broadcasts(Level level) {
        return List.of();
    }

    private void refreshStationary(ServerLevel orbit) {
        for (BlockPos pos : SignalNetwork.getTransmitters(orbit)) {
            if (MovingRadioPositions.isOnContraption(orbit, pos)) continue;
            var chunk = orbit.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null || !(chunk.getBlockEntities().get(pos) instanceof TransmitterBlockEntity tx)) continue;
            BlockPos antennaPos = tx.getAntennaPos();
            var antennaChunk = antennaPos == null ? null
                    : orbit.getChunkSource().getChunkNow(antennaPos.getX() >> 4, antennaPos.getZ() >> 4);
            var linked = antennaChunk == null ? null : antennaChunk.getBlockEntities().get(antennaPos);
            saveBroadcast(orbit, tx, linked instanceof AntennaBlockEntity antenna ? antenna : null,
                    null, antennaChunk != null);
        }
    }

    private void refresh(ServerLevel orbit, Object container) {
        try {
            for (Object subLevel : MovingRadioPositions.loadedSubLevels(container)) refreshPlot(orbit, subLevel);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            unavailable = true;
            Radio.LOGGER.warn("Karman orbital FM live tracking unavailable", failure);
        }
    }

    private void onPlotRemoved(ServerLevel orbit, Object subLevel, boolean unloading) {
        try {
            if (unloading) refreshPlot(orbit, subLevel);
            else removePlot(MovingRadioPositions.subLevelId(subLevel));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Radio.LOGGER.warn("Could not update orbital FM on Sable plot removal", failure);
        }
    }

    private void refreshPlot(ServerLevel orbit, Object subLevel) throws ReflectiveOperationException {
        UUID plot = MovingRadioPositions.subLevelId(subLevel);
        var chunks = MovingRadioPositions.loadedChunks(subLevel);
        Map<BlockPos, AntennaBlockEntity> antennas = new HashMap<>();
        var loadedPositions = new HashSet<Long>();
        List<TransmitterBlockEntity> transmitters = new ArrayList<>();
        for (var chunk : chunks) {
            loadedPositions.add(chunk.getPos().toLong());
            for (var entity : chunk.getBlockEntities().values()) {
                if (entity.isRemoved()) continue;
                if (entity instanceof TransmitterBlockEntity fm) transmitters.add(fm);
                if (entity instanceof AntennaBlockEntity antenna) antennas.put(antenna.getBlockPos(), antenna);
            }
        }
        for (TransmitterBlockEntity tx : transmitters) {
            BlockPos antennaPos = tx.getAntennaPos();
            saveBroadcast(orbit, tx, antennas.get(antennaPos), plot, antennaPos != null
                    && loadedPositions.contains(ChunkPos.asLong(antennaPos)));
        }
    }

    private void saveBroadcast(ServerLevel orbit, TransmitterBlockEntity tx, AntennaBlockEntity antenna,
                               UUID plot, boolean antennaChunkLoaded) {
        UUID id = tx.orbitalBroadcastId();
        Broadcast previous = broadcasts.get(id);
        if (!antennaChunkLoaded && antenna == null && tx.getAntennaPos() != null
                && previous != null && previous.hasAntennaConnected()
                && (plot == null || MovingRadioPositions.shareContraption(orbit, tx.getBlockPos(), tx.getAntennaPos()))) return;
        boolean connected = antenna != null && !antenna.isRemoved() && !(antenna instanceof LoopAntennaBlockEntity)
                && !(antenna instanceof YagiAntennaBlockEntity) && tx.getBlockPos().equals(antenna.getLinkedTransmitterPos());
        Vec3 center = Vec3.atCenterOf(connected ? antenna.getBlockPos() : tx.getBlockPos());
        Vec3 origin = plot == null ? center : MovingRadioPositions.world(orbit, center);
        if (!Double.isFinite(origin.lengthSqr()) || plot != null && origin.equals(center)) return;
        Vec3 east = plot == null ? new Vec3(1, 0, 0)
                : MovingRadioPositions.world(orbit, center.add(1, 0, 0)).subtract(origin);
        Vec3 south = plot == null ? new Vec3(0, 0, 1)
                : MovingRadioPositions.world(orbit, center.add(0, 0, 1)).subtract(origin);
        int[] gains = new int[0];
        if (connected && antenna instanceof DirectionalAntennaBlockEntity directional) {
            gains = new int[DirectionalAntennaBlockEntity.SECTORS];
            for (int i = 0; i < gains.length; i++) gains[i] = directional.gainAt(i);
        }
        CompoundTag settings = tx.saveWithoutMetadata(orbit.registryAccess());
        settings.remove("FmPlus");
        settings.remove("AntennaPos");
        settings.remove("AntennaPosOffset");
        settings.remove("AntennaPosFull");
        settings.remove("OrbitalBroadcastId");
        var snapshot = new CompoundTag();
        snapshot.putUUID("Id", id);
        if (plot != null) snapshot.putUUID("Plot", plot);
        putVector(snapshot, "Position", origin);
        putVector(snapshot, "East", east);
        putVector(snapshot, "South", south);
        snapshot.putBoolean("Antenna", connected);
        snapshot.putIntArray("Gains", gains);
        snapshot.put("Settings", settings);
        if (previous == null || !snapshot.equals(previous.data)) {
            broadcasts.put(id, new Broadcast(snapshot, orbit.registryAccess()));
            changed();
        }
    }

    private void removePlot(UUID plot) {
        if (broadcasts.values().removeIf(tx -> plot.equals(tx.plot))) changed();
    }

    public static void removeBroadcast(Level level, UUID id) {
        if (id == null || !(level instanceof ServerLevel serverLevel) || !enabled()) return;
        OrbitFm state = get(serverLevel.getServer());
        if (state.broadcasts.remove(id) != null) state.changed();
    }

    private static OrbitFm load(CompoundTag tag, HolderLookup.Provider registries) {
        OrbitFm state = new OrbitFm();
        for (Tag entry : tag.getList("Transmitters", Tag.TAG_COMPOUND)) {
            CompoundTag data = (CompoundTag) entry;
            if (data.hasUUID("Id")) {
                Broadcast broadcast = new Broadcast(data, registries);
                state.broadcasts.put(broadcast.id, broadcast);
            }
        }
        state.cachedBroadcasts = null;
        return state;
    }

    private void changed() {
        cachedBroadcasts = null;
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        for (Broadcast broadcast : broadcasts.values()) entries.add(broadcast.data.copy());
        tag.put("Transmitters", entries);
        return tag;
    }

    private static void putVector(CompoundTag tag, String name, Vec3 point) {
        var vector = new CompoundTag();
        vector.putDouble("X", point.x);
        vector.putDouble("Y", point.y);
        vector.putDouble("Z", point.z);
        tag.put(name, vector);
    }

    private static Vec3 vector(CompoundTag tag, String name) {
        CompoundTag vector = tag.getCompound(name);
        return new Vec3(vector.getDouble("X"), vector.getDouble("Y"), vector.getDouble("Z"));
    }

    /** Detached and never inserted in a level. Reuses the transmitter's RDS and stream settings. */
    static final class Broadcast extends TransmitterBlockEntity {
        private final CompoundTag data;
        private final UUID id, plot;
        final Vec3 position;
        private final Vec3 east, south;
        private final int[] gains;

        Broadcast(CompoundTag data, HolderLookup.Provider registries) {
            super(BlockPos.containing(vector(data, "Position")), Radio.TRANSMITTER_BLOCK.get().defaultBlockState());
            this.data = data;
            id = data.getUUID("Id");
            plot = data.hasUUID("Plot") ? data.getUUID("Plot") : null;
            position = vector(data, "Position");
            east = vector(data, "East");
            south = vector(data, "South");
            gains = data.getIntArray("Gains");
            loadAdditional(data.getCompound("Settings"), registries);
        }

        @Override public boolean hasAntennaConnected() { return data.getBoolean("Antenna"); }

        @Override public double antennaGainToward(Vec3 receiver) {
            if (gains.length != DirectionalAntennaBlockEntity.SECTORS) return 0;
            Vec3 delta = receiver.subtract(position);
            return DirectionalAntennaBlockEntity.interpolateGain(gains, delta.dot(east), delta.dot(south));
        }

        UUID id() { return id; }

        Vec3 localTarget(Vec3 receiver) {
            Vec3 delta = receiver.subtract(position);
            return position.add(delta.dot(east), 0, delta.dot(south));
        }
    }
}
