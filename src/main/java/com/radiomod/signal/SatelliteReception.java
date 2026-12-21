package com.radiomod.signal;

import com.radiomod.Radio;
import com.radiomod.blockentity.AntennaBlockEntity;
import com.radiomod.blockentity.WebserverBlockEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

public final class SatelliteReception {
    public static final int MIN_KHZ = 136_000;
    public static final int MAX_KHZ = 137_000;
    public static final int BANDWIDTH_KHZ = 10;
    private SatelliteReception() { }

    public static boolean dishLinked(WebserverBlockEntity laptop) {
        return laptop != null && loaded(laptop.getLevel(), laptop.antennaPos()) instanceof AntennaBlockEntity antenna
                && antenna.getBlockState().is(Radio.SATELLITE_DISH_BLOCK.get())
                && laptop.getBlockPos().equals(antenna.getLinkedTransmitterPos());
    }

    public static List<Reading> receive(ServerLevel receiverLevel, Vec3 receiver, boolean dish, int overhead) {
        return List.of();
    }

    private static BlockEntity loaded(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server) || pos == null) return null;
        if (MovingRadioPositions.isOnContraption(level, pos)) return level.getBlockEntity(pos);
        var chunk = server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockEntities().get(pos);
    }

    public record Reading(int frequency, double signal, String text) { }
}
