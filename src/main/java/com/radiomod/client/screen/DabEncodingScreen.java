package com.radiomod.client.screen;

import com.radiomod.menu.DabServerMenu;
import com.radiomod.network.SetDabServerConfigPayload;
import com.radiomod.signal.DabErrorCorrection;
import com.radiomod.signal.DabVersion;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class DabEncodingScreen extends Screen {
    private static final int PANEL_WIDTH = 264;
    private static final int[] SPI_RATES = {0, 32, 64, 128};
    private static final int[] PAD_RATES = {0, 8, 12, 18, 24};
    private final Screen parent;
    private final DabServerMenu menu;
    private final boolean station;
    private int rate, correction, version, flags;
    private int panelX, panelY, panelHeight, actionY;
    private String logoUrl, motLogoUrl;
    private Button saveButton;
    private EditBox spiLogoField, motLogoField;
    private String ensembleId;
    private Integer pendingResult;
    private boolean saveFailed;
    private final DashboardControls.Dropdown dropdown = new DashboardControls.Dropdown();

    DabEncodingScreen(Screen parent, DabServerMenu menu, boolean station) {
        super(Component.literal(station ? "Service encoding and artwork" : "MUX setup"));
        this.parent = parent;
        this.menu = menu;
        this.station = station;
        ensembleId = String.format(java.util.Locale.ROOT, "%04X", menu.ensembleId());
        rate = station ? menu.servicePad() : menu.spiRate();
        correction = station ? menu.serviceEc() : menu.spiEc();
        version = menu.serviceVersion();
        flags = menu.artFlags();
        logoUrl = menu.logoUrl();
        motLogoUrl = menu.motLogoUrl();
    }

    @Override protected void init() {
        dropdown.close();
        int spacing = Math.clamp((height - 92) / 7, 20, 24);
        panelHeight = station ? 70 + 7 * spacing : 157;
        panelX = (width - PANEL_WIDTH) / 2;
        panelY = (height - panelHeight) / 2;
        int x = panelX + 12, y = panelY + 28;
        if (station) {
            button(x, y, 240, codec(), "Choose the service format. Some older receivers only support DAB.", b ->
                    dropdown.toggle(b, List.of(
                            new DashboardControls.Choice("DAB", "Original DAB service using the MP2 bitrate model."),
                            new DashboardControls.Choice("DAB+", "Newer DAB service using the Opus bitrate model.")),
                            version, width, height, index -> {
                                version = index;
                                b.setMessage(Component.literal(codec()));
                            }));
        }
        button(x, station ? y + spacing : y, 240, protection(),
                "Stronger error correction helps weak-signal reception and uses more capacity.", b -> {
                    var choices = Arrays.stream(DabErrorCorrection.values()).map(option -> new DashboardControls.Choice(
                            option.getLabel(), "Starts showing errors around " + (int) option.getThresholdSnrDb() + " dB SNR.")).toList();
                    dropdown.toggle(b, choices, correction, width, height, index -> {
                        correction = index;
                        b.setMessage(Component.literal(protection()));
                    });
                });
        button(x, y + (station ? 2 * spacing : 24), 240, rateLabel(),
                station ? "Reserve part of the service bitrate for slideshow images."
                        : "Set how much multiplex capacity is used for delivering station logos.", b -> {
                    int[] options = station ? PAD_RATES : SPI_RATES;
                    int current = 0;
                    var choices = new ArrayList<DashboardControls.Choice>();
                    for (int i = 0; i < options.length; i++) {
                        int kbps = options[i];
                        if (kbps == rate) current = i;
                        choices.add(new DashboardControls.Choice(kbps == 0 ? "Off" : kbps + " kbps",
                                station ? "More PAD delivers slides faster and leaves less bitrate for audio."
                                        : "Higher SPI bitrate delivers station logos faster and uses more MUX capacity."));
                    }
                    dropdown.toggle(b, choices, current, width, height, index -> {
                        rate = options[index];
                        b.setMessage(Component.literal(rateLabel()));
                    });
                });
        if (station) {
            EditBox logo = new EditBox(font, x, y + 3 * spacing, 170, 20, Component.literal("SPI station logo URL"));
            logo.setMaxLength(256);
            logo.setHint(Component.literal("SPI station logo URL"));
            logo.setValue(logoUrl);
            logo.setResponder(value -> logoUrl = value);
            logo.setTooltip(Tooltip.create(Component.literal("Requires an SPI stream on this MUX")));
            spiLogoField = addRenderableWidget(logo);
            addLogoUpload(x + 176, y + 3 * spacing, false);
            EditBox motLogo = new EditBox(font, x, y + 4 * spacing, 170, 20, Component.literal("MOT card logo URL"));
            motLogo.setMaxLength(256);
            motLogo.setHint(Component.literal("MOT card logo URL (optional)"));
            motLogo.setValue(motLogoUrl);
            motLogo.setResponder(value -> motLogoUrl = value);
            motLogo.setTooltip(Tooltip.create(Component.literal("Used on generated MOT cards. Leave empty to use the SPI logo.")));
            motLogoField = addRenderableWidget(motLogo);
            addLogoUpload(x + 176, y + 4 * spacing, true);
            button(x, y + 5 * spacing, 240, format(), "Choose the dimensions of images transmitted in the slideshow.", b ->
                    dropdown.toggle(b, List.of(
                            new DashboardControls.Choice("320 × 240", "Standard 4:3 slideshow resolution."),
                            new DashboardControls.Choice("640 × 480", "Higher-detail 4:3 slideshow resolution.")),
                            flags & 1, width, height, index -> {
                                flags = (flags & ~1) | index;
                                b.setMessage(Component.literal(format()));
                            }));
            Button sourceButton = button(x, y + 6 * spacing, 156, source(),
                    "Choose a fixed image or a now-playing card generated from song metadata.", b ->
                    dropdown.toggle(b, List.of(
                            new DashboardControls.Choice("MOT image URL", "Broadcast the image configured in the station's MOT URL field."),
                            new DashboardControls.Choice("Cover art from DLS", "Build a card from the song title, artist and artwork.")),
                            (flags & 2) >>> 1, width, height, index -> {
                                flags = (flags & ~2) | (index << 1);
                                b.setMessage(Component.literal(source()));
                            }));
            sourceButton.active = (flags & 4) == 0;
            button(x + 162, y + 6 * spacing, 78, motEnabledLabel(),
                    "Turn slideshow transmission off to return the PAD allocation to audio.", b -> {
                        flags ^= 4;
                        sourceButton.active = (flags & 4) == 0;
                        b.setMessage(Component.literal(motEnabledLabel()));
                    });
        }
        if (!station) {
            EditBox eid = new EditBox(font, x + 117, y + 52, 123, 20, Component.literal("Ensemble ID"));
            eid.setMaxLength(4);
            eid.setFilter(value -> value.matches("(?i)[0-9a-f]{0,4}"));
            eid.setHint(Component.literal("4 hex digits"));
            eid.setValue(ensembleId);
            eid.setTooltip(Tooltip.create(Component.literal("Shared by all transmitters linked to this multiplex")));
            eid.setResponder(value -> {
                ensembleId = value;
                saveButton.active = pendingResult == null && value.length() == 4;
            });
            addRenderableWidget(eid);
        }
        actionY = panelY + panelHeight - 29;
        saveButton = button(x, actionY, 116, "Save", "Apply these encoding and artwork settings.", b -> save());
        saveButton.active = pendingResult == null && (station || ensembleId.length() == 4);
        button(x + 124, actionY, 116, "Cancel", "Return without applying these changes.", b -> onClose());
    }

    private void addLogoUpload(int x, int y, boolean mot) {
        button(x, y, 64, "Upload", "Choose a PNG or JPEG file to upload as a station logo.", button ->
                com.radiomod.client.LocalAudioUpload.chooseLogo(this, menu.containerId,
                        menu.getSelectedEnsembleIndex(), menu.getSelectedStationIndex(), menu.getStationSid(), mot));
    }

    public static void receiveLogo(com.radiomod.network.DabLogoPayload.Result result) {
        if (net.minecraft.client.Minecraft.getInstance().screen instanceof DabEncodingScreen screen
                && screen.station && screen.menu.containerId == result.menuId()) {
            (result.mot() ? screen.motLogoField : screen.spiLogoField).setValue(result.reference());
        }
    }

    private void save() {
        String value = station ? version + "\n" + correction + "\n" + rate + "\n" + flags + "\n" + logoUrl + "\n" + motLogoUrl
                : rate + "\n" + correction + "\n" + ensembleId;
        pendingResult = menu.encodingSaveResult();
        saveFailed = false;
        saveButton.active = false;
        PacketDistributor.sendToServer(new SetDabServerConfigPayload(menu.containerId,
                station ? "set_service_encoding" : "set_mux_encoding", value));
    }

    @Override public void tick() {
        if (pendingResult == null || pendingResult == menu.encodingSaveResult()) return;
        pendingResult = null;
        if (menu.encodingSaveResult() > 0) {
            onClose();
        } else {
            saveFailed = true;
            saveButton.active = true;
        }
    }

    private String codec() { return "Codec: " + DabVersion.values()[version].getLabel() + " ▾"; }
    private String protection() { return "Protection: " + DabErrorCorrection.values()[correction].getLabel() + " ▾"; }
    private String rateLabel() { return (station ? "Slideshow data (PAD): " : "SPI bitrate: ") + (rate == 0 ? "Off" : rate + " kbps") + " ▾"; }
    private String format() { return (flags & 1) != 0 ? "MOT: HD 640 × 480 ▾" : "MOT: 320 × 240 ▾"; }
    private String motEnabledLabel() { return (flags & 4) != 0 ? "MOT: Off" : "MOT: On"; }
    private String source() { return (flags & 2) != 0 ? "Cover art from DLS ▾" : "MOT image URL ▾"; }

    private Button button(int x, int y, int w, String label, String help, Button.OnPress action) {
        return addRenderableWidget(DashboardControls.button(Component.literal(label), action, x, y, w, 20, "", help));
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        DashboardControls.frame(graphics, panelX, panelY, PANEL_WIDTH, panelHeight);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, dropdown.covers(mouseX, mouseY) ? Integer.MIN_VALUE : mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, panelY + 7, 0xFFFFFF);
        if (!station)
            graphics.drawString(font, "Ensemble ID (EiD)", panelX + 12, panelY + 86, 0xFFBCCDE0, false);
        if (saveFailed) {
            graphics.drawCenteredString(font, "Invalid settings or MUX capacity exceeded",
                    width / 2, actionY - 11, 0xFFFF9999);
        }
        dropdown.render(graphics, font, this, mouseX, mouseY);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return dropdown.click(x, y, button) || super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return dropdown.scroll(vertical) || super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        return dropdown.key(key) || super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
