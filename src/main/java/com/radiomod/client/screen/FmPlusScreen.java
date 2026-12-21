package com.radiomod.client.screen;

import com.radiomod.menu.TransmitterMenu;
import com.radiomod.network.SetFmRdsConfigPayload;
import com.radiomod.signal.FmPlusConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class FmPlusScreen extends Screen {
    private record Label(String text, int x, int y) { }
    private final Screen parent;
    private final TransmitterMenu menu;
    private final FmPlusConfig draft;
    private final List<Label> labels = new ArrayList<>();
    private int page, service, left, top, panelWidth;

    public FmPlusScreen(Screen parent, TransmitterMenu menu) {
        super(Component.literal("Digital transmission"));
        this.parent = parent;
        this.menu = menu;
        draft = menu.fmPlus();
    }

    void previewLibrarySource(int index, String source) {
        draft.set(index + "_stream", source);
    }

    private void change(String key, String value) {
        draft.set(key, value);
        PacketDistributor.sendToServer(new SetFmRdsConfigPayload(menu.containerId, "plus_" + key, value));
    }

    @Override protected void init() {
        labels.clear();
        panelWidth = Math.min(420, width - 12);
        left = (width - panelWidth) / 2;
        top = Math.max(3, (height - 238) / 2);
        button("SYNC PI", left + panelWidth - 86, top + 4, 74,
                "Copy all FM+/eFM+ settings, services, RadioText sources and DATA-ONLY setting to loaded transmitters with this PI. Also upgrades matching FM transmitters. Frequency, FM power, analogue stream, RDS and antenna links are preserved.",
                () -> PacketDistributor.sendToServer(new SetFmRdsConfigPayload(menu.containerId, "plus_sync_network", "")));
        int third = (panelWidth - 24) / 4;
        String[] pages = {"TRANSMIT", "PROGRAMME", "RADIOTEXT", "DETAILS"};
        for (int i = 0; i < 4; i++) {
            final int next = i;
            Button tab = button(pages[i], left + 10 + i * third, top + 27, third - 3,
                    "Configure " + pages[i].toLowerCase(), () -> { page = next; rebuildWidgets(); });
            tab.active = page != i;
        }
        int y = top + 54;
        if (page == 0) {
            rowButton("Broadcast mode", new String[]{"E · Robust", "D · Standard", "C · More capacity", "B · Wide", "A · Maximum", "S · Custom", "E (data only)"}[draft.mode], y,
                    "E is easiest to receive. E (data only) uses two 8 kHz sidebands and analogue FM audio. Higher modes carry more audio but need a stronger signal.", () -> {
                        change("mode", Integer.toString((draft.mode + 1) % FmPlusConfig.MODE_COUNT)); service = Math.min(service, draft.channels() - 1); rebuildWidgets();
                    }, true);
            boolean custom = draft.mode == FmPlusConfig.CUSTOM;
            numeric("bandwidth", "Total bandwidth", draft.bandwidth(), "20–400 kHz", y + 22,
                    "Total digital bandwidth shared across the sidebands. Custom mode only.", custom);
            rowButton("Modulation", custom ? new String[]{"BPSK", "QPSK", "16-QAM", "64-QAM", "256-QAM"}[draft.modulation]
                    : draft.bits() == 2 ? "QPSK" : draft.bits() == 4 ? "16-QAM" : "64-QAM", y + 44,
                    "Higher modulation carries more bits but needs a cleaner signal. Custom mode only.", () -> {
                        change("modulation", Integer.toString((draft.modulation + 1) % 5)); rebuildWidgets();
                    }, custom);
            rowButton("Error correction", fraction(draft.codeRate()), y + 66,
                    "1/2 gives stronger protection. 1/1 has no protection. Custom mode only.", () -> {
                        change("coding", Integer.toString((draft.coding + 1) % 4)); rebuildWidgets();
                    }, custom);
            rowButton("Sidebands", custom && draft.sidebands == 1 ? "One sideband" : "Two sidebands", y + 88,
                    "Use one or two digital bands alongside the analogue FM programme. Custom mode only.", () -> {
                        change("sidebands", draft.sidebands == 1 ? "2" : "1"); rebuildWidgets();
                    }, custom);
            numeric("channels", "Audio channels", draft.channels(), "1–8 channels", y + 110,
                    "The total bitrate is shared equally by these services. Custom mode only.", custom);
            numeric("injection", "Digital power (dBc)", draft.injectionDb, "−30 to 0 dBc", y + 132,
                    "Relative to analogue FM power: −20 dBc is 1%, −10 dBc is 10%, 0 dBc is equal power.", true);
        } else {
            rowButton("Audio service", (service + 1) + " of " + draft.channels(), y, "Select the digital channel to configure.", () -> {
                service = (service + 1) % draft.channels(); rebuildWidgets();
            }, true);
            var data = draft.services[service];
            if (page == 1) {
                text("name", "Station name", "Programme name (64 characters)", 64, y + 26);
                text("stream", "Audio stream", draft.isDataOnly() ? "Uses analogue FM stream in DATA-ONLY mode" : "https://… or radio-file://…", 1024, y + 51);
                if (!draft.isDataOnly()) button("LIBRARY", left + panelWidth - 80, y + 104, 68,
                        "Select a song, playlist, or YouTube import from the Recorder library.",
                        () -> minecraft.setScreen(new AudioLibraryScreen(this, menu.containerId, service)));
                Checkbox dataOnly = addRenderableWidget(Checkbox.builder(Component.literal("DATA-ONLY FM+ (analogue audio)"), font)
                        .pos(left + 12, y + 82).selected(draft.isDataOnly())
                        .onValueChange((box, checked) -> { change("data_only", Boolean.toString(checked)); rebuildWidgets(); })
                        .tooltip(Tooltip.create(Component.literal("Applies to all services. Digital sidebands carry metadata; audio uses this transmitter's analogue FM stream with FM reception quality. Useful for 20/40 kHz Custom mode."))).build());
                dataOnly.active = draft.mode != FmPlusConfig.E_DATA;
                text("logo", "Station logo URL", "https://…/logo.png", 1024, y + 126);
            } else if (page == 2) {
                String mode = data.getString("rtmode");
                rowButton("RadioText source", mode.equals("url") ? "URL / TuneIn" : mode.equals("icy") ? "ICY from audio stream" : "Manual text", y + 26,
                        "Choose typed text, a metadata URL, or ICY metadata from the service's audio stream. DATA-ONLY uses the analogue FM stream.", () -> {
                            change(service + "_rtmode", mode.equals("url") ? "icy" : mode.equals("icy") ? "manual" : "url"); rebuildWidgets();
                        }, true);
                if (mode.equals("url")) {
                    text("rturl", "Metadata URL", "https://… or TuneIn station link", 1024, y + 56);
                } else if (mode.equals("icy")) {
                    labels.add(new Label("ICY is read from the configured audio stream.", left + 12, y + 62));
                    labels.add(new Label("Updates automatically when metadata is available.", left + 12, y + 77));
                } else {
                    text("rt", "RadioText", "Artist - Title or message (256 characters)", 256, y + 56);
                }
                rowButton("RT+ song information", Boolean.parseBoolean(data.getString("rtplus")) ? "Enabled" : "Disabled", y + 101,
                        "Split Artist - Title into song title and artist for supported displays.", () -> {
                            change(service + "_rtplus", Boolean.toString(!Boolean.parseBoolean(data.getString("rtplus")))); rebuildWidgets();
                        }, true);
            } else {
                int pty; try { pty = Math.clamp(Integer.parseInt(data.getString("pty")), 0, 31); } catch (NumberFormatException e) { pty = 0; }
                final int nextPty = (pty + 1) % 32;
                rowButton("Programme type", com.radiomod.signal.PtyNames.name(pty), y + 26,
                        "Choose the standard category for this programme.", () -> {
                            change(service + "_pty", Integer.toString(nextPty)); rebuildWidgets();
                        }, true);
                text("cpty", "Custom category", "Your programme category (32 characters)", 32, y + 51);
                text("ecc", "Country code (ECC)", "Extended country code", 128, y + 76);
                text("lic", "Language code (LIC)", "Programme language code", 128, y + 101);
                text("opInfo", "Operator", "Company or organisation broadcasting this service", 128, y + 126);
            }
        }
        button("DONE", left + panelWidth - 76, top + 211, 64, "Edits save automatically. Return to the transmitter.", this::onClose);
    }

    private String fraction(double rate) { return rate == .5 ? "1/2 · Strong protection" : rate == .75 ? "3/4 · Balanced" : rate == .875 ? "7/8 · High capacity" : "1/1 · No protection"; }

    private Button button(String text, int x, int y, int w, String help, Runnable action) {
        Button b = addRenderableWidget(Button.builder(Component.literal(text), ignored -> action.run()).bounds(x, y, w, 20).build());
        b.setTooltip(Tooltip.create(Component.literal(help)));
        return b;
    }

    private void rowButton(String label, String value, int y, String help, Runnable action, boolean active) {
        labels.add(new Label(label, left + 12, y + 6));
        Button b = button(value, left + 139, y, panelWidth - 151, help, action);
        b.active = active;
    }

    private EditBox field(String label, String hint, String value, String key, int max, int y, String help) {
        labels.add(new Label(label, left + 12, y + 4));
        EditBox box = new EditBox(font, left + 139, y + 1, panelWidth - 153, 18, Component.literal(label));
        box.setMaxLength(max); box.setHint(Component.literal(hint)); box.setValue(value);
        box.setTooltip(Tooltip.create(Component.literal(help)));
        box.setResponder(text -> change(key, text));
        return addRenderableWidget(box);
    }

    private void numeric(String key, String label, int value, String hint, int y, String help, boolean active) {
        EditBox box = field(label, hint, Integer.toString(value), key, 5, y, help);
        box.setFilter(text -> text.matches("-?[0-9]*")); box.setEditable(active); box.active = active;
    }

    private void text(String key, String label, String hint, int max, int y) {
        field(label, hint, draft.services[service].getString(key), service + "_" + key, max, y, hint);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (getFocused() instanceof EditBox && minecraft.options.keyInventory.matches(key, scan)) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        g.fill(left, top, left + panelWidth, top + 236, 0xFF142235);
        g.fill(left, top, left + panelWidth, top + 2, draft.opus ? 0xFFB19CFF : 0xFF63E2DF);
        g.drawString(font, (draft.opus ? "eFM+ · Opus" : "FM+ · MP3") + " TRANSMITTER", left + 12, top + 10, 0xFFF0F6FF, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        for (Label label : labels) g.drawString(font, label.text, label.x, label.y, 0xFFD1DEE9, false);
        String summary = draft.bitrate() + (draft.isDataOnly() ? " kbps data · analogue audio · " : " kbps total · " + draft.bitrate() / draft.channels() + " per channel · ") + draft.minimumSnr() + " dB min";
        g.drawString(font, font.plainSubstrByWidth(summary, panelWidth - 94), left + 12, top + 217, 0xFF92D9EE, false);
    }
}
