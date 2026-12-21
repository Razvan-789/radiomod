package com.radiomod.client.screen;

import com.radiomod.menu.DabServerMenu;
import com.radiomod.network.SetDabServerConfigPayload;
import com.radiomod.signal.DabErrorCorrection;
import com.radiomod.signal.DabVersion;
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
        int spacing = Math.clamp((height - 92) / 7, 20, 24);
        panelHeight = station ? 70 + 7 * spacing : 157;
        panelX = (width - PANEL_WIDTH) / 2;
        panelY = (height - panelHeight) / 2;
        int x = panelX + 12, y = panelY + 28;
        if (station) {
            button(x, y, codec(), b -> {
                version = (version + 1) % DabVersion.values().length;
                b.setMessage(Component.literal(codec()));
            });
        }
        button(x, station ? y + spacing : y, protection(), b -> {
            correction = (correction + 1) % DabErrorCorrection.values().length;
            b.setMessage(Component.literal(protection()));
        });
        button(x, y + (station ? 2 * spacing : 24), rateLabel(), b -> {
            int[] options = station ? PAD_RATES : SPI_RATES;
            int index = 0;
            while (index < options.length - 1 && options[index] != rate) index++;
            rate = options[(index + 1) % options.length];
            b.setMessage(Component.literal(rateLabel()));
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
            button(x, y + 5 * spacing, format(), b -> { flags ^= 1; b.setMessage(Component.literal(format())); });
            Button sourceButton = addRenderableWidget(Button.builder(Component.literal(source()), b -> {
                flags ^= 2;
                b.setMessage(Component.literal(source()));
            }).bounds(x, y + 6 * spacing, 156, 20).build());
            sourceButton.active = (flags & 4) == 0;
            addRenderableWidget(Button.builder(Component.literal(motEnabledLabel()), b -> {
                flags ^= 4;
                sourceButton.active = (flags & 4) == 0;
                b.setMessage(Component.literal(motEnabledLabel()));
            }).bounds(x + 162, y + 6 * spacing, 78, 20)
                    .tooltip(Tooltip.create(Component.literal("MOT Off gives the full service bitrate to audio.")))
                    .build());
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
        saveButton = addRenderableWidget(Button.builder(Component.literal("Save"), b -> save())
                .bounds(x, actionY, 116, 20).build());
        saveButton.active = pendingResult == null && (station || ensembleId.length() == 4);
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                .bounds(x + 124, actionY, 116, 20).build());
    }

    private void addLogoUpload(int x, int y, boolean mot) {
        addRenderableWidget(Button.builder(Component.literal("Upload"), button ->
                com.radiomod.client.LocalAudioUpload.chooseLogo(this, menu.containerId,
                        menu.getSelectedEnsembleIndex(), menu.getSelectedStationIndex(), menu.getStationSid(), mot))
                .bounds(x, y, 64, 20).tooltip(Tooltip.create(Component.literal("Choose a local PNG or JPEG logo"))).build());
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

    private String codec() { return "Codec: " + DabVersion.values()[version].getLabel(); }
    private String protection() { return "Protection: " + DabErrorCorrection.values()[correction].getLabel(); }
    private String rateLabel() { return (station ? "Slideshow data (PAD): " : "SPI bitrate: ") + (rate == 0 ? "Off" : rate + " kbps"); }
    private String format() { return (flags & 1) != 0 ? "MOT: HD 640 × 480" : "MOT: 320 × 240"; }
    private String motEnabledLabel() { return (flags & 4) != 0 ? "MOT: Off" : "MOT: On"; }
    private String source() { return (flags & 2) != 0 ? "Cover art from DLS" : "MOT image URL"; }

    private void button(int x, int y, String label, Button.OnPress action) {
        addRenderableWidget(Button.builder(Component.literal(label), action).bounds(x, y, 240, 20).build());
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + panelHeight, 0xFF3B5569);
        graphics.fill(panelX + 1, panelY + 1, panelX + PANEL_WIDTH - 1, panelY + panelHeight - 1, 0xFF0D1721);
        graphics.fill(panelX + 1, panelY + 1, panelX + PANEL_WIDTH - 1, panelY + 22, 0xFF20374B);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, panelY + 7, 0xFFFFFF);
        if (!station)
            graphics.drawString(font, "Ensemble ID (EiD)", panelX + 12, panelY + 86, 0xFFBCCDE0, false);
        if (saveFailed) {
            graphics.drawCenteredString(font, "Invalid settings or MUX capacity exceeded",
                    width / 2, actionY - 11, 0xFFFF9999);
        }
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
