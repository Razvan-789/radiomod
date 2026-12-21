package com.radiomod.client.screen;

import com.radiomod.menu.SatelliteTransmitterMenu;
import com.radiomod.network.SetSatellitePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

public final class SatelliteTransmitterScreen extends AbstractContainerScreen<SatelliteTransmitterMenu> {
    private EditBox frequency, power, message;
    private String error = "";

    public SatelliteTransmitterScreen(SatelliteTransmitterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 294;
        imageHeight = 154;
    }

    @Override protected void init() {
        super.init();
        frequency = input("Frequency in MHz", Double.toString(menu.initial().frequency() / 1000.0), 47, 8);
        power = input("Transmit power in milliwatts", Integer.toString(menu.initial().milliwatts()), 76, 6);
        message = input("Broadcast message", menu.initial().message(), 105, 160);
        addRenderableWidget(Button.builder(Component.literal("Apply"), button -> apply())
                .bounds(leftPos + 211, topPos + 127, 69, 18).build());
    }

    private EditBox input(String label, String value, int y, int maximum) {
        EditBox box = new EditBox(font, leftPos + 14, topPos + y, imageWidth - 28, 16, Component.literal(label));
        box.setMaxLength(maximum);
        box.setValue(value);
        box.setHint(Component.literal(label));
        return addRenderableWidget(box);
    }

    private void apply() {
        try {
            double mhz = Double.parseDouble(frequency.getValue().strip().replace(',', '.'));
            int milliwatts = Integer.parseInt(power.getValue().strip());
            if (!(mhz >= 136 && mhz <= 137) || milliwatts < 1 || milliwatts > 100_000)
                throw new NumberFormatException();
            PacketDistributor.sendToServer(new SetSatellitePayload(menu.containerId,
                    (int) Math.round(mhz * 1000), milliwatts, message.getValue()));
            onClose();
        } catch (NumberFormatException invalid) {
            error = "Use 136–137 MHz and 1–100,000 mW.";
        }
    }

    @Override protected void renderBg(GuiGraphics g, float delta, int mouseX, int mouseY) {
        TransmitterUi.frame(g, leftPos, topPos, imageWidth, imageHeight);
    }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 14, 12, TransmitterUi.TEXT, false);
        g.drawString(font, "Frequency (MHz)  ·  10 kHz channel", 14, 36, TransmitterUi.ACCENT, false);
        g.drawString(font, "Power (mW)", 14, 65, TransmitterUi.ACCENT, false);
        g.drawString(font, "Message", 14, 94, TransmitterUi.ACCENT, false);
        g.drawString(font, error.isEmpty() ? "Broadcasting disabled" : error, 14, 133,
                error.isEmpty() ? TransmitterUi.MUTED : TransmitterUi.BAD, false);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if ((frequency.isFocused() || power.isFocused() || message.isFocused())
                && minecraft.options.keyInventory.matches(key, scan)) return true;
        return super.keyPressed(key, scan, mods);
    }
}
