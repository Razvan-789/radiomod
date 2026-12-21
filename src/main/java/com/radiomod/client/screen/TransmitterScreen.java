package com.radiomod.client.screen;

import com.radiomod.menu.TransmitterMenu;
import java.util.List;
import com.radiomod.network.SetFmRdsConfigPayload;
import com.radiomod.signal.DynamicRadioTextResolver;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public class TransmitterScreen extends DashboardConfigScreen<TransmitterMenu> {
    private EditBox frequencyInput;
    private EditBox powerInput;
    private EditBox streamUrlInput;
    private Button directionalButton;
    private String lastFrequencyText;
    private String lastPowerText;
    private String lastStreamUrl;

    public TransmitterScreen(TransmitterMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageWidth = 380;
        imageHeight = 258;
    }

    @Override
    protected void init() {
        imageWidth = Math.min(380, Math.max(300, width - 12));
        super.init();
        int left = leftPos;
        int top = topPos;
        int applyX = left + imageWidth - 68;
        int inputWidth = imageWidth - 228;
        control(Component.literal("Close"), button -> onClose(), left + imageWidth - 29, top + 8,
                18, 18, "", "Close the transmitter settings.").setMessage(Component.literal("×"));
        control(Component.literal("Station ▾"), button -> openStationMenu(button),
                left + imageWidth - 130, top + 7, 94, 20, "♫",
                "Open station identification, presets, or digital broadcast settings.");
        control(Component.literal("−10 kHz"), button -> sendButton(TransmitterMenu.BUTTON_FREQUENCY_DOWN),
                left + 16, top + 78, 64, 20, "", "Lower the broadcast frequency by 10 kHz.");
        control(Component.literal("+10 kHz"), button -> sendButton(TransmitterMenu.BUTTON_FREQUENCY_UP),
                left + 84, top + 78, 64, 20, "", "Raise the broadcast frequency by 10 kHz.");

        frequencyInput = new EditBox(font, left + 152, top + 80, inputWidth, 16, Component.translatable("screen.radio.frequency_input"));
        frequencyInput.setFilter(this::isNumericInput);
        frequencyInput.setHint(Component.literal("kHz (65000–108000)"));
        frequencyInput.setValue(Integer.toString(menu.getFrequencyKhz()));
        frequencyInput.setTooltip(Tooltip.create(Component.literal(
                "Enter the frequency listeners should tune to, in kHz. For example, 101500 is 101.5 MHz.")));
        addRenderableWidget(frequencyInput);
        control(Component.literal("Apply"), button -> applyFrequencyInput(), applyX, top + 78, 52, 20, "",
                "Save the entered frequency.");
        control(Component.literal("−1 W"), button -> sendButton(TransmitterMenu.BUTTON_POWER_DOWN),
                left + 16, top + 126, 64, 20, "", "Lower transmit power by one watt.");
        control(Component.literal("+1 W"), button -> sendButton(TransmitterMenu.BUTTON_POWER_UP),
                left + 84, top + 126, 64, 20, "", "Raise transmit power by one watt.");

        powerInput = new EditBox(font, left + 152, top + 128, inputWidth, 16, Component.translatable("screen.radio.power_input"));
        powerInput.setFilter(this::isNumericInput);
        powerInput.setHint(Component.literal("Power in W"));
        powerInput.setTooltip(Tooltip.create(Component.literal(
                "Power in watts. Higher power generally makes the station stronger and extends its range.")));
        powerInput.setValue(Integer.toString(menu.getPowerW()));
        addRenderableWidget(powerInput);
        control(Component.literal("Apply"), button -> applyPowerInput(), applyX, top + 126, 52, 20, "",
                "Save the entered transmit power.");
        control(Component.literal("RDS settings"), button -> openRdsConfig(), left + 16, top + 230, 136, 20,
                "≡", "Configure the station name, radio text, station ID and alternate frequencies sent to compatible FM radios.");
        directionalButton = control(directionalityLabel(), button -> sendButton(TransmitterMenu.BUTTON_DIRECTIONAL_TOGGLE),
                left + 160, top + 230, imageWidth - 176, 20, "➤",
                "Focus the broadcast in the configured direction. Turn this off to transmit in all directions.");

        streamUrlInput = new EditBox(font, left + 16, top + 176, imageWidth - 92, 16, Component.translatable("screen.radio.stream_url"));
        streamUrlInput.setHint(Component.translatable("screen.radio.stream_url_hint"));
        streamUrlInput.setMaxLength(1024);
        streamUrlInput.setTooltip(Tooltip.create(Component.literal(
                "Enter a direct audio stream URL. To use a recording or playlist instead, open Audio.")));
        streamUrlInput.setValue(menu.getStreamUrl());
        addRenderableWidget(streamUrlInput);
        control(Component.literal("Apply"), button -> applyStreamUrlInput(), applyX, top + 174, 52, 20, "",
                "Save the audio source listeners will hear.");
        control(Component.literal("Audio ▾"), this::openAudioMenu, left + 16, top + 204, 112, 20, "♫",
                "Choose a saved recording or playlist, reuse a past stream, or share the stream across the station network.");
        lastFrequencyText = frequencyInput.getValue();
        lastPowerText = powerInput.getValue();
        lastStreamUrl = streamUrlInput.getValue();
    }

    private void openStationMenu(Button button) {
        var entries = List.of(
                new DashboardControls.Choice("Presets", "Save or recall station settings without changing frequency or power."),
                new DashboardControls.Choice("Site name", "Name this transmitter site for the registry, webserver and map."),
                new DashboardControls.Choice("FM+ / eFM+", menu.fmPlus().enabled
                        ? "Configure digital sidebands and their audio services."
                        : "Install an FM+ or eFM+ upgrade item on the transmitter to use this option."));
        dropdown.toggle(button, entries, -1, width, height, index -> {
            saveStreamIfEdited();
            switch (index) {
                case 0 -> openPresets();
                case 1 -> minecraft.setScreen(new SiteNameScreen(this, menu.containerId));
                case 2 -> {
                    if (menu.fmPlus().enabled) minecraft.setScreen(new FmPlusScreen(this, menu));
                }
            }
        });
    }

    private void openAudioMenu(Button button) {
        var entries = List.of(
                new DashboardControls.Choice("Audio library", "Broadcast a song or playlist saved with a Recorder."),
                new DashboardControls.Choice("Stream history", "Reuse a stream URL previously configured for a station."),
                new DashboardControls.Choice("Sync stream", "Use the most common audio stream across transmitters with the same RDS PI code."));
        dropdown.toggle(button, entries, -1, width, height, index -> {
            saveStreamIfEdited();
            switch (index) {
                case 0 -> minecraft.setScreen(new AudioLibraryScreen(this, menu.containerId, false));
                case 1 -> minecraft.setScreen(new StreamHistoryScreen(this, menu.containerId, url -> {
                    streamUrlInput.setValue(url);
                    applyStreamUrlInput();
                }));
                case 2 -> PacketDistributor.sendToServer(new SetFmRdsConfigPayload(menu.containerId, "sync_stream_network", ""));
            }
        });
    }

    private void sendButton(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        DashboardControls.frame(guiGraphics, leftPos, topPos, imageWidth, imageHeight);
        DashboardControls.panel(guiGraphics, leftPos + 12, topPos + 58, imageWidth - 24, 44);
        DashboardControls.panel(guiGraphics, leftPos + 12, topPos + 106, imageWidth - 24, 44);
        DashboardControls.panel(guiGraphics, leftPos + 12, topPos + 154, imageWidth - 24, 44);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawString(font, imageWidth < 350 ? "FM TX" : "FM TRANSMITTER", 13, 13, DashboardControls.TEXT, false);
        TransmitterUi.status(guiGraphics, font,
                menu.hasAntennaConnected() ? "Antenna OK" : "No antenna", 16, 38,
                menu.hasAntennaConnected());
        TransmitterUi.status(guiGraphics, font, menu.isRdsEnabled() ? "RDS on" : "RDS off",
                imageWidth - 88, 38, menu.isRdsEnabled());
        drawCardLabel(guiGraphics, "FREQUENCY", String.format(java.util.Locale.ROOT,
                "%.3f MHz", menu.getFrequencyKhz() / 1000.0), 63);
        drawCardLabel(guiGraphics, "TRANSMIT POWER", menu.getPowerW() + " W", 111);
        drawCardLabel(guiGraphics, "AUDIO SOURCE", DynamicRadioTextResolver.icyStatus(streamUrlInput.getValue()), 159);
    }

    private void drawCardLabel(GuiGraphics graphics, String label, String value, int y) {
        graphics.drawString(font, label, 16, y, DashboardControls.BLUE, false);
        graphics.drawString(font, value, imageWidth - 16 - font.width(value), y, DashboardControls.MUTED, false);
    }

    private void openRdsConfig() {
        if (minecraft == null) {
            return;
        }
        saveStreamIfEdited();
        minecraft.setScreen(new RdsConfigScreen(this, menu));
    }

    @Override public void onClose() {
        if (!frequencyInput.getValue().equals(lastFrequencyText)) applyFrequencyInput();
        if (!powerInput.getValue().equals(lastPowerText)) applyPowerInput();
        saveStreamIfEdited();
        super.onClose();
    }

    private void openPresets() {
        if (minecraft != null) {
            saveStreamIfEdited();
            minecraft.setScreen(new TransmitterPresetScreen(this, "FM", menu::hasPreset, menu::presetLabel,
                    this::sendButton, this::resetStreamAfterPresetLoad,
                    TransmitterMenu.BUTTON_PRESET_SAVE_BASE, TransmitterMenu.BUTTON_PRESET_LOAD_BASE));
        }
    }

    private void resetStreamAfterPresetLoad() {
        streamUrlInput.setValue(menu.getStreamUrl());
        lastStreamUrl = streamUrlInput.getValue();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        lastFrequencyText = syncInput(frequencyInput, lastFrequencyText, Integer.toString(menu.getFrequencyKhz()));
        lastPowerText = syncInput(powerInput, lastPowerText, Integer.toString(menu.getPowerW()));
        lastStreamUrl = syncInput(streamUrlInput, lastStreamUrl, menu.getStreamUrl());
        if (directionalButton != null) {
            directionalButton.setMessage(directionalityLabel());
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (isTextInputFocused() && minecraft != null && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (frequencyInput != null && frequencyInput.isFocused()) {
                applyFrequencyInput();
                return true;
            }
            if (powerInput != null && powerInput.isFocused()) {
                applyPowerInput();
                return true;
            }
            if (streamUrlInput != null && streamUrlInput.isFocused()) {
                applyStreamUrlInput();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private boolean isTextInputFocused() {
        return frequencyInput != null && frequencyInput.isFocused()
                || powerInput != null && powerInput.isFocused()
                || streamUrlInput != null && streamUrlInput.isFocused();
    }

    private void applyFrequencyInput() {
        if (minecraft == null || minecraft.gameMode == null || frequencyInput == null || frequencyInput.getValue().isEmpty()) {
            return;
        }
        try {
            int frequencyKhz = Integer.parseInt(frequencyInput.getValue());
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, TransmitterMenu.encodeSetFrequencyButtonId(frequencyKhz));
        } catch (NumberFormatException ignored) {
        }
    }

    private String syncInput(EditBox input, String previousServerValue, String serverValue) {
        if (input != null && !input.isFocused() && input.getValue().equals(previousServerValue)
                && !serverValue.equals(previousServerValue)) {
            input.setValue(serverValue);
        }
        return serverValue;
    }

    private void applyPowerInput() {
        if (minecraft == null || minecraft.gameMode == null || powerInput == null || powerInput.getValue().isEmpty()) {
            return;
        }
        try {
            int powerW = Integer.parseInt(powerInput.getValue());
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, TransmitterMenu.encodeSetPowerButtonId(powerW));
        } catch (NumberFormatException ignored) {
        }
    }

    private boolean isNumericInput(String value) {
        if (value.isEmpty()) {
            return true;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return value.length() <= 6;
    }

    private Component directionalityLabel() {
        return Component.literal(menu.isDirectionalEnabled() ? "DIR ON  " + menu.getDirectionDegrees() + "°" : "DIR OFF");
    }

    private void applyStreamUrlInput() {
        if (streamUrlInput == null) {
            return;
        }
        PacketDistributor.sendToServer(new SetFmRdsConfigPayload(menu.containerId, "set_stream_url", streamUrlInput.getValue()));
    }

    private void saveStreamIfEdited() {
        if (streamUrlInput != null && !streamUrlInput.getValue().equals(lastStreamUrl))
            applyStreamUrlInput();
    }
}
