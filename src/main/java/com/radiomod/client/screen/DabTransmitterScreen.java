package com.radiomod.client.screen;

import com.radiomod.menu.DabTransmitterMenu;
import com.radiomod.signal.DabChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

public class DabTransmitterScreen extends DashboardConfigScreen<DabTransmitterMenu> {
    private final List<AbstractWidget> rfControls = new ArrayList<>();
    private final List<AbstractWidget> ensembleControls = new ArrayList<>();
    private EditBox frequencyInput;
    private EditBox powerInput;
    private EditBox tiiInput;
    private Button previousMuxButton;
    private Button nextMuxButton;
    private Button previousServerButton;
    private Button nextServerButton;
    private Button unlinkServerButton;
    private Button directionalButton;
    private Button errorCorrectionButton;
    private Button versionButton;
    private Button rfTab;
    private Button ensembleTab;
    private boolean ensemblePage;
    private String lastFrequencyText;
    private String lastPowerText;
    private String lastTiiText;

    public DabTransmitterScreen(DabTransmitterMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageWidth = 400;
        imageHeight = 278;
    }

    @Override
    protected void init() {
        imageWidth = Math.min(400, Math.max(308, width - 12));
        super.init();
        rfControls.clear();
        ensembleControls.clear();
        int left = leftPos;
        int top = topPos;
        int applyX = left + imageWidth - 68;
        int inputWidth = imageWidth - 228;
        int halfWidth = (imageWidth - 36) / 2;

        control(Component.literal("×"), button -> onClose(), left + imageWidth - 29, top + 8, 18, 18,
                "", "Close the transmitter settings.");
        control(Component.literal("Tools ▾"), this::openTools, left + imageWidth - 128, top + 7, 92, 20,
                "⚙", "Open presets or set the transmitter site's name.");
        directionalButton = control(directionalityLabel(),
                button -> sendButton(DabTransmitterMenu.BUTTON_DIRECTIONAL_TOGGLE),
                left + imageWidth - 132, top + 34, 116, 20, "➤",
                "Focus the broadcast in the configured direction. Turn this off to transmit in all directions.");
        rfTab = control(Component.literal("Signal"), button -> setPage(false),
                left + 12, top + 59, halfWidth, 20, "≋", "Configure broadcast frequency, channel and power.");
        ensembleTab = control(Component.literal("Ensemble"), button -> setPage(true),
                left + 24 + halfWidth, top + 59, halfWidth, 20, "≡", "Choose the DAB Server and the group of services to transmit.");

        rfButton("-10 kHz", left + 16, top + 106, 64, DabTransmitterMenu.BUTTON_FREQUENCY_DOWN);
        rfButton("+10 kHz", left + 84, top + 106, 64, DabTransmitterMenu.BUTTON_FREQUENCY_UP);
        frequencyInput = input(left + 152, top + 108, inputWidth, 16, "Frequency kHz", "kHz (50000–300000)",
                Integer.toString(menu.getFrequencyKhz()), true, true, 6);
        rfControls.add(control(Component.literal("Apply"), button -> applyFrequencyInput(), applyX, top + 106, 52, 20, "", "Save the entered broadcast frequency."));

        rfButton("‹", left + 16, top + 152, 32, DabTransmitterMenu.BUTTON_CHANNEL_DOWN);
        rfControls.add(control(Component.literal("Choose channel ▾"), this::openChannel,
                left + 54, top + 152, imageWidth - 108, 20, "≋",
                "Choose a standard DAB channel so receivers can find this transmitter when scanning."));
        rfButton("›", left + imageWidth - 48, top + 152, 32, DabTransmitterMenu.BUTTON_CHANNEL_UP);

        rfButton("-1 W", left + 16, top + 198, 64, DabTransmitterMenu.BUTTON_POWER_DOWN);
        rfButton("+1 W", left + 84, top + 198, 64, DabTransmitterMenu.BUTTON_POWER_UP);
        powerInput = input(left + 152, top + 200, inputWidth, 16, "Transmit power", "Power in W",
                Integer.toString(menu.getPowerW()), true, true, 6);
        rfControls.add(control(Component.literal("Apply"), button -> applyPowerInput(), applyX, top + 198, 52, 20, "", "Save the entered transmit power."));

        tiiInput = input(left + imageWidth - 142, top + 108, 62, 16, "TII code", "4 hex digits",
                menu.getTiiCode(), false, false, 4);
        tiiInput.setFilter(value -> value.matches("(?i)[0-9a-f]{0,4}"));
        ensembleControls.add(control(Component.literal("Apply"), button -> applyTiiInput(), applyX, top + 106, 52, 20, "", "Save the transmitter identification code."));

        previousMuxButton = control(Component.literal("Previous MUX"),
                button -> sendButton(DabTransmitterMenu.BUTTON_MUX_PREV), left + 16, top + 152, halfWidth, 20, "", "Switch to the previous multiplex on the linked server.");
        ensembleControls.add(previousMuxButton);
        nextMuxButton = control(Component.literal("Next MUX"),
                button -> sendButton(DabTransmitterMenu.BUTTON_MUX_NEXT), left + 24 + halfWidth, top + 152, halfWidth, 20, "", "Switch to the next multiplex on the linked server.");
        ensembleControls.add(nextMuxButton);

        errorCorrectionButton = control(protectionDropdownLabel(), this::openProtection,
                left + 16, top + 198, halfWidth, 20, "",
                "Choose fallback error protection for services without their own setting. Stronger protection uses more MUX capacity.");
        ensembleControls.add(errorCorrectionButton);
        versionButton = control(codecDropdownLabel(), this::openCodec, left + 24 + halfWidth, top + 198, halfWidth, 20,
                "", "Choose the fallback DAB or DAB+ codec for services without a codec set on the server.");
        ensembleControls.add(versionButton);
        int serverButtonWidth = (imageWidth - 48) / 3;
        previousServerButton = control(Component.literal("PREV SERVER"),
                button -> sendButton(DabTransmitterMenu.BUTTON_SERVER_PREV), left + 16, top + 244, serverButtonWidth, 20, "", "Link the previous available DAB Server.");
        ensembleControls.add(previousServerButton);
        nextServerButton = control(Component.literal("NEXT SERVER"),
                button -> sendButton(DabTransmitterMenu.BUTTON_SERVER_NEXT), left + 24 + serverButtonWidth, top + 244, serverButtonWidth, 20, "", "Link the next available DAB Server.");
        ensembleControls.add(nextServerButton);
        unlinkServerButton = control(Component.literal("UNLINK"),
                button -> sendButton(DabTransmitterMenu.BUTTON_SERVER_UNLINK), left + 32 + serverButtonWidth * 2, top + 244, serverButtonWidth, 20, "", "Disconnect this transmitter from the linked DAB Server.");
        ensembleControls.add(unlinkServerButton);
        lastFrequencyText = frequencyInput.getValue();
        lastPowerText = powerInput.getValue();
        lastTiiText = tiiInput.getValue();
        setPage(ensemblePage);
    }

    private void openTools(Button button) {
        dropdown.toggle(button, List.of(
                new DashboardControls.Choice("Presets", "Save or recall transmitter settings without changing frequency or power."),
                new DashboardControls.Choice("Site name", "Name this transmitter site for the registry, webserver and map.")),
                -1, width, height, index -> {
                    if (index == 0) openPresets();
                    else minecraft.setScreen(new SiteNameScreen(this, menu.containerId));
                });
    }

    private void openProtection(Button button) {
        var choices = java.util.Arrays.stream(com.radiomod.signal.DabErrorCorrection.values())
                .map(protection -> new DashboardControls.Choice(protection.getLabel(),
                        "Starts to show errors around " + (int) protection.getThresholdSnrDb()
                                + " dB SNR. Up to " + protection.getMuxCapacityKbps()
                                + " kbps if the whole MUX uses this setting."))
                .toList();
        dropdown.toggle(button, choices, menu.getErrorCorrection().ordinal(), width, height,
                index -> sendButton(DabTransmitterMenu.BUTTON_SET_PROTECTION_BASE + index));
    }

    private void openChannel(Button button) {
        var choices = new ArrayList<DashboardControls.Choice>();
        for (int i = 0; i < DabChannel.size(); i++) {
            DabChannel channel = DabChannel.byIndex(i);
            choices.add(new DashboardControls.Choice(
                    String.format(Locale.ROOT, "%s  ·  %.3f MHz", channel.label(), channel.frequencyKhz() / 1000.0),
                    "Broadcast on DAB channel " + channel.label() + "."));
        }
        int current = DabChannel.nearestIndexForFrequencyKhz(menu.getFrequencyKhz());
        dropdown.toggle(button, choices, current, width, height,
                index -> sendButton(DabTransmitterMenu.encodeSetFrequencyButtonId(DabChannel.byIndex(index).frequencyKhz())));
    }

    private void openCodec(Button button) {
        dropdown.toggle(button, List.of(
                new DashboardControls.Choice("DAB", "Original DAB format. Use this for older radios that cannot decode DAB+."),
                new DashboardControls.Choice("DAB+", "Newer format that uses less bitrate for similar audio quality.")),
                menu.getDabVersion().ordinal(), width, height, index -> sendButton(DabTransmitterMenu.BUTTON_SET_CODEC_BASE + index));
    }

    private Component protectionDropdownLabel() {
        return Component.literal("Protection: " + menu.getErrorCorrection().getLabel() + " ▾");
    }

    private Component codecDropdownLabel() {
        return Component.literal("Codec: " + menu.getDabVersion().getLabel() + " ▾");
    }

    private void rfButton(String label, int x, int y, int width, int buttonId) {
        String help = switch (buttonId) {
            case DabTransmitterMenu.BUTTON_FREQUENCY_DOWN -> "Lower the broadcast frequency by 10 kHz.";
            case DabTransmitterMenu.BUTTON_FREQUENCY_UP -> "Raise the broadcast frequency by 10 kHz.";
            case DabTransmitterMenu.BUTTON_POWER_DOWN -> "Lower transmit power by one watt.";
            case DabTransmitterMenu.BUTTON_POWER_UP -> "Raise transmit power by one watt.";
            case DabTransmitterMenu.BUTTON_CHANNEL_DOWN -> "Tune to the previous standard DAB channel.";
            default -> "Tune to the next standard DAB channel.";
        };
        rfControls.add(control(Component.literal(label), button -> sendButton(buttonId), x, y, width, 20, "", help));
    }

    private EditBox input(int x, int y, int width, int height, String label, String hint,
                          String value, boolean numeric, boolean rf, int maxLength) {
        EditBox box = new EditBox(font, x, y, width, height, Component.literal(label));
        box.setMaxLength(maxLength);
        if (numeric) {
            box.setFilter(this::isNumericInput);
        }
        box.setHint(Component.literal(hint));
        box.setTooltip(Tooltip.create(Component.literal(switch (label) {
            case "Frequency kHz" -> "Enter a frequency in kHz. Standard DAB radios scan standard channel frequencies.";
            case "Transmit power" -> "Enter power in watts. Higher power generally increases signal strength and coverage.";
            default -> "Enter a four-digit hexadecimal transmitter code so receivers can identify this site on an SFN.";
        })));
        box.setValue(value);
        addRenderableWidget(box);
        (rf ? rfControls : ensembleControls).add(box);
        return box;
    }

    private void setPage(boolean ensemble) {
        ensemblePage = ensemble;
        for (AbstractWidget widget : rfControls) {
            widget.visible = !ensemble;
            if (ensemble && widget instanceof EditBox input) {
                input.setFocused(false);
            }
        }
        for (AbstractWidget widget : ensembleControls) {
            widget.visible = ensemble;
            if (!ensemble && widget instanceof EditBox input) {
                input.setFocused(false);
            }
        }
        rfTab.setMessage(Component.literal(ensemble ? "Signal" : "> Signal"));
        ensembleTab.setMessage(Component.literal(ensemble ? "> Ensemble" : "Ensemble"));
        rfTab.active = ensemble;
        ensembleTab.active = !ensemble;
        previousMuxButton.active = ensemble && menu.isServerLinked();
        nextMuxButton.active = ensemble && menu.isServerLinked();
        previousServerButton.active = ensemble && menu.getAvailableServerCount() > 0;
        nextServerButton.active = ensemble && menu.getAvailableServerCount() > 0;
        unlinkServerButton.active = ensemble && menu.hasServerLink();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        DashboardControls.frame(graphics, leftPos, topPos, imageWidth, imageHeight);
        DashboardControls.panel(graphics, leftPos + 12, topPos + 86, imageWidth - 24, 42);
        DashboardControls.panel(graphics, leftPos + 12, topPos + 132, imageWidth - 24, 42);
        DashboardControls.panel(graphics, leftPos + 12, topPos + 178, imageWidth - 24, 42);
        DashboardControls.panel(graphics, leftPos + 12, topPos + 224, imageWidth - 24, 42);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, imageWidth < 350 ? "DAB TX" : "DAB TRANSMITTER", 13, 13, DashboardControls.TEXT, false);
        TransmitterUi.status(graphics, font,
                menu.hasAntennaConnected() ? "Antenna connected" : "Antenna missing", 16, 40,
                menu.hasAntennaConnected());
        if (ensemblePage) {
            graphics.drawString(font, "MUX EiD", 16, 91, DashboardControls.BLUE, false);
            graphics.drawString(font, menu.isServerLinked()
                    ? String.format(java.util.Locale.ROOT, "%04X", menu.getEnsembleId()) + "  ·  Set on DAB Server"
                    : "No multiplex linked", 16, 113, DashboardControls.TEXT, false);
            graphics.drawString(font, "TII CODE", imageWidth - 142, 91, DashboardControls.BLUE, false);
            drawCardLabel(graphics, "MULTIPLEX", menu.isServerLinked()
                    ? fit(menu.getEnsembleName(), imageWidth / 2)
                    : menu.hasServerLink() ? "SERVER UNAVAILABLE" : "LINK A DAB SERVER", 137);
            drawCardLabel(graphics, "ERROR CORRECTION / CODEC",
                    menu.getErrorCorrection().getLabel() + " / " + menu.getDabVersion().getCodecLabel(), 183);
            drawCardLabel(graphics, "DAB SERVER", menu.getAvailableServerCount() == 0
                    ? "NO SERVERS WITH A MUX" : fit(menu.getLinkedServerLabel(), imageWidth / 2), 229);
        } else {
            drawCardLabel(graphics, "FREQUENCY", String.format(Locale.ROOT,
                    "%.3f MHz", menu.getFrequencyKhz() / 1000.0), 91);
            drawCardLabel(graphics, "DAB CHANNEL", menu.getChannelLabel(), 137);
            drawCardLabel(graphics, "TRANSMIT POWER", menu.getPowerW() + " W", 183);
            drawCardLabel(graphics, "OUTPUT MUX", menu.isServerLinked()
                    ? fit(menu.getEnsembleName(), imageWidth / 2) : "NO SERVER LINK", 229);
        }
    }

    private void drawCardLabel(GuiGraphics graphics, String label, String value, int y) {
        graphics.drawString(font, label, 16, y, DashboardControls.BLUE, false);
        graphics.drawString(font, value, imageWidth - 16 - font.width(value), y, DashboardControls.MUTED, false);
    }

    private String fit(String value, int maxWidth) {
        String result = value;
        while (!result.isEmpty() && font.width(result) > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result.equals(value) ? result : result + "…";
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        lastFrequencyText = syncInput(frequencyInput, lastFrequencyText, Integer.toString(menu.getFrequencyKhz()));
        lastPowerText = syncInput(powerInput, lastPowerText, Integer.toString(menu.getPowerW()));
        lastTiiText = syncInput(tiiInput, lastTiiText, menu.getTiiCode());
        previousMuxButton.active = ensemblePage && menu.isServerLinked();
        nextMuxButton.active = ensemblePage && menu.isServerLinked();
        previousServerButton.active = ensemblePage && menu.getAvailableServerCount() > 0;
        nextServerButton.active = ensemblePage && menu.getAvailableServerCount() > 0;
        unlinkServerButton.active = ensemblePage && menu.hasServerLink();
        directionalButton.setMessage(directionalityLabel());
        errorCorrectionButton.setMessage(protectionDropdownLabel());
        versionButton.setMessage(codecDropdownLabel());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (isTextInputFocused() && minecraft != null && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (frequencyInput.visible && frequencyInput.isFocused()) {
                applyFrequencyInput();
                return true;
            }
            if (powerInput.visible && powerInput.isFocused()) {
                applyPowerInput();
                return true;
            }
            if (tiiInput.visible && tiiInput.isFocused()) {
                applyTiiInput();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private boolean isTextInputFocused() {
        return frequencyInput != null && frequencyInput.isFocused()
                || powerInput != null && powerInput.isFocused()
                || tiiInput != null && tiiInput.isFocused();
    }

    private void sendButton(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    private void openPresets() {
        if (minecraft != null) {
            applyTiiInput();
            minecraft.setScreen(new TransmitterPresetScreen(this, "DAB", menu::hasPreset, menu::presetLabel,
                    this::sendButton, this::resetFieldsAfterPresetLoad, DabTransmitterMenu.BUTTON_PRESET_SAVE_BASE,
                    DabTransmitterMenu.BUTTON_PRESET_LOAD_BASE));
        }
    }

    private void resetFieldsAfterPresetLoad() {
        tiiInput.setValue(menu.getTiiCode());
        lastTiiText = tiiInput.getValue();
    }

    private void applyFrequencyInput() {
        if (frequencyInput == null || frequencyInput.getValue().isEmpty()) {
            return;
        }
        try {
            sendButton(DabTransmitterMenu.encodeSetFrequencyButtonId(Integer.parseInt(frequencyInput.getValue())));
        } catch (NumberFormatException ignored) {
        }
    }

    private void applyPowerInput() {
        if (powerInput == null || powerInput.getValue().isEmpty()) {
            return;
        }
        try {
            sendButton(DabTransmitterMenu.encodeSetPowerButtonId(Integer.parseInt(powerInput.getValue())));
        } catch (NumberFormatException ignored) {
        }
    }

    private void applyTiiInput() {
        if (tiiInput != null && tiiInput.getValue().matches("(?i)[0-9a-f]{4}")) {
            sendButton(DabTransmitterMenu.encodeSetTiiButtonId(Integer.parseInt(tiiInput.getValue(), 16)));
        }
    }

    @Override public void onClose() {
        if (!frequencyInput.getValue().equals(lastFrequencyText)) applyFrequencyInput();
        if (!powerInput.getValue().equals(lastPowerText)) applyPowerInput();
        if (!tiiInput.getValue().equals(lastTiiText)) applyTiiInput();
        super.onClose();
    }

    private boolean isNumericInput(String value) {
        if (value.length() > 6) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (!Character.isDigit(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private String syncInput(EditBox input, String previousServerValue, String serverValue) {
        if (input != null && !input.isFocused() && input.getValue().equals(previousServerValue)
                && !serverValue.equals(previousServerValue)) {
            input.setValue(serverValue);
        }
        return serverValue;
    }

    private Component directionalityLabel() {
        return Component.literal(menu.isDirectionalEnabled() ? "DIR ON  " + menu.getDirectionDegrees() + "°" : "DIR OFF");
    }

}
