package com.radiomod.client.screen;

import com.radiomod.menu.DabServerMenu;
import java.util.List;
import com.radiomod.network.SetDabServerConfigPayload;
import com.radiomod.signal.DynamicRadioTextResolver;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public class DabServerScreen extends DashboardConfigScreen<DabServerMenu> {
    private static final int ENSEMBLE_LIST_ROWS = 6;
    private static final int STATION_LIST_ROWS = 8;
    private static final int TEXT = DashboardControls.TEXT;
    private static final int MUTED_TEXT = DashboardControls.MUTED;

    private final Button[] ensembleButtons = new Button[ENSEMBLE_LIST_ROWS];
    private final Button[] stationButtons = new Button[STATION_LIST_ROWS];
    private Button addEnsembleButton;
    private Button removeEnsembleButton;
    private Button addStationButton;
    private Button removeStationButton;
    private Button ensemblePrevButton;
    private Button ensembleNextButton;
    private Button stationPrevButton;
    private Button stationNextButton;
    private Button backButton;
    private Button renameMuxButton;
    private Button renameStationButton;
    private Button dlsModeButton;
    private Button dlsPlusButton;
    private Button saveButton;
    private Button audioButton;
    private EditBox ensembleNameInput;
    private EditBox sidInput;
    private EditBox labelInput;
    private EditBox dlsTextInput;
    private EditBox dlsUrlInput;
    private Button encodingButton;
    private Button tiiEditorButton;
    private Button copyMuxButton, pasteMuxButton, copyStationButton, pasteStationButton;
    private EditBox motUrlInput;
    private EditBox streamUrlInput;
    private EditBox bitrateInput;
    private EditBox ptyInput;
    private EditBox licInput;
    private int previousMode = -1;
    private int previousEnsembleIndex = -1;
    private int previousStationIndex = -1;
    private boolean previousDlsUrlMode;
    private boolean stationDirty;
    private boolean syncingInputs;
    private boolean focusMuxNameOnReturn;
    private int pendingStationRevision = -1;

    public DabServerScreen(DabServerMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageWidth = 500;
        imageHeight = 310;
    }

    @Override
    protected void init() {
        super.init();
        int left = leftPos;
        int top = topPos;

        encodingButton = control(Component.literal("SPI"), button -> {
            if (stationDirty) saveStationForm();
            minecraft.setScreen(new DabEncodingScreen(this, menu, menu.getMode() == DabServerMenu.MODE_STATION_DETAIL));
        }, left + 288, top + 8, 96, 20, "⚙", "Configure multiplex capacity and station logos, or the selected service codec, protection and artwork.");

        tiiEditorButton = control(Component.literal("TII editor"), button ->
                minecraft.setScreen(new DabTiiEditorScreen(this, menu)), left + 390, top + 8, 98, 20, "⌖", "See transmitters linked to this multiplex and edit their identification codes.");

        backButton = control(Component.translatable("screen.radio.back"), button -> click(DabServerMenu.BUTTON_BACK), left + 12, top + 8, 60, 20, "‹", "Return to the previous level of the DAB Server.");
        renameMuxButton = control(Component.translatable("screen.radio.dab_server.rename_mux"), button -> {
                    focusMuxNameOnReturn = true;
                    click(DabServerMenu.BUTTON_EDIT_ENSEMBLE_NAME);
                }, left + 390, top + 8, 98, 20, "✎", "Edit the selected multiplex name as shown on compatible receivers.");

        for (int i = 0; i < ENSEMBLE_LIST_ROWS; i++) {
            final int row = i;
            ensembleButtons[i] = control(Component.empty(), button ->
                            click(DabServerMenu.encodeSelectEnsembleButtonId(menu.getEnsemblePageStart() + row)), left + 16, top + 66 + i * 26, 164, 22, "≡", "Open this multiplex. A multiplex carries several stations on one DAB channel.");
        }
        for (int i = 0; i < STATION_LIST_ROWS; i++) {
            final int row = i;
            stationButtons[i] = control(Component.empty(), button ->
                            click(DabServerMenu.encodeSelectStationButtonId(menu.getStationPageStart() + row)), left + 204, top + 62 + i * 22, 280, 20, "♫", "Open station settings for audio, name and radio text.");
        }

        ensemblePrevButton = control(Component.literal("<"), button -> click(DabServerMenu.BUTTON_ENSEMBLE_PREV), left + 16, top + 238, 28, 20, "", "Show the previous page of multiplexes.");
        ensembleNextButton = control(Component.literal(">"), button -> click(DabServerMenu.BUTTON_ENSEMBLE_NEXT), left + 152, top + 238, 28, 20, "", "Show the next page of multiplexes.");
        stationPrevButton = control(Component.literal("<"), button -> click(DabServerMenu.BUTTON_STATION_PREV), left + 204, top + 240, 28, 20, "", "Show the previous page of stations.");
        stationNextButton = control(Component.literal(">"), button -> click(DabServerMenu.BUTTON_STATION_NEXT), left + 456, top + 240, 28, 20, "", "Show the next page of stations.");

        addEnsembleButton = control(Component.translatable("screen.radio.dab_server.add_mux"), button -> click(DabServerMenu.BUTTON_ENSEMBLE_ADD), left + 16, top + 268, 80, 20, "+", "Create a multiplex that a DAB transmitter can broadcast.");
        removeEnsembleButton = control(Component.translatable("screen.radio.dab_server.remove_mux"), button -> click(DabServerMenu.BUTTON_ENSEMBLE_REMOVE), left + 100, top + 268, 80, 20, "−", "Delete the selected multiplex and its stations.");
        addStationButton = control(Component.translatable("screen.radio.dab_server.add_station"), button -> click(DabServerMenu.BUTTON_STATION_ADD), left + 204, top + 268, 130, 20, "+", "Add a service to the selected multiplex if it has enough capacity.");
        removeStationButton = control(Component.translatable("screen.radio.dab_server.remove_station"), button -> click(DabServerMenu.BUTTON_STATION_REMOVE), left + 338, top + 268, 146, 20, "−", "Delete the selected station from this multiplex.");
        copyMuxButton = control(Component.literal("Copy MUX"),
                button -> applyAction("copy_mux", ""), left + 204, top + 268, 80, 20, "", "Copy this multiplex and all its stations to paste on another DAB Server.");
        pasteMuxButton = control(Component.literal("Paste MUX"),
                button -> applyAction("paste_mux", ""), left + 288, top + 268, 80, 20, "", "Paste a copied multiplex as a new entry on this DAB Server.");
        copyStationButton = control(Component.literal("Copy station"), button -> {
            if (stationDirty) saveStationForm("copy_station_form");
            else applyAction("copy_station", "");
        }, left + 16, top + 268, 164, 20, "", "Copy this station and its settings to paste into another multiplex on this server.");
        pasteStationButton = control(Component.literal("Paste station"),
                button -> applyAction("paste_station", ""), left + 118, top + 268, 80, 20, "", "Paste the copied station if there is enough capacity and its SID is free.");

        ensembleNameInput = addInput(left + 204, top + 94, 280, 32, "screen.radio.dab_server.ensemble_name", "screen.radio.dab_server.ensemble_name_hint");
        sidInput = addInput(left + 294, top + 62, 190, 8, "screen.radio.dab_server.sid", "screen.radio.dab_server.sid_hint");
        labelInput = addInput(left + 294, top + 86, 190, 32, "screen.radio.dab_server.label", "screen.radio.dab_server.label_hint");
        ptyInput = addInput(left + 294, top + 110, 44, 2, "screen.radio.dab_server.pty", "screen.radio.dab_server.pty_hint");
        ptyInput.setFilter(value -> value.length() <= 2 && isNumericInput(value));
        licInput = addInput(left + 382, top + 110, 102, 16, "LIC", "Language (e.g. English)");
        dlsTextInput = addInput(left + 294, top + 134, 190, 128, "screen.radio.dab_server.dls_text", "screen.radio.dab_server.dls_text_hint");
        dlsUrlInput = addInput(left + 294, top + 134, 190, 200, "screen.radio.dab_server.dls_url", "screen.radio.dab_server.dls_url_hint");
        motUrlInput = addInput(left + 294, top + 158, 190, 200, "screen.radio.dab_server.mot_url", "screen.radio.dab_server.mot_url_hint");
        streamUrlInput = addInput(left + 294, top + 182, 190, 200, "screen.radio.dab_server.stream_url", "screen.radio.dab_server.stream_url_hint");
        bitrateInput = addInput(left + 294, top + 206, 190, 4, "screen.radio.dab_server.bitrate", "screen.radio.dab_server.bitrate_hint");
        bitrateInput.setFilter(this::isNumericInput);

        dlsModeButton = control(Component.literal("Text source ▾"), this::openTextSource,
                left + 204, top + 232, 112, 22, "≡", "Choose where the scrolling text shown on DAB radios comes from.");
        dlsPlusButton = control(Component.empty(), button -> {
                    if (stationDirty) saveStationForm();
                    applyAction("set_dls_plus", Boolean.toString(!menu.isStationDlsPlus()));
                }, left + 320, top + 232, 80, 22, "", "Tag a message in Artist - Title format so compatible radios can display the two fields separately.");
        renameStationButton = control(Component.translatable("screen.radio.dab_server.rename_station"), button -> saveStationForm(), left + 204, top + 264, 154, 24, "", "Save the edited station name and other station fields.");
        saveButton = control(Component.translatable("screen.radio.save"), button -> applyCurrentInputs(), left + 378, top + 264, 106, 24, "✓", "Save the settings entered on this screen.");
        audioButton = control(Component.literal("Audio ▾"), this::openAudioMenu,
                left + 204, top + 182, 84, 20, "♫", "Choose Recorder audio or reuse a previous stream.");
        for (EditBox input : stationInputs()) {
            input.setResponder(value -> {
                if (!syncingInputs) {
                    stationDirty = true;
                }
            });
        }
        previousMode = -1;
        previousEnsembleIndex = -1;
        previousStationIndex = -1;
        stationDirty = false;
        pendingStationRevision = -1;
        refreshWidgets();
    }

    private void openTextSource(Button button) {
        var entries = List.of(
                new DashboardControls.Choice("Manual text", "Send the message typed in the station's DLS field."),
                new DashboardControls.Choice("Metadata URL", "Fetch the DLS message from a metadata URL, such as a TuneIn station link."),
                new DashboardControls.Choice("Audio stream metadata", "Read the current song directly from the station's stream or Recorder playlist."));
        int current = !menu.isStationDlsUrlMode() ? 0 : "icy:stream".equals(menu.getStationDlsUrl()) ? 2 : 1;
        dropdown.toggle(button, entries, current, width, height, index -> {
            if (stationDirty) saveStationForm();
            if ((index != 0) != menu.isStationDlsUrlMode()) click(DabServerMenu.BUTTON_STATION_DLS_MODE_TOGGLE);
            if (index == 2 || index == 1 && "icy:stream".equals(dlsUrlInput.getValue())) {
                String url = index == 2 ? "icy:stream" : "";
                applyAction("set_dls_url", url);
                syncInput(dlsUrlInput, url);
            }
        });
    }

    private void openAudioMenu(Button button) {
        dropdown.toggle(button, List.of(
                new DashboardControls.Choice("Audio library", "Broadcast a saved song or playlist from your Recorder library."),
                new DashboardControls.Choice("Stream history", "Reuse a stream URL previously configured for a station.")),
                -1, width, height, index -> {
                    if (stationDirty) saveStationForm();
                    if (index == 0) minecraft.setScreen(new AudioLibraryScreen(this, menu.containerId, false));
                    else minecraft.setScreen(new StreamHistoryScreen(this, menu.containerId, url -> {
                        streamUrlInput.setValue(url);
                        saveStationForm();
                    }));
                });
    }

    private EditBox addInput(int x, int y, int width, int maxLength, String labelKey, String hintKey) {
        EditBox input = new EditBox(font, x, y, width, 20, Component.translatable(labelKey));
        input.setMaxLength(maxLength);
        input.setHint(Component.translatable(hintKey));
        input.setTooltip(Tooltip.create(Component.literal(switch (labelKey) {
            case "screen.radio.dab_server.ensemble_name" -> "The name receivers show for this group of DAB stations.";
            case "screen.radio.dab_server.sid" -> "The hexadecimal service ID that identifies this station. Use a unique SID within this MUX.";
            case "screen.radio.dab_server.label" -> "The station name shown in a receiver's station list.";
            case "screen.radio.dab_server.pty" -> "Programme type code from 0 to 31. Receivers use it to identify categories such as news or music.";
            case "LIC" -> "The language of the programme as shown by compatible receivers.";
            case "screen.radio.dab_server.dls_text" -> "The scrolling message shown on DAB radios, such as a song or programme title.";
            case "screen.radio.dab_server.dls_url" -> "A URL that provides the station's scrolling text. Choose Stream text to read it from the audio source.";
            case "screen.radio.dab_server.mot_url" -> "An image URL for the DAB slideshow. Enable PAD in Service setup to send slides.";
            case "screen.radio.dab_server.stream_url" -> "The audio stream listeners hear. Open Audio to use a recording or playlist instead.";
            default -> "Service bitrate in kbps. A higher bitrate can improve audio but takes up more space in the multiplex.";
        })));
        return addRenderableWidget(input);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (previousMode != menu.getMode()
                || previousEnsembleIndex != menu.getSelectedEnsembleIndex()
                || previousStationIndex != menu.getSelectedStationIndex()
                || previousDlsUrlMode != menu.isStationDlsUrlMode()) {
            for (EditBox input : allInputs()) {
                input.setFocused(false);
            }
            previousMode = menu.getMode();
            previousEnsembleIndex = menu.getSelectedEnsembleIndex();
            previousStationIndex = menu.getSelectedStationIndex();
            previousDlsUrlMode = menu.isStationDlsUrlMode();
            stationDirty = false;
            pendingStationRevision = -1;
        }
        if (pendingStationRevision >= 0 && menu.getStationSaveRevision() >= pendingStationRevision) {
            pendingStationRevision = -1;
        }
        if (menu.getMode() == DabServerMenu.MODE_STATION_DETAIL && stationDirty && !isAnyStationInputFocused()) {
            saveStationForm();
        }
        syncInput(ensembleNameInput, menu.getEnsembleName());
        if (!stationDirty && pendingStationRevision < 0) {
            syncInput(sidInput, menu.getStationSid());
            syncInput(labelInput, menu.getStationLabel());
            syncInput(ptyInput, Integer.toString(menu.getStationPty()));
            syncInput(licInput, menu.getStationLic());
            syncInput(dlsTextInput, menu.getStationDlsText());
            syncInput(dlsUrlInput, menu.getStationDlsUrl());
            syncInput(motUrlInput, menu.getStationMotUrl());
            syncInput(streamUrlInput, menu.getStationStreamUrl());
            syncInput(bitrateInput, menu.getStationBitrateKbps());
        }
        refreshWidgets();
        if (focusMuxNameOnReturn && menu.getMode() == DabServerMenu.MODE_ENSEMBLES) {
            ensembleNameInput.setFocused(true);
            focusMuxNameOnReturn = false;
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (isAnyInputFocused() && minecraft != null && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && isAnyInputFocused()) {
            applyCurrentInputs();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (stationDirty) {
            saveStationForm();
        }
        super.onClose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (stationDirty && menu.getMode() == DabServerMenu.MODE_STATION_DETAIL
                && !saveButton.isMouseOver(mouseX, mouseY)
                && !renameStationButton.isMouseOver(mouseX, mouseY)
                && !copyStationButton.isMouseOver(mouseX, mouseY)) {
            for (EditBox input : stationInputs()) {
                if (input.visible && input.isFocused() && !input.isMouseOver(mouseX, mouseY)) {
                    saveStationForm();
                    input.setFocused(false);
                    break;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        DashboardControls.frame(guiGraphics, leftPos, topPos, imageWidth, imageHeight);
        DashboardControls.panel(guiGraphics, leftPos + 8, topPos + 42, 180, 220);
        DashboardControls.panel(guiGraphics, leftPos + 196, topPos + 42, 296, 220);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int mode = menu.getMode();
        Component heading = switch (mode) {
            case DabServerMenu.MODE_STATIONS -> Component.translatable("screen.radio.dab_server.mode_stations", menu.getEnsembleName());
            case DabServerMenu.MODE_STATION_DETAIL -> Component.translatable("screen.radio.dab_server.mode_station_detail", menu.getStationLabel());
            default -> Component.translatable("screen.radio.dab_server.mode_ensembles");
        };
        guiGraphics.drawString(font, font.plainSubstrByWidth(heading.getString(), 198), 84, 14, TEXT, false);
        guiGraphics.drawString(font, Component.translatable(mode == DabServerMenu.MODE_STATION_DETAIL
                ? "screen.radio.dab_server.station_list" : "screen.radio.dab_server.mux_list"), 16, 50, TEXT, false);
        guiGraphics.drawString(font, Component.translatable(mode == DabServerMenu.MODE_STATIONS
                ? "screen.radio.dab_server.station_list" : mode == DabServerMenu.MODE_STATION_DETAIL
                ? "screen.radio.dab_server.station_detail" : "screen.radio.dab_server.ensemble_name"), 204, 50, TEXT, false);

        if (mode == DabServerMenu.MODE_ENSEMBLES) {
            guiGraphics.drawString(font, Component.translatable("screen.radio.dab_server.mux_help_1"), 204, 142, MUTED_TEXT, false);
            guiGraphics.drawString(font, Component.translatable("screen.radio.dab_server.mux_help_2"), 204, 156, MUTED_TEXT, false);
        } else if (mode == DabServerMenu.MODE_STATION_DETAIL) {
            drawFieldLabels(guiGraphics);
        }

        int count = mode == DabServerMenu.MODE_STATION_DETAIL ? menu.getStationCount() : menu.getEnsembleCount();
        int pageStart = mode == DabServerMenu.MODE_STATION_DETAIL ? menu.getStationPageStart() : menu.getEnsemblePageStart();
        int pageSize = mode == DabServerMenu.MODE_STATION_DETAIL ? STATION_LIST_ROWS : ENSEMBLE_LIST_ROWS;
        guiGraphics.drawString(font, Component.translatable("screen.radio.dab_server.page", count == 0 ? 0 : pageStart / pageSize + 1,
                (count + pageSize - 1) / pageSize), 64, 244, MUTED_TEXT, false);
        if (mode == DabServerMenu.MODE_STATIONS) {
            guiGraphics.drawString(font, Component.translatable("screen.radio.dab_server.page", menu.getStationCount() == 0 ? 0 : menu.getStationPageStart() / STATION_LIST_ROWS + 1,
                    (menu.getStationCount() + STATION_LIST_ROWS - 1) / STATION_LIST_ROWS), 326, 246, MUTED_TEXT, false);
        }
        String icySource = dlsUrlInput == null ? menu.getStationDlsUrl() : dlsUrlInput.getValue();
        if (mode == DabServerMenu.MODE_STATION_DETAIL && ("icy:stream".equals(icySource)
                || (dlsTextInput.getValue().isBlank()
                && (!menu.isStationDlsUrlMode() || icySource.isBlank())))) {
            guiGraphics.drawString(font, DynamicRadioTextResolver.icyStatus(streamUrlInput.getValue()),
                    204, 296, 0xFF9FE29F, false);
        } else if (!menu.getStatusMessage().isBlank()) {
            guiGraphics.drawString(font, menu.getStatusMessage(), 204, 296, 0xFF9FE29F, false);
        }
        if (menu.getEnsembleCount() > 0) {
            int used = menu.getMuxUsedUnits();
            int capacity = menu.getMuxCapacityUnits();
            guiGraphics.drawString(font, "MUX " + used + "/" + capacity + " CU", 16, 296,
                    used > capacity ? 0xFFFF7777 : MUTED_TEXT, false);
        }
    }

    private void drawFieldLabels(GuiGraphics guiGraphics) {
        String[] keys = {
                "screen.radio.dab_server.sid", "screen.radio.dab_server.label", "screen.radio.dab_server.pty",
                menu.isStationDlsUrlMode() ? "screen.radio.dab_server.dls_url" : "screen.radio.dab_server.dls_text",
                "screen.radio.dab_server.mot_url", "screen.radio.dab_server.stream_url", "screen.radio.dab_server.bitrate"
        };
        for (int i = 0; i < keys.length; i++) {
            if (i == 5) {
                continue;
            }
            guiGraphics.drawString(font, Component.translatable(keys[i]), 204, 68 + i * 24, MUTED_TEXT, false);
        }
        guiGraphics.drawString(font, "LIC", 344, 116, MUTED_TEXT, false);
    }

    private void applyCurrentInputs() {
        if (menu.getMode() == DabServerMenu.MODE_ENSEMBLES && menu.getEnsembleCount() > 0) {
            applyAction("set_ensemble_name", ensembleNameInput.getValue());
        } else if (menu.getMode() == DabServerMenu.MODE_STATION_DETAIL) {
            saveStationForm();
        }
    }

    private void saveStationForm() {
        saveStationForm("save_station_form");
    }

    private void saveStationForm(String action) {
        if (menu.getMode() != DabServerMenu.MODE_STATION_DETAIL) {
            return;
        }
        String packed = String.join("\u001F", sidInput.getValue(), labelInput.getValue(), dlsTextInput.getValue(),
                dlsUrlInput.getValue(), motUrlInput.getValue(), streamUrlInput.getValue(), bitrateInput.getValue(),
                ptyInput.getValue(), licInput.getValue());
        pendingStationRevision = Math.max(pendingStationRevision, menu.getStationSaveRevision()) + 1;
        stationDirty = false;
        applyAction(action, packed);
    }

    private void refreshWidgets() {
        int mode = menu.getMode();
        boolean ensembles = mode == DabServerMenu.MODE_ENSEMBLES;
        boolean stations = mode == DabServerMenu.MODE_STATIONS;
        boolean detail = mode == DabServerMenu.MODE_STATION_DETAIL;
        backButton.visible = !ensembles;
        renameMuxButton.visible = stations || detail;
        renameMuxButton.setX(leftPos + (stations ? 16 : 390));
        renameMuxButton.setY(topPos + (stations ? 268 : 8));
        tiiEditorButton.visible = !detail;
        tiiEditorButton.active = menu.getEnsembleCount() > 0;
        renameStationButton.visible = detail;
        for (int i = 0; i < ENSEMBLE_LIST_ROWS; i++) {
            String label = menu.getEnsembleListEntry(i);
            ensembleButtons[i].visible = !detail;
            ensembleButtons[i].active = !label.isBlank();
            ensembleButtons[i].setMessage(Component.literal((menu.getEnsemblePageStart() + i == menu.getSelectedEnsembleIndex() ? "> " : "  ") + label));
        }
        for (int i = 0; i < STATION_LIST_ROWS; i++) {
            String label = menu.getStationListEntry(i);
            stationButtons[i].visible = stations || detail;
            stationButtons[i].active = !label.isBlank();
            stationButtons[i].setMessage(Component.literal((menu.getStationPageStart() + i == menu.getSelectedStationIndex() ? "> " : "  ") + label));
            stationButtons[i].setX(leftPos + (detail ? 16 : 204));
            stationButtons[i].setWidth(detail ? 164 : 280);
        }
        ensemblePrevButton.visible = !detail;
        ensembleNextButton.visible = !detail;
        ensemblePrevButton.active = menu.getEnsemblePageStart() > 0;
        ensembleNextButton.active = menu.getEnsemblePageStart() + ENSEMBLE_LIST_ROWS < menu.getEnsembleCount();
        stationPrevButton.visible = stations || detail;
        stationNextButton.visible = stations || detail;
        stationPrevButton.setX(leftPos + (detail ? 16 : 204));
        stationNextButton.setX(leftPos + (detail ? 152 : 456));
        stationPrevButton.active = menu.getStationPageStart() > 0;
        stationNextButton.active = menu.getStationPageStart() + STATION_LIST_ROWS < menu.getStationCount();
        addEnsembleButton.visible = ensembles;
        removeEnsembleButton.visible = ensembles;
        removeEnsembleButton.active = menu.getEnsembleCount() > 0;
        addStationButton.visible = stations;
        removeStationButton.visible = stations;
        addStationButton.active = menu.getEnsembleCount() > 0;
        removeStationButton.active = menu.getStationCount() > 0;
        copyMuxButton.visible = pasteMuxButton.visible = ensembles;
        copyMuxButton.active = menu.getEnsembleCount() > 0;
        copyStationButton.visible = detail;
        copyStationButton.active = menu.getStationCount() > 0 && pendingStationRevision < 0;
        pasteStationButton.visible = stations;
        pasteStationButton.active = menu.getEnsembleCount() > 0;
        ensembleNameInput.visible = ensembles;
        ensembleNameInput.setEditable(ensembles && menu.getEnsembleCount() > 0);
        sidInput.visible = detail;
        labelInput.visible = detail;
        ptyInput.visible = detail;
        licInput.visible = detail;
        dlsTextInput.visible = detail && !menu.isStationDlsUrlMode();
        dlsUrlInput.visible = detail && menu.isStationDlsUrlMode();
        encodingButton.active = menu.getEnsembleCount() > 0 && (!detail || menu.getStationCount() > 0);
        encodingButton.setMessage(Component.literal(detail ? "Service setup" : "MUX setup"));
        motUrlInput.visible = detail;
        streamUrlInput.visible = detail;
        audioButton.visible = detail;
        bitrateInput.visible = detail;
        dlsModeButton.visible = detail;
        dlsPlusButton.visible = detail;
        dlsPlusButton.setMessage(Component.literal(menu.isStationDlsPlus() ? "DLS+ ON" : "DLS+ OFF"));
        dlsModeButton.setMessage(Component.literal(!menu.isStationDlsUrlMode() ? "Manual text ▾"
                : "icy:stream".equals(menu.getStationDlsUrl()) ? "Stream text ▾" : "Metadata URL ▾"));
        saveButton.visible = ensembles || detail;
        saveButton.active = detail || menu.getEnsembleCount() > 0;
        saveButton.setMessage(Component.translatable(detail ? "screen.radio.dab_server.save_station" : "screen.radio.dab_server.save_mux"));
    }

    private void click(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            if (stationDirty && menu.getMode() == DabServerMenu.MODE_STATION_DETAIL) {
                saveStationForm();
            }
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private void applyAction(String action, String value) {
        PacketDistributor.sendToServer(new SetDabServerConfigPayload(menu.containerId, action, value));
    }

    private void syncInput(EditBox input, String value) {
        if (input != null && !input.isFocused() && !value.equals(input.getValue())) {
            syncingInputs = true;
            try {
                input.setValue(value);
            } finally {
                syncingInputs = false;
            }
        }
    }

    private boolean isNumericInput(String value) {
        if (value.length() > 4) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private EditBox[] allInputs() {
        return new EditBox[]{ensembleNameInput, sidInput, labelInput, ptyInput, licInput, dlsTextInput, dlsUrlInput,
                motUrlInput, streamUrlInput, bitrateInput};
    }

    private EditBox[] stationInputs() {
        return new EditBox[]{sidInput, labelInput, ptyInput, licInput, dlsTextInput, dlsUrlInput, motUrlInput, streamUrlInput, bitrateInput};
    }

    private boolean isAnyStationInputFocused() {
        for (EditBox input : stationInputs()) {
            if (input.isFocused() && input.visible) {
                return true;
            }
        }
        return false;
    }

    private boolean isAnyInputFocused() {
        for (EditBox input : allInputs()) {
            if (input != null && input.isFocused() && input.visible) {
                return true;
            }
        }
        return false;
    }
}
