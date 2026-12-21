package com.radiomod.blockentity;

import com.radiomod.Radio;
import com.radiomod.signal.SatelliteReception;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class SatelliteTransmitterBlockEntity extends BlockEntity {
    private int frequency = 136_500;
    private int milliwatts = 1_000;
    private String message = "";
    private BlockPos antenna;

    public SatelliteTransmitterBlockEntity(BlockPos pos, BlockState state) {
        super(Radio.SATELLITE_TRANSMITTER_ENTITY.get(), pos, state);
    }

    public int frequency() { return frequency; }
    public int milliwatts() { return milliwatts; }
    public String message() { return message; }
    public BlockPos antenna() { return antenna; }

    public void configure(int frequency, int milliwatts, String message) {
        this.frequency = Math.clamp(frequency, SatelliteReception.MIN_KHZ, SatelliteReception.MAX_KHZ);
        this.milliwatts = Math.clamp(milliwatts, 1, 100_000);
        this.message = message.substring(0, Math.min(160, message.length()));
        setChanged();
    }

    public void setAntenna(BlockPos pos) {
        antenna = pos == null ? null : pos.immutable();
        setChanged();
    }



    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Frequency", frequency);
        tag.putInt("Milliwatts", milliwatts);
        tag.putString("Message", message);
        AntennaLink.save(tag, "Antenna", this, antenna);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        frequency = Math.clamp(tag.getInt("Frequency"), SatelliteReception.MIN_KHZ, SatelliteReception.MAX_KHZ);
        milliwatts = Math.clamp(tag.getInt("Milliwatts"), 1, 100_000);
        String saved = tag.getString("Message");
        message = saved.substring(0, Math.min(160, saved.length()));
        antenna = AntennaLink.load(tag, "Antenna", getBlockPos());
    }
}
