package com.radiomod.client.screen;

import com.radiomod.Config;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import com.radiomod.client.WebTabletAudio;
import com.radiomod.menu.WebTabletMenu;
import com.radiomod.network.SyncMagicDabPayload;
import com.radiomod.network.SyncMagicDabPayload.Service;
import com.radiomod.network.SyncMagicDabPayload.View;
import com.radiomod.network.WebTabletActionPayload;
import com.radiomod.signal.DabChannel;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class MagicDabScreen extends Screen implements TiiMapView.Host {
    private static final int WIDTH = 730, HEIGHT = 416, RAIL = 76, TOP = 30, BOTTOM = 388;
    private static final int TEXT = 0xFFE9EDFB, DIM = 0xFFABB2C6, EDGE = 0xFF32384B;
    private static final int SURFACE = 0xEF1A1F2C, CHART = 0xFF101522, GREEN = 0xFF50D6AD;
    private static final int[] SERIES = {0xFF926FFF, 0xFF26BCAF, 0xFFEAAB55, 0xFFF078A4,
            0xFF5BA9F4, 0xFFA9CE5A, 0xFFC485E2, 0xFFEE935B};
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy  HH:mm:ss");
    private static final DateTimeFormatter ART_TIME = DateTimeFormatter.ofPattern("dd MMM  HH:mm");
    private static final int BINS = 192;
    private static final int LIBRARY_X = 524, LIBRARY_RIGHT = 724, LIBRARY_TOP = 108, ROW_HEIGHT = 26;
    private static final int MUX_BADGE_LEFT = 30, MUX_BADGE_TOP = 12;
    private static final int MUX_BADGE_WIDTH = 36, MUX_BADGE_HEIGHT = 11, MUX_BADGE_STEP = 37;
    private static final int MUX_BADGES_PER_ROW = 4;
    private final Set<String> favorites = new HashSet<>();
    private final WebTabletScreen parent;
    private final WebTabletMenu menu;
    private final DabArtworkView mot = new DabArtworkView();
    private static final int WATERFALL_ROWS = 97;
    private DynamicTexture waterfall;
    private ResourceLocation waterfallTexture;
    private final double[] spectrum = new double[BINS], nullTrace = new double[BINS], floorNoise = new double[BINS];
    private final Random noise = new Random();
    private float scale;
    private int originX, originY;
    private int tab, ensembleScroll, libraryScroll, tableScroll, scannerScroll, carrierScroll, lastChannel = -1;
    private boolean scanChanges, showCarriers;
    private static final int CARRIER_ROW_TOP = 94, CARRIER_ROW_HEIGHT = 24, CARRIER_VISIBLE_ROWS = 9;
    private int carrierPickerX;
    private final Set<Integer> expandedMuxes = new HashSet<>();
    private List<Service> carrierChoices = List.of();
    private boolean playing, muted, favoritesOnly, ensembleFavorites, grouping, showLinks;
    private boolean showNull = true, showWaterfall, antennaTone, choosingChannel;
    private int accent = 0xFFAB91FF;
    private EditBox search;
    private Button play, mute, channel, previous, next, nullButton, waterfallButton, toneButton, rescan, copyScan;
    private String query = "";
    private long traceTime;
    private List<Row> ensembleRows = List.of(), libraryRows = List.of(), tableRows = List.of();

    private final TiiMapView tiiMap = new TiiMapView();
    private Button mapIn, mapOut, mapFit;

    @Override public TiiMapView tiiMap() { return tiiMap; }
    @Override public int tiiContainerId() { return menu.containerId; }
    @Override public boolean tiiVisible() { return tab == 4; }

    MagicDabScreen(WebTabletScreen parent, WebTabletMenu menu) {
        super(Component.literal("Magic DAB Webserver"));
        this.parent = parent;
        this.menu = menu;
        String saved = Config.MAGIC_DAB_FAVORITES.get();
        if (!saved.isBlank()) favorites.addAll(List.of(saved.split(",")));
    }

    @Override protected void init() {
        scale = Math.min((width - 4f) / WIDTH, (height - 4f) / HEIGHT);
        originX = (width - Math.round(WIDTH * scale)) / 2;
        originY = (height - Math.round(HEIGHT * scale)) / 2;
        search = new EditBox(font, px(530), py(58), size(184), size(20), Component.literal("Search station or SID"));
        search.setMaxLength(64);
        search.setHint(Component.literal("Search name or SID"));
        search.setValue(query);
        search.setResponder(value -> { query = value; libraryScroll = 0; });
        addRenderableWidget(search);
        channel = button("Channel", 345, 62, 62, 20, () -> choosingChannel = !choosingChannel);
        previous = button("‹", 411, 62, 20, 20, () -> step(-1));
        next = button("›", 486, 62, 20, 20, () -> step(1));
        nullButton = button("NULL ✓", 494, 67, 63, 18, () -> showNull = !showNull);
        waterfallButton = button("Waterfall", 561, 67, 69, 18, () -> { showWaterfall = !showWaterfall; clearWaterfall(); });
        toneButton = button("Tone", 634, 67, 76, 18, () -> antennaTone = !antennaTone);
        mapIn = button("+", 88, 52, 23, 18, () -> tiiMap.zoom(.8));
        mapOut = button("−", 88, 72, 23, 18, () -> tiiMap.zoom(1.25));
        mapFit = button("Fit", 88, 92, 23, 18, tiiMap::fit);
        rescan = button("Start band scan", 88, 92, 99, 20, () -> send("dab_scan", 0, ""));
        copyScan = button("Copy CSV", 626, 92, 88, 20, this::copyScan);
        play = button("Play", 535, 393, 44, 18, () -> playing = !playing);
        mute = button("Mute", 583, 393, 44, 18, () -> muted = !muted);
        addRenderableWidget(RadioVolumeSlider.local(px(632), py(393), size(91), size(18), Config.WEB_RADIO_VOLUME));
        button("Back", 8, 353, 60, 21, this::onClose);
        syncControls();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        send("dab_art", 0, "");
        if (!menu.localConfig()) send("back", 0, "");
        parent.returnFromMagicDab();
        minecraft.setScreen(parent);
    }
    @Override public void removed() {
        tiiMap.close();
        mot.close();
        clearWaterfall();
        WebTabletAudio.get().stop();
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (search.isFocused() && minecraft.options.keyInventory.matches(key, scan)) return true;
        if (showCarriers && key == 256) { showCarriers = false; return true; }
        if (choosingChannel && key == 256) { choosingChannel = false; return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override public void tick() {
        var info = view();
        if (minecraft.player == null || minecraft.player.containerMenu != menu) {
            minecraft.setScreen(null);
            return;
        }
        if (menu.snapshot() != null && !menu.snapshot().selected()) {
            parent.returnFromMagicDab();
            minecraft.setScreen(parent);
            return;
        }
        if (tiiVisible()) tiiMap.tick(menu.containerId);
        if (info == null) return;
        if (tab == 2 && antennaTone && !muted && info.connected()) WebTabletAudio.get().tone(minecraft, info.connected() ? info.snr() : -30);
        else if (playing && !muted && !info.stream().isBlank())
            WebTabletAudio.get().play(minecraft, true, true, info.rf(), info.snr(), info.stream(), info.source());
        else WebTabletAudio.get().stop();
        syncControls();
    }

    private View view() {
        var packet = menu.magicDabSnapshot();
        return packet == null ? null : packet.view();
    }

    private void syncControls() {
        var info = view();
        search.visible = tab == 0;
        channel.visible = previous.visible = next.visible = info != null && tab < 3;
        mapIn.visible = mapOut.visible = mapFit.visible = tiiVisible();
        rescan.visible = copyScan.visible = info != null && tab == 3;
        if (info != null) rescan.setMessage(Component.literal(info.scanningChannel() < 0
                ? "Start band scan" : "Restart scan"));
        int x = tab == 2 ? 88 : tab == 1 ? 518 : 345;
        int y = tab == 2 ? 66 : tab == 1 ? 8 : 62;
        channel.setPosition(px(x), py(y));
        previous.setPosition(px(x + 66), py(y));
        next.setPosition(px(x + 141), py(y));
        if (info != null) channel.setMessage(Component.literal(DabChannel.byIndex(info.channel()).label() + " ▾"));
        nullButton.visible = waterfallButton.visible = toneButton.visible = tab == 2;
        nullButton.setMessage(Component.literal(showNull ? "NULL ✓" : "NULL"));
        waterfallButton.setMessage(Component.literal(showWaterfall ? "Waterfall ✓" : "Waterfall"));
        toneButton.setMessage(Component.literal(antennaTone ? "Tone ✓" : "Tone"));
        play.setMessage(Component.literal(playing ? "Stop" : "Play"));
        mute.setMessage(Component.literal(muted ? "Unmute" : "Mute"));
    }

    private void send(String action, int number, String value) {
        var state = menu.snapshot();
        if (state == null) return;
        PacketDistributor.sendToServer(new WebTabletActionPayload(menu.containerId, action,
                state.selectedDimension(), state.selectedPos(), value, number));
    }

    private void step(int direction) {
        View info = view();
        if (info != null) tune(Math.floorMod(info.channel() + direction, DabChannel.size()));
    }

    private void tune(int channel) {
        choosingChannel = false;
        ensembleScroll = tableScroll = 0;
        send("dab_channel", channel, "");
    }

    private void select(Service service) {
        playing = true;
        send("dab_service", service.channel(), service.sid());
    }

    private int px(int x) { return originX + Math.round(x * scale); }
    private int py(int y) { return originY + Math.round(y * scale); }
    private int size(int value) { return Math.max(1, Math.round(value * scale)); }

    private Button button(String text, int x, int y, int w, int h, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(text), button -> action.run())
                .bounds(px(x), py(y), size(w), size(h)).build());
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g, mouseX, mouseY, delta);
        var state = menu.snapshot();
        View info = view();
        if (state != null) accent = 0xFF000000 | state.themeColor();
        g.pose().pushPose();
        g.pose().translate(originX, originY, 0);
        g.pose().scale(scale, scale, 1);
        if (state != null && !state.backgroundUrl().isBlank()) {
            WebBackgroundCache.draw(g, state.backgroundUrl(), 0, 0, WIDTH, HEIGHT);
            g.fillGradient(0, 0, WIDTH, HEIGHT, 0xB818263C, 0xDA10141F);
        } else g.fillGradient(0, 0, WIDTH, HEIGHT, 0xFF192A43, 0xFF11141F);
        g.fill(0, 0, RAIL, HEIGHT, 0xF0191D29);
        g.fill(RAIL, 0, WIDTH, TOP, SURFACE);
        g.fill(RAIL - 1, 0, RAIL, BOTTOM, EDGE);
        g.fill(RAIL, TOP - 1, WIDTH, TOP, EDGE);
        chip(g, 9, 8, 57, 22, "MAGIC DAB", accent);
        rail(g, 0, 43, "♫", "Listen");
        rail(g, 1, 87, "▤", "Ensemble");
        rail(g, 2, 131, "∿", "Spectrum");
        rail(g, 3, 175, "⌕", "Scanner");
        rail(g, 4, 219, "⌖", "Transmitters");
        text(g, state == null ? "Magic DAB Webserver" : state.location(), 88, 10, 335, TEXT);
        if (tab != 1) text(g, state == null ? "" : state.connected() ? "Remote DAB receiver  ·  Antenna linked" : "Link an antenna to receive DAB",
                432, 10, 284, DIM);
        if (info == null) text(g, "Connecting to receiver…", 94, 46, 300, DIM);
        else {
            if (info.channel() != lastChannel) {
                lastChannel = info.channel();
                ensembleScroll = tableScroll = 0;
                clearWaterfall();
                traceTime = 0;
            }
            switch (tab) {
                case 0 -> listen(g, info);
                case 1 -> ensemble(g, info);
                case 2 -> spectrum(g, info);
                case 3 -> scanner(g, info);
                case 4 -> {
                    text(g, info.serviceName(), 92, 33, 330, TEXT);
                    tiiMap.render(g, font, 82, 47, WIDTH - 88, BOTTOM - 50, accent);
                }
            }
            footer(g, info);
        }
        g.pose().popPose();
        for (var widget : renderables) widget.render(g, mouseX, mouseY, delta);
        if (tab == 0 && !choosingChannel && !showCarriers && info != null) {
            int mx = (int) ((mouseX - originX) / scale), my = (int) ((mouseY - originY) / scale);
            Service service = tuned(info);
            if (service != null && mx >= 86 && mx < 322 && my >= 72 && my < 107) {
                g.pose().pushPose();
                g.pose().translate(originX, originY, 300);
                g.pose().scale(scale, scale, 1);
                listeningDetails(g, info, service);
                g.pose().popPose();
            }
        }
        if (showCarriers && tab == 0 && info != null) {
            g.pose().pushPose();
            g.pose().translate(originX, originY, 300);
            g.pose().scale(scale, scale, 1);
            carrierPicker(g, info);
            g.pose().popPose();
        }
        if (choosingChannel && info != null) {
            g.pose().pushPose();
            g.pose().translate(originX, originY, 300);
            g.pose().scale(scale, scale, 1);
            channelPicker(g, info);
            g.pose().popPose();
        }
    }

    private void rail(GuiGraphics g, int index, int y, String glyph, String name) {
        if (tab == index) card(g, 7, y, 62, 39, 0xFF362B56);
        g.drawCenteredString(font, glyph, 38, y + 6, tab == index ? accent : DIM);
        g.drawCenteredString(font, name, 38, y + 22, tab == index ? accent : DIM);
    }

    private List<Service> onChannel(View info) {
        return info.services().stream().filter(service -> service.channel() == info.channel()).toList();
    }

    private Service tuned(View info) {
        return onChannel(info).stream().filter(service -> service.sid().equalsIgnoreCase(info.sid())).findFirst().orElse(null);
    }

    private void listen(GuiGraphics g, View info) {
        Service tuned = tuned(info);
        g.fill(330, TOP, 331, BOTTOM, EDGE);
        g.fill(518, TOP, 519, BOTTOM, EDGE);
        String name = tuned == null ? "Select a service" : tuned.name();
        avatar(g, tuned, 86, 39, 25);
        var variants = tuned == null ? List.<Service>of() : stationMuxes(info, tuned.sid());
        large(g, name, 117, 44, variants.size() > 1 ? 145 : 184, 1.3f);
        if (variants.size() > 1) {
            chip(g, 266, 42, 34, 18, "⇄ " + (variants.size() - 1), accent);
        }
        if (tuned != null) heart(g, tuned, 308, 47);
        text(g, tuned == null ? channelText(info) : tuned.pty() + "  ·  " + blank(tuned.language(), "Language unspecified")
                + (info.country().isBlank() ? "" : "  ·  " + info.country()), 86, 73, 236, DIM);
        if (tuned != null) {
            chip(g, 86, 89, 49, 16, tuned.bitrate() + " kbps", accent);
            chip(g, 139, 89, 36, 16, tuned.codec(), accent);
            chip(g, 179, 89, 53, 16, tuned.protection(), accent);
            chip(g, 236, 89, 83, 16, tuned.locked() ? "Service locked" : "No audio lock", tuned.locked() ? GREEN : DIM);
        }
        card(g, 86, 112, 234, 176, 0xFF090C13);
        byte[] image = menu.magicDabSnapshot().mot();
        if (image.length != 0 && mot.drawImage(g, image, 88, 114, 230, 172)) {
            if (info.decodedAt() > 0) text(g, ART_TIME.format(Instant.ofEpochMilli(info.decodedAt())
                    .atZone(ZoneId.systemDefault())), 93, 120, 200, TEXT);
        } else if (tuned == null || !MagicDabLogoCache.draw(g, tuned.logo(),
                menu.magicDabLogo(tuned.logo()), 145, 140, 116)) {
            g.drawCenteredString(font, tuned == null ? "No service selected" : "Waiting for slideshow", 203, 195, DIM);
        }
        if (info.motProgress() >= 0) {
            g.fill(88, 284, 318, 287, 0xFF2D2343);
            int filled = 230 * info.motProgress() / 100;
            if (filled > 0) g.fill(88, 284, 88 + filled, 287, 0xFFAB91FF);
        }
        card(g, 86, 295, 234, 33, SURFACE);
        text(g, "♫", 94, 303, 12, accent);
        var lines = font.split(Component.literal(blank(info.dls(), "No programme text")), 202);
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), 110, 301 + i * 11, TEXT, false);
        card(g, 86, 335, 234, 44, SURFACE);
        text(g, (showLinks ? "▾  " : "›  ") + "Linking and other frequencies", 95, 342, 212, accent);
        String links = info.alternatives().isEmpty() ? "No matching PI / SID" : String.join("  ·  ", info.alternatives());
        text(g, links, 95, 357, 212, DIM);
        if (showLinks && !info.alternatives().isEmpty()) {
            card(g, 86, 292, 234, 86, SURFACE);
            text(g, "▾  Linking and other frequencies", 95, 299, 212, accent);
            for (int index = 0; index < Math.min(5, info.alternatives().size()); index++)
                text(g, info.alternatives().get(index), 96, 313 + index * 11, 212, TEXT);
        }

        text(g, blank(info.ensemble(), "No ensemble"), 344, 42, 166, TEXT);
        text(g, mhz(info), 432, 69, 57, DIM);
        List<Service> mux = onChannel(info);
        chip(g, 343, 92, 82, 18, "Ensemble " + mux.size(), ensembleFavorites ? DIM : accent);
        chip(g, 428, 92, 84, 18, "Favourites", ensembleFavorites ? accent : DIM);
        if (ensembleFavorites) mux = mux.stream().filter(this::favorite).toList();
        ensembleRows = rows(mux);
        ensembleScroll = drawRows(g, ensembleRows, ensembleScroll, 338, 117, 176, info, true);

        chip(g, 526, 36, 86, 18, "All " + info.services().stream().map(Service::sid).map(sid -> sid.toUpperCase(Locale.ROOT)).distinct().count(), favoritesOnly ? DIM : accent);
        chip(g, 615, 36, 105, 18, "Favourites", favoritesOnly ? accent : DIM);
        text(g, grouping ? "☑ Group by multiplex" : "☐ Group by multiplex", 530, 89, 190, DIM);
        String filter = query.strip().toLowerCase(Locale.ROOT);
        var filtered = info.services().stream().filter(service -> !favoritesOnly || favorite(service))
                .filter(service -> service.name().toLowerCase(Locale.ROOT).contains(filter)
                        || service.sid().toLowerCase(Locale.ROOT).contains(filter)).toList();
        libraryRows = libraryRows(filtered, info);
        libraryScroll = drawRows(g, libraryRows, libraryScroll, LIBRARY_X, LIBRARY_TOP, LIBRARY_RIGHT - LIBRARY_X, info, false);
    }

    private void listeningDetails(GuiGraphics g, View info, Service service) {
        int x = 86, y = 110, w = 234;
        card(g, x, y, w, 123, 0xFF202330);
        text(g, "LISTENING", x + 10, y + 9, w - 20, accent);
        avatar(g, service, x + 10, y + 24, 24);
        text(g, service.name(), x + 42, y + 25, w - 53, TEXT);
        text(g, service.codec() + "  ·  " + service.bitrate() + " kbps  ·  " + service.protection(),
                x + 42, y + 37, w - 53, DIM);
        text(g, "Playback  ·  44.1 kHz stereo", x + 42, y + 49, w - 53, DIM);
        int width = w - 20;
        int total = Math.max(1, service.bitrate());
        int audio = width * service.audio() / total;
        int pad = width * service.pad() / total;
        int bar = x + 10;
        g.fill(bar, y + 65, bar + width, y + 72, 0xFF5F6476);
        g.fill(bar, y + 65, bar + audio, y + 72, accent);
        g.fill(bar + audio, y + 65, Math.min(bar + width, bar + audio + pad), y + 72, 0xFF26BCAF);
        text(g, "Audio " + service.audio() + "k  ·  PAD " + service.pad() + "k  ·  Overhead "
                + Math.max(0, service.bitrate() - service.audio() - service.pad()) + "k",
                bar, y + 78, width, DIM);
        metric(g, "RS BER*", rate(info.snr(), 11), bar, y + 90, 59);
        metric(g, "RS uncorrectable*", uncorrectable(info), bar + 62, y + 90, 83);
        metric(g, "Audio errors*", rate(info.snr(), 8), bar + 148, y + 90, 66);
    }

    private void ensemble(GuiGraphics g, View info) {
        Service tuned = tuned(info);
        serviceStrip(g, info, tuned);
        card(g, 85, 67, 374, 104, SURFACE);
        large(g, blank(info.ensemble(), "No ensemble"), 96, 76, 345, 1.48f);
        text(g, channelText(info) + "   EId " + blank(info.eid(), "—") + "   " + onChannel(info).size() + " services",
                96, 100, 349, DIM);
        text(g, (info.country().isBlank() ? "Country unassigned" : info.country())
                + (info.spiRate() > 0 ? "   ·   SPI " + info.spiRate() + " kbps " + info.spiProtection() : ""),
                96, 113, 350, DIM);
        metric(g, "SNR", snr(info), 96, 132, 66);
        metric(g, "Offset*", info.snr() <= -30 ? "—" : signed(offset(info), "Hz"), 166, 132, 68);
        metric(g, "AGC*", signed(agc(info), "dB"), 238, 132, 67);
        metric(g, "RF level", signed(info.rf(), "dBµV"), 309, 132, 73);
        metric(g, "FIB errors*", rate(info.snr(), 6), 386, 132, 66);

        card(g, 468, 67, 253, 104, SURFACE);
        text(g, "LISTENING", 479, 77, 220, accent);
        if (tuned != null) {
            avatar(g, tuned, 479, 92, 24);
            text(g, tuned.name(), 511, 93, 195, TEXT);
            text(g, tuned.codec() + "  ·  " + tuned.bitrate() + " kbps  ·  " + tuned.protection(), 511, 106, 195, DIM);
            int audioWidth = 227 * tuned.audio() / Math.max(1, tuned.bitrate());
            int padWidth = 227 * tuned.pad() / Math.max(1, tuned.bitrate());
            g.fill(479, 122, 706, 130, 0xFF40475C);
            g.fill(479, 122, 479 + audioWidth, 130, accent);
            g.fill(479 + audioWidth, 122, 479 + audioWidth + padWidth, 130, 0xFF26BCAF);
            text(g, "Audio " + tuned.audio() + "k  ·  PAD " + tuned.pad() + "k  ·  Overhead "
                    + Math.max(0, tuned.bitrate() - tuned.audio() - tuned.pad()) + "k", 479, 135, 227, DIM);
            text(g, "RS BER* " + rate(info.snr(), 11) + " · Audio " + rate(info.snr(), 8)
                            + " · RS " + uncorrectable(info),
                    479, 152, 227, DIM);
        } else text(g, "Choose a service from the table", 479, 102, 227, DIM);

        List<Service> services = onChannel(info);
        card(g, 85, 178, 636, 55, SURFACE);
        int cu = services.stream().mapToInt(Service::units).sum();
        text(g, "CAPACITY", 94, 187, 80, accent);
        text(g, "Used " + (cu + info.spiUnits()) + "/864 CU    Services " + cu + "    SPI " + info.spiUnits()
                + "    Free " + Math.max(0, 864 - cu - info.spiUnits()), 174, 187, 536, DIM);
        int width = 614;
        g.fill(95, 202, 95 + width, 222, CHART);
        for (Service service : services) {
            int x = 95 + service.start() * width / 864;
            int right = Math.min(95 + width, 95 + (service.start() + service.units()) * width / 864);
            if (right <= x) continue;
            g.fill(x, 202, right, 222, SERIES[(service.subchannel() - 1) % SERIES.length]);
            if (current(service, info)) g.renderOutline(x, 202, right - x, 20, TEXT);
            if (right - x > 26) text(g, service.name(), x + 3, 208, right - x - 5, 0xFF141522);
        }
        if (info.spiUnits() > 0 && cu < 864) {
            int x = 95 + cu * width / 864;
            g.fill(x, 202, Math.min(95 + width, x + width * info.spiUnits() / 864), 222, 0xFF397E96);
            text(g, "SPI", x + 2, 208, width * info.spiUnits() / 864 - 3, TEXT);
        }
        card(g, 85, 240, 636, 142, SURFACE);
        text(g, "SERVICES (" + services.size() + ")", 95, 249, 160, accent);
        text(g, "* Simulated decoder diagnostics", 521, 249, 188, DIM);
        int[] columns = {95, 233, 291, 347, 411, 460, 530, 575, 662};
        String[] headers = {"Service", "SID", "Subch.", "CU", "kbps", "Protection", "Codec", "Programme", "Apps"};
        for (int i = 0; i < columns.length; i++) text(g, headers[i], columns[i], 266, 80, DIM);
        tableRows = rows(services);
        tableScroll = Math.clamp(tableScroll, 0, Math.max(0, tableRows.size() - 5));
        for (int i = 0; i < 5 && tableScroll + i < tableRows.size(); i++) {
            Service service = tableRows.get(tableScroll + i).service();
            int y = 279 + i * 19;
            if (current(service, info)) g.fill(90, y, 715, y + 18, 0xFF392D57);
            g.fill(92, y + 18, 715, y + 19, EDGE);
            String[] values = {service.name(), service.sid(), Integer.toString(service.subchannel()),
                    service.start() + "–" + (service.start() + service.units() - 1), Integer.toString(service.bitrate()),
                    service.protection(), service.codec(), service.pty(), service.applications()};
            for (int col = 0; col < columns.length; col++) text(g, values[col], columns[col], y + 5,
                    (col + 1 == columns.length ? 715 : columns[col + 1]) - columns[col] - 4, TEXT);
        }
    }

    private void spectrum(GuiGraphics g, View info) {
        serviceStrip(g, info, tuned(info));
        text(g, mhz(info), 175, 73, 55, TEXT);
        if (System.currentTimeMillis() - traceTime >= 130) updateTrace(info);
        card(g, 85, 90, 636, 139, SURFACE);
        grid(g, 115, 99, 593, 101, info.rf() > 55 ? 90 : 60, -20);
        for (int tick = 0; tick <= 6; tick++) {
            double f = DabChannel.byIndex(info.channel()).frequencyKhz() + (tick - 3) * 400;
            text(g, String.format(Locale.ROOT, "%.2f", f / 1000), 104 + tick * 593 / 6, 203, 52, DIM);
        }
        int graphTop = 99, high = info.rf() > 55 ? 90 : 60;
        if (showWaterfall && waterfallTexture != null) {
            g.pose().pushPose();
            g.pose().translate(115, 101, 0);
            g.pose().scale(593f / BINS, 1, 1);
            g.blit(waterfallTexture, 0, 0, 0, 0, BINS, WATERFALL_ROWS, BINS, WATERFALL_ROWS);
            g.pose().popPose();
        } else {
            trace(g, spectrum, 115, graphTop, 593, 101, -20, high, accent);
            if (showNull) trace(g, nullTrace, 115, graphTop, 593, 101, -20, high, 0xFFF1AA57);
        }
        g.fill(410, 100, 411, 200, 0xFF926071);
        for (int y = 101; y < 200; y += 6) {
            g.fill(220, y, 221, y + 3, 0x99ABB2C6);
            g.fill(600, y, 601, y + 3, 0x99ABB2C6);
        }
        g.drawCenteredString(font, "Frequency [MHz]", 411, 217, DIM);
        text(g, "RF " + signed(info.rf(), "dBµV") + "  ·  AGC* " + signed(agc(info), "dB"), 94, 217, 240, DIM);
        text(g, "Offset* " + (info.snr() <= -30 ? "—" : signed(offset(info), "Hz")), 550, 217, 155, DIM);

        card(g, 85, 235, 636, 61, SURFACE);
        grid(g, 110, 241, 487, 39, 40, 0);
        trace(g, info.history(), 110, 241, 487, 39, 0, 40, accent);
        text(g, "−120 s", 111, 282, 100, DIM);
        text(g, "Live", 579, 282, 50, DIM);
        text(g, "SNR", 624, 245, 90, DIM);
        large(g, snr(info), 622, 261, 92, 1.5f);

        card(g, 85, 302, 151, 81, SURFACE);
        text(g, "CONSTELLATION*  MER " + (info.snr() <= -30 ? "—" : signed(Math.max(0, info.snr() - 3), "dB")),
                94, 311, 135, accent);
        constellation(g, info, 94, 325, 132, 50);
        card(g, 243, 302, 253, 81, SURFACE);
        text(g, "IMPULSE RESPONSE*  ·  TII " + info.tii().size(), 252, 311, 233, accent);
        impulse(g, info, 253, 326, 231, 43);
        text(g, info.tii().isEmpty() ? "No decoded TII" : info.tii().stream().limit(3)
                .map(item -> item.code() + " " + signed(item.relativeDb(), "dB")).reduce((a, b) -> a + "  ·  " + b).orElse(""),
                253, 371, 231, DIM);
        card(g, 503, 302, 218, 81, SURFACE);
        text(g, "ERROR CORRECTION*", 512, 311, 196, accent);
        text(g, "FIC BER  " + rate(info.snr(), 8) + "     FIB  " + rate(info.snr(), 6), 512, 328, 200, DIM);
        text(g, "RS BER  " + rate(info.snr(), 11) + "   Uncorrectable " + uncorrectable(info), 512, 342, 200, DIM);
        text(g, "Audio errors " + rate(info.snr(), 8), 512, 356, 205, DIM);
        text(g, "* Simulated diagnostics", 512, 370, 200, DIM);
    }

    private void serviceStrip(GuiGraphics g, View info, Service tuned) {
        g.fill(RAIL, 30, WIDTH, 63, SURFACE);
        avatar(g, tuned, 87, 34, 24);
        text(g, blank(info.serviceName(), "No service selected"), 118, 36, 380, TEXT);
        text(g, info.dls(), 118, 49, 380, DIM);
        text(g, blank(info.ensemble(), "No ensemble") + "  ·  " + DabChannel.byIndex(info.channel()).label(), 538, 45, 181, DIM);
    }

    private void footer(GuiGraphics g, View info) {
        g.fill(0, BOTTOM, WIDTH, HEIGHT, 0xF4191C2A);
        g.fill(0, BOTTOM, WIDTH, BOTTOM + 1, EDGE);
        bars(g, 11, 400, info.snr());
        text(g, snr(info) + "  ·  " + blank(info.ensemble(), "No ensemble") + ", "
                + DabChannel.byIndex(info.channel()).label(), 34, 400, 226, TEXT);
        text(g, CLOCK.format(Instant.now().atZone(ZoneId.systemDefault())), 265, 400, 169, DIM);
        text(g, info.ping() + " ms  ·  " + info.viewers() + " listening", 432, 400, 99, DIM);
    }

    private void channelPicker(GuiGraphics g, View info) {
        int x = tab == 2 ? 88 : tab == 1 ? 518 : 343, y = tab == 1 ? 29 : 86;
        int rows = (DabChannel.size() + 4) / 5;
        card(g, x, y, 170, rows * 15 + 8, 0xFF242738);
        for (int index = 0; index < DabChannel.size(); index++) {
            int cx = x + 5 + index % 5 * 32, cy = y + 4 + index / 5 * 15;
            if (index == info.channel()) g.fill(cx, cy, cx + 29, cy + 14, 0xFF4A387A);
            g.drawCenteredString(font, DabChannel.byIndex(index).label(), cx + 14, cy + 3, TEXT);
        }
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int x = (int) Math.floor((mouseX - originX) / scale), y = (int) Math.floor((mouseY - originY) / scale);
        View info = view();
        if (showCarriers && tab == 0) {
            int row = (y - CARRIER_ROW_TOP) / CARRIER_ROW_HEIGHT;
            if (x >= carrierPickerX && x < carrierPickerX + 296 && y >= CARRIER_ROW_TOP
                    && row < CARRIER_VISIBLE_ROWS && carrierScroll + row < carrierChoices.size())
                select(carrierChoices.get(carrierScroll + row));
            showCarriers = false;
            return true;
        }
        if (choosingChannel) {
            int start = tab == 2 ? 93 : tab == 1 ? 523 : 348;
            int top = tab == 1 ? 33 : 90;
            int i = ((y - top) / 15) * 5 + (x - start) / 32;
            if (x >= start && x < start + 160 && y >= top && y < top + 128 && i < DabChannel.size()) tune(i);
            else choosingChannel = false;
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (x >= 7 && x < 69 && y >= 43 && y < 259) {
            int nextTab = (y - 43) / 44;
            if (nextTab != tab) {
                tab = nextTab;
                if (tiiVisible()) tiiMap.open();
                send("dab_art", tab == 0 ? 1 : 0, "");
                syncControls();
            }
            return true;
        }
        if (tiiVisible()) return tiiMap.click(x, y, button);
        if (info == null) return false;
        if (tab == 0) {
            if (x >= 526 && y >= 36 && y < 54) { favoritesOnly = x >= 615; libraryScroll = 0; return true; }
            if (x >= 526 && y >= 85 && y < 105) { grouping = !grouping; libraryScroll = 0; return true; }
            if (x >= 343 && x < 518 && y >= 92 && y < 111) { ensembleFavorites = x >= 428; ensembleScroll = 0; return true; }
            if (x >= 86 && x < 321 && y >= 335 && y < 379 || showLinks && x >= 86 && x < 321 && y >= 292 && y < 379) {
                showLinks = !showLinks;
                return true;
            }
            if (x >= 266 && x < 300 && y >= 42 && y < 60 && tuned(info) != null) {
                var variants = stationMuxes(info, info.sid());
                if (variants.size() > 1) {
                    openCarrierPicker(variants, 111);
                    return true;
                }
            }
            if (x >= 301 && x < 324 && y >= 37 && y < 67 && tuned(info) != null) {
                toggle(tuned(info)); return true;
            }
            if (x >= 338 && x < 514 && y >= 117) return clickRow(ensembleRows, ensembleScroll, x, y, 514, 117);
            if (x >= LIBRARY_X && x < LIBRARY_RIGHT && y >= LIBRARY_TOP)
                return clickRow(libraryRows, libraryScroll, x, y, LIBRARY_RIGHT, LIBRARY_TOP);
        } else if (tab == 1) {
            if (y >= 201 && y < 224 && x >= 95 && x < 709) {
                int cu = (x - 95) * 864 / 614;
                onChannel(info).stream().filter(service -> cu >= service.start() && cu < service.start() + service.units())
                        .findFirst().ifPresent(this::select);
                return true;
            }
            if (x >= 90 && x < 715 && y >= 279 && y < 374) {
                int index = tableScroll + (y - 279) / 19;
                if (index < tableRows.size()) select(tableRows.get(index).service());
                return true;
            }
        } else if (tab == 3) {
            if (x >= 88 && x < 240 && y >= 67 && y < 86) {
                scanChanges = x >= 144;
                scannerScroll = 0;
                return true;
            }
            if (!scanChanges && x >= 88 && x < 715 && y >= 151 && y < 151 + 14 * 16) {
                int row = scannerScroll + (y - 151) / 16;
                if (row < info.scanResults().size()) tune(info.scanResults().get(row).channel());
                return true;
            }
        } else if (x >= 115 && x < 708 && y >= 99 && y < 200) {
            int frequency = DabChannel.byIndex(info.channel()).frequencyKhz() - 1200 + (x - 115) * 2400 / 593;
            int picked = DabChannel.nearestIndexForFrequencyKhz(frequency);
            if (picked != info.channel()) tune(picked);
            return true;
        }
        return false;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double sx, double sy) {
        if (tiiVisible() && tiiMap.scroll((mouseX - originX) / scale, (mouseY - originY) / scale, sy)) return true;
        int x = (int) ((mouseX - originX) / scale);
        int amount = (int) Math.signum(sy);
        if (showCarriers && tab == 0) carrierScroll = Math.clamp(carrierScroll - amount, 0,
                Math.max(0, carrierChoices.size() - CARRIER_VISIBLE_ROWS));
        else if (tab == 0 && x >= 519) libraryScroll = Math.max(0, libraryScroll - amount);
        else if (tab == 0 && x >= 331) ensembleScroll = Math.max(0, ensembleScroll - amount);
        else if (tab == 3) scannerScroll = Math.max(0, scannerScroll - amount);
        else if (tab == 1) tableScroll = Math.max(0, tableScroll - amount);
        else return super.mouseScrolled(mouseX, mouseY, sx, sy);
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return tiiVisible() && tiiMap.drag(dx / scale, dy / scale, button) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return tiiVisible() && tiiMap.release(button) || super.mouseReleased(x, y, button);
    }

    private boolean clickRow(List<Row> rows, int scroll, int x, int y, int right, int top) {
        if (y >= BOTTOM - 4) return false;
        int index = scroll + (y - top) / ROW_HEIGHT;
        if (y >= top + (BOTTOM - 4 - top) / ROW_HEIGHT * ROW_HEIGHT || index >= rows.size()) return false;
        Row row = rows.get(index);
        if (row.service() == null) {
            if (!expandedMuxes.remove(row.channel())) expandedMuxes.add(row.channel());
            return true;
        }
        Service service = row.service();
        if (x >= right - 22) {
            toggle(service);
            return true;
        }
        int badgeX = x - LIBRARY_X - MUX_BADGE_LEFT;
        int badgeY = (y - top) % ROW_HEIGHT - MUX_BADGE_TOP;
        if (right == LIBRARY_RIGHT && !grouping && badgeX >= 0 && badgeY >= 0 && badgeY < MUX_BADGE_HEIGHT
                && badgeX % MUX_BADGE_STEP < MUX_BADGE_WIDTH) {
            int badge = badgeX / MUX_BADGE_STEP;
            var variants = row.variants();
            if (badge < visibleMuxBadges(variants)) {
                select(variants.get(badge));
                return true;
            }
            if (badge == MUX_BADGES_PER_ROW - 1 && variants.size() > MUX_BADGES_PER_ROW) {
                openCarrierPicker(variants, 426);
                return true;
            }
        }
        select(service);
        return true;
    }

    private record Row(Service service, String heading, int channel, int count, double snr,
                       List<Service> variants) {
        Row(Service service) { this(service, "", service.channel(), 0, service.snr(), List.of(service)); }
    }

    private static List<Row> rows(List<Service> services) {
        return services.stream().sorted(Comparator.comparing(Service::name, String.CASE_INSENSITIVE_ORDER))
                .map(Row::new).toList();
    }

    private List<Row> libraryRows(List<Service> services, View info) {
        List<Row> rows = new ArrayList<>();
        if (grouping) {
            var byChannel = new java.util.TreeMap<Integer, List<Service>>();
            for (Service service : services)
                byChannel.computeIfAbsent(service.channel(), ignored -> new ArrayList<>()).add(service);
            byChannel.forEach((channel, entries) -> {
                Service first = entries.getFirst();
                rows.add(new Row(null, first.ensemble(), channel, entries.size(), first.snr(), List.of()));
                if (expandedMuxes.contains(channel)) rows.addAll(rows(entries));
            });
        } else {
            var bySid = new java.util.LinkedHashMap<String, List<Service>>();
            services.stream().sorted(Comparator.comparing(Service::name, String.CASE_INSENSITIVE_ORDER)
                            .thenComparingInt(Service::channel))
                    .forEach(service -> bySid.computeIfAbsent(service.sid().toUpperCase(Locale.ROOT),
                            ignored -> new ArrayList<>()).add(service));
            for (var variants : bySid.values()) {
                var preferred = variants.stream().filter(service -> current(service, info)).findFirst()
                        .orElseGet(() -> variants.stream().max(Comparator.comparing(Service::locked)
                                .thenComparingDouble(Service::snr)).orElseThrow());
                if (variants.size() > MUX_BADGES_PER_ROW && current(preferred, info)
                        && variants.indexOf(preferred) >= visibleMuxBadges(variants)) {
                    variants.remove(preferred);
                    variants.add(visibleMuxBadges(variants) - 1, preferred);
                }
                rows.add(new Row(preferred, "", preferred.channel(), 0, preferred.snr(), variants));
            }
        }
        return rows;
    }

    private static List<Service> stationMuxes(View info, String sid) {
        return info.services().stream().filter(service -> service.sid().equalsIgnoreCase(sid))
                .sorted(Comparator.comparing((Service service) -> !current(service, info))
                        .thenComparingInt(Service::channel)).toList();
    }

    private void openCarrierPicker(List<Service> variants, int x) {
        carrierChoices = variants;
        carrierPickerX = x;
        carrierScroll = 0;
        showCarriers = true;
    }

    private void carrierPicker(GuiGraphics g, View info) {
        int x = carrierPickerX;
        int count = Math.min(CARRIER_VISIBLE_ROWS, carrierChoices.size());
        card(g, x, 62, 296, 34 + CARRIER_ROW_HEIGHT * count, 0xFF202330);
        text(g, "This service in other ensembles", x + 10, 70, 276, accent);
        text(g, carrierChoices.getFirst().name() + "  ·  " + carrierChoices.getFirst().sid(),
                x + 10, 81, 276, TEXT);
        for (int i = 0; i < count; i++) {
            Service service = carrierChoices.get(carrierScroll + i);
            int y = CARRIER_ROW_TOP + i * CARRIER_ROW_HEIGHT;
            boolean selected = current(service, info);
            if (selected) g.fill(x + 4, y, x + 292, y + CARRIER_ROW_HEIGHT - 1, 0xFF382B58);
            chip(g, x + 9, y + 3, 34, 16, DabChannel.byIndex(service.channel()).label(), accent);
            text(g, service.ensemble(), x + 51, y + 3, 157, service.locked() ? TEXT : DIM);
            info.scanResults().stream().filter(result -> result.channel() == service.channel()).findFirst()
                    .ifPresent(result -> text(g, "EId " + result.eid() + "  ·  " + age(result.seenAt()),
                            x + 51, y + 14, 157, DIM));
            if (selected) text(g, "Current", x + 211, y + 7, 77, GREEN);
            else {
                bars(g, x + 211, y + 8, service.snr());
                text(g, service.locked() ? db(service.snr()) : "No lock", x + 232, y + 7, 56, DIM);
            }
        }
    }

    private void scanner(GuiGraphics g, View info) {
        serviceStrip(g, info, tuned(info));
        chip(g, 88, 67, 51, 18, "Band", scanChanges ? DIM : accent);
        chip(g, 144, 67, 95, 18, "Changes " + info.scanChanges().size(), scanChanges ? accent : DIM);
        int services = info.scanResults().stream().mapToInt(SyncMagicDabPayload.ScanResult::serviceCount).sum();
        text(g, info.scanResults().size() + " multiplexes  ·  " + services + " services", 196, 98, 420, TEXT);
        text(g, info.scanningChannel() < 0 ? "Automatic band scans run in the background."
                : "Scanning " + DabChannel.byIndex(info.scanningChannel()).label() + "  ·  "
                        + (info.scanningChannel() + 1) + " / " + DabChannel.size(), 89, 119, 620, DIM);
        g.fill(88, 133, 715, 151, SURFACE);
        text(g, "Channel", 92, 138, 50, DIM);
        if (scanChanges) {
            text(g, "Change", 148, 138, 400, DIM);
            text(g, "Seen", 638, 138, 74, DIM);
        } else {
            text(g, "Frequency", 148, 138, 78, DIM);
            text(g, "EId", 230, 138, 45, DIM);
            text(g, "Ensemble", 280, 138, 125, DIM);
            text(g, "Services", 409, 138, 56, DIM);
            text(g, "SNR", 469, 138, 50, DIM);
            text(g, "TII", 522, 138, 111, DIM);
            text(g, "Last seen", 638, 138, 74, DIM);
        }
        int total = scanChanges ? info.scanChanges().size() : info.scanResults().size();
        int visible = 14;
        scannerScroll = Math.clamp(scannerScroll, 0, Math.max(0, total - visible));
        for (int i = 0; i < visible && i + scannerScroll < total; i++) {
            int y = 151 + i * 16;
            int index = i + scannerScroll;
            int channel = scanChanges ? info.scanChanges().get(index).channel() : info.scanResults().get(index).channel();
            if (channel == info.channel()) g.fill(88, y, 715, y + 15, 0xFF382B58);
            g.fill(88, y + 15, 715, y + 16, EDGE);
            text(g, DabChannel.byIndex(channel).label(), 92, y + 4, 50, TEXT);
            if (scanChanges) {
                var change = info.scanChanges().get(index);
                text(g, change.description(), 148, y + 4, 484, TEXT);
                text(g, age(change.at()), 638, y + 4, 74, DIM);
            } else {
                var result = info.scanResults().get(index);
                text(g, String.format(Locale.ROOT, "%.3f MHz", DabChannel.byIndex(channel).frequencyKhz() / 1000.0),
                        148, y + 4, 78, TEXT);
                text(g, result.eid(), 230, y + 4, 45, DIM);
                text(g, result.ensemble(), 280, y + 4, 125, TEXT);
                text(g, Integer.toString(result.serviceCount()), 409, y + 4, 56, TEXT);
                text(g, db(result.snr()), 469, y + 4, 50, TEXT);
                text(g, String.join(", ", result.tii()), 522, y + 4, 111, DIM);
                text(g, age(result.seenAt()), 638, y + 4, 74, DIM);
            }
        }
    }

    private static String age(long timestamp) {
        long seconds = Math.max(0, (System.currentTimeMillis() - timestamp) / 1000);
        if (seconds < 60) return seconds + " s";
        if (seconds < 3600) return seconds / 60 + " min";
        return seconds / 3600 + " h";
    }

    private static String db(double value) { return String.format(Locale.ROOT, "%.1f dB", value); }

    private void copyScan() {
        var info = view();
        if (info == null) return;
        var csv = new StringBuilder("Channel,Frequency MHz,EId,Ensemble,Services,SNR dB,TII,Last seen UTC\n");
        for (var result : info.scanResults()) {
            var channel = DabChannel.byIndex(result.channel());
            csv.append(String.format(Locale.ROOT, "%s,%.3f,%s,\"%s\",%d,%.1f,\"%s\",%s%n", channel.label(),
                    channel.frequencyKhz() / 1000.0, result.eid(), result.ensemble().replace("\"", "\"\""),
                    result.serviceCount(), result.snr(), String.join(" ", result.tii()), Instant.ofEpochMilli(result.seenAt())));
        }
        minecraft.keyboardHandler.setClipboard(csv.toString());
    }

    private int drawRows(GuiGraphics g, List<Row> rows, int offset, int x, int y, int width,
                         View info, boolean showDls) {
        int height = ROW_HEIGHT;
        int count = (BOTTOM - 4 - y) / height;
        offset = Math.clamp(offset, 0, Math.max(0, rows.size() - count));
        if (rows.isEmpty()) text(g, "No services to show", x + 8, y + 8, width - 16, DIM);
        for (int i = 0; i < count && i + offset < rows.size(); i++) {
            Row row = rows.get(i + offset);
            int top = y + i * height;
            Service service = row.service();
            if (service == null) {
                g.fill(x, top, x + width, top + height - 1, SURFACE);
                text(g, expandedMuxes.contains(row.channel()) ? "▾" : "›", x + 4, top + 8, 9, TEXT);
                chip(g, x + 14, top + 4, 29, 16, DabChannel.byIndex(row.channel()).label(), accent);
                text(g, row.heading(), x + 48, top + 8, width - 121, TEXT);
                bars(g, x + width - 72, top + 11, row.snr());
                text(g, db(row.snr()), x + width - 54, top + 8, 42, TEXT);
                text(g, Integer.toString(row.count()), x + width - 11, top + 8, 11, DIM);
                continue;
            }
            boolean selected = current(service, info);
            if (selected) {
                card(g, x, top, width, height - 2, 0xFF382B58);
                g.fill(x, top + 4, x + 2, top + height - 6, accent);
            }
            avatar(g, service, x + 5, top + 2, 20);
            int nameColor = selected ? accent : service.locked() ? TEXT : DIM;
            text(g, service.name(), x + 30, top + 2, width - 57, nameColor);
            if (showDls) text(g, service.sid() + "  " + service.dls(), x + 30, top + 14, width - 57, DIM);
            else if (grouping) {
                text(g, service.codec() + "  ·  " + service.encoding() + "  ·  " + service.bitrate() + " kbps",
                        x + 30, top + 14, width - 57, DIM);
            } else drawMuxBadges(g, row.variants(), info, x, top);
            heart(g, service, x + width - 16, top + 8);
        }
        return offset;
    }

    private static int visibleMuxBadges(List<Service> variants) {
        return variants.size() > MUX_BADGES_PER_ROW ? MUX_BADGES_PER_ROW - 1 : variants.size();
    }

    private void drawMuxBadges(GuiGraphics g, List<Service> variants, View info, int rowX, int rowY) {
        int x = rowX + MUX_BADGE_LEFT, y = rowY + MUX_BADGE_TOP;
        int visible = visibleMuxBadges(variants);
        for (int i = 0; i < visible; i++) {
            Service variant = variants.get(i);
            boolean selected = current(variant, info);
            muxBadge(g, x, y, selected);
            bars(g, x + 1, y + 2, variant.snr());
            text(g, DabChannel.byIndex(variant.channel()).label(), x + 17, y + 2, 18, selected ? accent : DIM);
            x += MUX_BADGE_STEP;
        }
        if (visible < variants.size()) {
            muxBadge(g, x, y, false);
            text(g, "+" + (variants.size() - visible), x + 6, y + 2, MUX_BADGE_WIDTH - 12, DIM);
        }
    }

    private void muxBadge(GuiGraphics g, int x, int y, boolean selected) {
        g.fill(x + 1, y + 1, x + MUX_BADGE_WIDTH - 1, y + MUX_BADGE_HEIGHT - 1,
                selected ? 0xFF382B58 : 0xFF252638);
        int outline = selected ? accent : EDGE;
        g.hLine(x + 2, x + MUX_BADGE_WIDTH - 3, y, outline);
        g.hLine(x + 2, x + MUX_BADGE_WIDTH - 3, y + MUX_BADGE_HEIGHT - 1, outline);
        g.vLine(x, y, y + MUX_BADGE_HEIGHT - 1, outline);
        g.vLine(x + MUX_BADGE_WIDTH - 1, y, y + MUX_BADGE_HEIGHT - 1, outline);
    }

    private boolean favorite(Service service) {
        if (menu.laptopMode()) return view() != null && view().favourites().contains(service.sid().toUpperCase(Locale.ROOT));
        return favorites.contains(favoriteKey(service)) || favorites.contains(legacyFavoriteKey(service));
    }
    private void toggle(Service service) {
        if (menu.laptopMode()) {
            send("dab_favourite", 0, service.sid().toUpperCase(Locale.ROOT));
            return;
        }
        String key = favoriteKey(service);
        boolean wasFavorite = favorite(service);
        favorites.remove(legacyFavoriteKey(service));
        if (wasFavorite) favorites.remove(key); else favorites.add(key);
        Config.MAGIC_DAB_FAVORITES.set(String.join(",", favorites));
        Config.MAGIC_DAB_FAVORITES.save();
    }
    private String favoriteKey(Service service) {
        var state = menu.snapshot();
        String world = minecraft.getCurrentServer() == null ? "local" : minecraft.getCurrentServer().ip;
        return world + "/" + state.selectedDimension() + "/" + state.selectedPos() + "/sid/"
                + service.sid().toUpperCase(Locale.ROOT);
    }
    private String legacyFavoriteKey(Service service) {
        var state = menu.snapshot();
        String world = minecraft.getCurrentServer() == null ? "local" : minecraft.getCurrentServer().ip;
        return world + "/" + state.selectedDimension() + "/" + state.selectedPos() + "/" + service.key();
    }
    private void heart(GuiGraphics g, Service service, int x, int y) {
        g.drawString(font, favorite(service) ? "♥" : "♡", x, y, favorite(service) ? accent : DIM, false);
    }
    private static boolean current(Service service, View info) {
        return service.channel() == info.channel() && service.sid().equalsIgnoreCase(info.sid());
    }

    private void avatar(GuiGraphics g, Service service, int x, int y, int size) {
        if (service != null && MagicDabLogoCache.draw(g, service.logo(), menu.magicDabLogo(service.logo()), x, y, size)) return;
        String name = service == null ? "DAB" : service.name().strip();
        String[] words = name.split("\\s+");
        String initials = words.length > 1 ? words[0].substring(0, 1) + words[1].substring(0, 1)
                : font.plainSubstrByWidth(name, size - 4);
        int color = SERIES[Math.floorMod(name.hashCode(), SERIES.length)];
        g.fill(x, y, x + size, y + size, color);
        g.drawCenteredString(font, font.plainSubstrByWidth(initials.toUpperCase(Locale.ROOT), size - 4),
                x + size / 2, y + (size - 9) / 2, 0xFF151725);
    }

    private void updateTrace(View info) {
        traceTime = System.currentTimeMillis();
        int center = DabChannel.byIndex(info.channel()).frequencyKhz();
        int overhead = Math.clamp(info.overhead(), 0, 24);
        double binWidth = 2400.0 / BINS;
        var echoes = info.carriers().stream().map(carrier ->
                DigitalSpectrumShape.echoPositions(carrier.frequency(), 1536, overhead, traceTime)).toList();
        for (int i = 0; i < BINS; i++) {
            double frequency = center - 1200 + (i + .5) * binWidth;
            floorNoise[i] = Math.clamp(floorNoise[i] * .75 + noise.nextGaussian() * .55, -2, 2);
            double floor = info.noise();
            double level = floor + floorNoise[i];
            double nullLevel = level;
            for (int j = 0; j < info.carriers().size(); j++) {
                var carrier = info.carriers().get(j);
                double offset = DigitalSpectrumShape.sampledOffset(frequency, carrier.frequency(), binWidth);
                if (offset > 960) continue;
                double shape = DigitalSpectrumShape.envelope(offset, 768);
                double multipath = carrier.level() > floor + 3 && offset <= 768
                        ? DigitalSpectrumShape.multipath(frequency, binWidth, 1536, overhead, echoes.get(j)) : 0;
                double candidate = floor + (carrier.level() - floor) * shape
                        + Math.clamp(noise.nextGaussian() * .6, -2, 2) + multipath;
                level = Math.max(level, candidate);
                if (carrier.frequency() != center) nullLevel = Math.max(nullLevel, candidate);
            }
            spectrum[i] = level;
            nullTrace[i] = nullLevel;
        }
        if (showWaterfall) {
            if (waterfall == null) {
                waterfall = new DynamicTexture(new NativeImage(BINS, WATERFALL_ROWS, false));
                waterfallTexture = minecraft.getTextureManager().register("magic_dab_waterfall", waterfall);
            }
            var pixels = waterfall.getPixels();
            if (pixels == null) return;
            for (int row = WATERFALL_ROWS - 1; row > 0; row--)
                for (int col = 0; col < BINS; col++) pixels.setPixelRGBA(col, row, pixels.getPixelRGBA(col, row - 1));
            for (int col = 0; col < BINS; col++) {
                int color = waterfallColor(spectrum[col]);
                pixels.setPixelRGBA(col, 0, (color & 0xFF00FF00)
                        | (color & 0xFF0000) >>> 16 | (color & 0xFF) << 16);
            }
            waterfall.upload();
        }
    }

    private void clearWaterfall() {
        if (waterfallTexture != null) minecraft.getTextureManager().release(waterfallTexture);
        waterfallTexture = null;
        waterfall = null;
    }

    private static int waterfallColor(double level) {
        double t = Math.clamp((level + 12) / 68, 0, 1);
        return 0xFF000000 | ((int) (18 + 213 * t) << 16) | ((int) (21 + 99 * t) << 8) | (45 + (int) (164 * t));
    }

    private void grid(GuiGraphics g, int x, int y, int w, int h, int max, int min) {
        g.fill(x, y, x + w, y + h, CHART);
        for (int i = 0; i <= 4; i++) {
            int py = y + (h - 1) * i / 4;
            g.fill(x, py, x + w, py + 1, EDGE);
            text(g, Integer.toString(max - (max - min) * i / 4), x - 23, py - 4, 22, DIM);
        }
        for (int i = 0; i <= 6; i++) {
            int px = x + (w - 1) * i / 6;
            g.fill(px, y, px + 1, y + h, EDGE);
        }
    }

    private static void trace(GuiGraphics g, double[] values, int x, int y, int w, int h,
                              double min, double max, int color) {
        int last = -1;
        for (int i = 0; i < values.length; i++) {
            if (values[i] <= -30) { last = -1; continue; }
            int next = y + h - 1 - (int) ((h - 1) * Math.clamp((values[i] - min) / (max - min), 0, 1));
            int x1 = x + i * (w - 1) / Math.max(1, values.length - 1);
            int x0 = last < 0 ? x1 : x + (i - 1) * (w - 1) / Math.max(1, values.length - 1);
            g.fill(x0, Math.min(last < 0 ? next : last, next), x1 + 1,
                    Math.max(last < 0 ? next : last, next) + 1, color);
            last = next;
        }
    }

    private void constellation(GuiGraphics g, View info, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, CHART);
        g.fill(x + w / 2, y, x + w / 2 + 1, y + h, EDGE);
        g.fill(x, y + h / 2, x + w, y + h / 2 + 1, EDGE);
        Random points = new Random(traceTime / 130);
        double error = Math.clamp((13 - info.snr()) / 12, .02, 1);
        for (int i = 0; i < 110; i++) {
            boolean bad = points.nextDouble() < error;
            double phase = bad ? points.nextDouble() * 2 * Math.PI
                    : Math.PI / 4 + (i % 4) * Math.PI / 2 + points.nextGaussian() * (.08 + error * .15);
            double radius = Math.clamp(.65 + points.nextGaussian() * (.04 + error * .18), .12, .96);
            int px = x + w / 2 + (int) (Math.cos(phase) * radius * (w / 2 - 2));
            int py = y + h / 2 + (int) (Math.sin(phase) * radius * (h / 2 - 2));
            g.fill(px, py, px + 1, py + 1, bad ? 0xFFEA73C1 : accent);
        }
    }

    private void impulse(GuiGraphics g, View info, int x, int y, int w, int h) {
        grid(g, x, y, w, h, 0, -40);
        for (int i = 0; i < Math.min(12, info.tii().size()); i++) {
            int px = x + w / 4 + i * Math.max(3, w / 18);
            int length = (int) (h * Math.clamp((40 + info.tii().get(i).relativeDb()) / 40, .02, 1));
            g.fill(px, y + h - length, px + 2, y + h, accent);
        }
    }

    private double offset(View info) {
        return Math.sin(traceTime / 4500.0 + info.channel()) * 8;
    }

    private static double agc(View info) { return Math.clamp(48 - info.rf() * .55, 0, 55); }
    private static String uncorrectable(View info) {
        return info.snr() <= -30 ? "—" : Integer.toString((int) Math.max(0, Math.ceil(8 - info.snr())));
    }

    private static String snr(View info) { return info.snr() <= -30 ? "— dB" : signed(info.snr(), "dB"); }
    private static String signed(double number, String unit) {
        return String.format(Locale.ROOT, "%.1f %s", number, unit);
    }
    private static String rate(double snr, double threshold) {
        return snr <= -30 ? "—" : String.format(Locale.ROOT, "%.1e",
                snr > threshold + 6 ? 0 : Math.min(1, Math.pow(10, -(snr - threshold + 4) / 3)));
    }
    private static String channelText(View info) { return DabChannel.byIndex(info.channel()).label() + "  " + mhz(info); }
    private static String mhz(View info) {
        return String.format(Locale.ROOT, "%.3f MHz", DabChannel.byIndex(info.channel()).frequencyKhz() / 1000.0);
    }
    private static String blank(String value, String fallback) { return value.isBlank() ? fallback : value; }
    private static void bars(GuiGraphics g, int x, int y, double snr) {
        for (int i = 0; i < 4; i++) {
            int h = 2 + i * 2;
            g.fill(x + i * 4, y + 7 - h, x + i * 4 + 3, y + 7,
                    snr >= 3 + i * 4 ? (snr >= 11 ? GREEN : 0xFFEAB65A) : EDGE);
        }
    }
    private void metric(GuiGraphics g, String title, String value, int x, int y, int width) {
        card(g, x, y, width, 30, CHART);
        text(g, title, x + 5, y + 4, width - 10, DIM);
        text(g, value, x + 5, y + 17, width - 10, TEXT);
    }
    private void chip(GuiGraphics g, int x, int y, int w, int h, String value, int color) {
        card(g, x, y, w, h, 0xFF28263E);
        g.drawCenteredString(font, font.plainSubstrByWidth(value, w - 5), x + w / 2, y + (h - 8) / 2, color);
    }
    private static void card(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
        g.renderOutline(x, y, w, h, EDGE);
    }
    private void large(GuiGraphics g, String value, int x, int y, int width, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        text(g, value, 0, 0, (int) (width / scale), TEXT);
        g.pose().popPose();
    }
    private void text(GuiGraphics g, String value, int x, int y, int w, int color) {
        if (w > 0) g.drawString(font, font.plainSubstrByWidth(value, w), x, y, color, false);
    }
}
