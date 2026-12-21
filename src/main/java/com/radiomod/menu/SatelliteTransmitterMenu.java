package com.radiomod.menu;

import com.radiomod.Radio;
import com.radiomod.blockentity.SatelliteTransmitterBlockEntity;
import com.radiomod.signal.MovingRadioPositions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

public final class SatelliteTransmitterMenu extends AbstractContainerMenu {
    public record Config(int frequency, int milliwatts, String message) { }

    private final BlockPos pos;
    private final Config initial;

    public SatelliteTransmitterMenu(int id, Inventory inventory, BlockPos pos, Config initial) {
        super(Radio.SATELLITE_TRANSMITTER_MENU.get(), id);
        this.pos = pos;
        this.initial = initial;
    }

    public Config initial() { return initial; }

    public void configure(Player player, int frequency, int milliwatts, String text) {
        if (stillValid(player) && player.level().getBlockEntity(pos) instanceof SatelliteTransmitterBlockEntity tx)
            tx.configure(frequency, milliwatts, text);
    }

    @Override public boolean stillValid(Player player) {
        return player.level().getBlockEntity(pos) instanceof SatelliteTransmitterBlockEntity
                && MovingRadioPositions.world(player.level(), player.position())
                .distanceToSqr(MovingRadioPositions.world(player.level(), pos)) <= 64;
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
}
