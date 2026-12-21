package com.radiomod.client.screen;

import com.radiomod.Config;
import com.radiomod.client.WebTabletAudio;
import com.radiomod.menu.WebTabletMenu;
import com.radiomod.network.SyncWebTabletPayload;
import com.radiomod.network.SyncAdsbTabletPayload;
import com.radiomod.network.SyncAdsbRadarPayload;
import com.radiomod.network.SyncPropagationPayload;
import com.radiomod.network.WebTabletActionPayload;
import com.radiomod.network.TabletMapPayloads;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** In-game FM-DX style remote receiver, shared by all viewers of one webserver. */
public class WebTabletScreen extends AbstractContainerScreen<WebTabletMenu> {
    private RadioVolumeSlider volume;
    private static final int TEXT = 0xFFF2F6EB, DIM = 0xFFB0BAA9;
    private static final int MAP_PANEL = 0xFF171E2D, MAP_ACCENT = 0xFF9BC8FF;
    private static final int MAP_ROW = 27;
    private final TabletTerrainMap terrain = new TabletTerrainMap();
    private EditBox frequency, location, background, color;
    private Button back, fm, drm, af, home, webApp, flightApp, propagationApp, transmitterApp, mapFit, mapDimension,
            down, up, tune, play, settings, save;
    private boolean configPage, afPage, adsbMode, propagationMode, transmitterMode, homePage, playing;
    private boolean fitOnEntry, followFlightDimension;
    private int mapScroll, afScroll;
    private Long selectedSite;
    private String selectedFlight = "";
    private String lastLocation = "", lastBackground = "", lastColor = "";

    public WebTabletScreen(WebTabletMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 620; imageHeight = 374; inventoryLabelY = 1000;
        configPage = menu.localConfig() && !menu.laptopMode();
        homePage = !menu.localConfig() || menu.laptopMode();
    }
    @Override protected void init() {
        imageWidth = Math.min(620, width - 12);
        imageHeight = Math.min(374, height - 12);
        super.init();
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        back = addRenderableWidget(Button.builder(Component.literal("SERVERS"), b -> {
            if (menu.localConfig()) configPage = false;
            else { send("back", "", 0); stopAudio(); }
        }).bounds(x + 12, y + 10, 82, 20).build());
        home = addRenderableWidget(Button.builder(Component.literal("HOME"), b -> showHome())
                .bounds(x + 104, y + 10, 55, 20).build());
        int cardWidth = Math.min(190, (w - 68) / 2);
        int firstCard = x + w / 2 - cardWidth - 16;
        int secondCard = x + w / 2 + 16;
        boolean laptop = menu.laptopMode();
        int appY = y + h / 2 - 18;
        if (laptop) {
            webApp = addRenderableWidget(Button.builder(Component.literal("FM-DX WEBSERVER"), b -> openLaptopApp(1))
                    .bounds(firstCard + 12, appY, Math.max(70, cardWidth - 24), 24).build());
            flightApp = addRenderableWidget(Button.builder(Component.literal("MAGIC DAB"), b -> openLaptopApp(2))
                    .bounds(secondCard + 12, appY, Math.max(70, cardWidth - 24), 24).build());
            propagationApp = addRenderableWidget(Button.builder(Component.literal("SDR SPECTRUM"), b -> openLaptopApp(3))
                    .bounds(x + w / 2 - 90, appY + 36, 180, 23).build());
        } else {
            webApp = appIcon(0, "Webservers", 0xFF36577F, this::openWebApp);
            transmitterApp = appIcon(1, "Transmitters", 0xFF76513F, this::openTransmittersApp);
            flightApp = appIcon(2, "Flight Tracking", 0xFF296564, this::openFlightApp);
            propagationApp = appIcon(3, "Propagation", 0xFF674979, this::openPropagationApp);
        }
        mapFit = addRenderableWidget(Button.builder(Component.literal("FIT"), b -> fitMap())
                .bounds(x + w - 166, y + 10, 34, 20).build());
        mapDimension = addRenderableWidget(Button.builder(Component.literal("Dimension"), b -> cycleMapDimension())
                .bounds(x + w - 128, y + 10, 92, 20).build());
        terrain.bounds(mapX(), mapY(), mapWidth(), mapHeight());
        fm = addRenderableWidget(Button.builder(Component.literal("FM"), b -> send("mode", "", 0))
                .bounds(x + 163, y + 10, 42, 20).build());
        drm = addRenderableWidget(Button.builder(Component.literal("DRM"), b -> send("mode", "", 1))
                .bounds(x + 209, y + 10, 48, 20).build());
        af = addRenderableWidget(Button.builder(Component.literal("AF"), b -> afPage = !afPage)
                .bounds(x + 261, y + 10, 48, 20).build());
        settings = addRenderableWidget(Button.builder(Component.literal("SETTINGS"), b -> {
            if (menu.laptopMode() && configPage) {
                showHome();
                return;
            }
            if (configPage) saveConfig();
            if (menu.laptopMode() && homePage) {
                configPage = true;
                homePage = false;
                updateWidgets();
                return;
            }
            configPage = !configPage;
            if (!configPage && menu.snapshot() != null && menu.snapshot().magicDab()) send("dab_art", "", 1);
        }).bounds(x + w - 119, y + 10, 78, 20).build());
        addRenderableWidget(Button.builder(Component.literal("X"), b -> onClose())
                .bounds(x + w - 31, y + 10, 20, 20).build());
        down = addRenderableWidget(Button.builder(Component.literal("◀"), b -> send("step", "", -1))
                .bounds(x + 22, y + h - 39, 48, 22).build());
        frequency = new EditBox(font, x + 74, y + h - 38, 115, 20, Component.literal("Frequency in MHz"));
        frequency.setMaxLength(7); frequency.setFilter(value -> value.matches("[0-9]{0,3}(\\.[0-9]{0,3})?"));
        frequency.setHint(Component.literal("MHz")); addRenderableWidget(frequency);
        tune = addRenderableWidget(Button.builder(Component.literal("TUNE"), b -> tune())
                .bounds(x + 193, y + h - 39, 54, 22).build());
        up = addRenderableWidget(Button.builder(Component.literal("▶"), b -> send("step", "", 1))
                .bounds(x + 251, y + h - 39, 48, 22).build());
        play = addRenderableWidget(Button.builder(Component.literal("▶ PLAY"), b -> {
            playing = !playing;
            if (!playing) stopAudio();
        }).bounds(x + w - 112, y + h - 39, 98, 22).build());
        int volumeX = w >= 548 ? x + w - 235 : x + w - 124;
        int volumeY = w >= 548 ? y + h - 39 : y + h - 62;
        volume = addRenderableWidget(RadioVolumeSlider.local(volumeX, volumeY, 115, 22, Config.WEB_RADIO_VOLUME));
        location = field(x + 145, y + 91, w - 175, 64, "e.g. Alba Iulia");
        background = field(x + 145, y + 135, w - 175, 512, "https://.../background.png");
        color = field(x + 145, y + 179, 110, 6, "Hex RGB");
        color.setFilter(value -> value.matches("(?i)[0-9a-f]{0,6}"));
        save = addRenderableWidget(Button.builder(Component.literal("SAVE SETTINGS"), b -> saveConfig())
                .bounds(x + 145, y + 222, 130, 22).build());
        updateWidgets();
    }
    private void openLaptopApp(int app) {
        if (menu.snapshot() == null) return;
        configPage = false;
        homePage = app == 3;
        send("laptop_app", "", app);
        updateWidgets();
    }

    private void showHome() {
        if (menu.laptopMode()) {
            if (configPage) saveConfig();
            configPage = false;
            homePage = true;
            afPage = false;
            stopAudio();
            send("laptop_app", "", 0);
            updateWidgets();
            return;
        }
        if (menu.localConfig()) return;
        if (propagationMode) send("propagation_mode", "", 0);
        if (adsbMode) send("adsb_mode", "", 0);
        else if (menu.snapshot() != null && menu.snapshot().selected()) send("back", "", 0);
        homePage = true;
        transmitterMode = false;
        adsbMode = false;
        propagationMode = false;
        afPage = false;
        stopAudio();
        selectedSite = null;
        updateWidgets();
    }
    private void openWebApp() { openMapApp(false, false); }
    private void openTransmittersApp() { openMapApp(true, false); }
    private void openFlightApp() { openMapApp(false, true); }

    private void openMapApp(boolean transmitters, boolean flight) {
        homePage = false;
        adsbMode = flight;
        transmitterMode = transmitters;
        propagationMode = false;
        stopAudio();
        menu.clearAdsbSnapshot();
        send("propagation_mode", "", 0);
        send("adsb_mode", "", flight ? 1 : 0);
        var player = minecraft.player;
        terrain.reset(player.level().dimension().location().toString(), player.getX(), player.getZ(), 4096);
        followFlightDimension = flight;
        fitOnEntry = true;
        mapScroll = 0;
        selectedSite = null;
        selectedFlight = "";
        updateWidgets();
    }
    private void openPropagationApp() {
        homePage = false;
        adsbMode = false;
        propagationMode = true;
        stopAudio();
        send("propagation_mode", "", 1);
        updateWidgets();
    }
    private EditBox field(int x, int y, int width, int max, String hint) {
        EditBox box = new EditBox(font, x, y, width, 20, Component.literal(hint));
        box.setMaxLength(max); box.setHint(Component.literal(hint)); addRenderableWidget(box);
        return box;
    }
    private void send(String action, String value, int number) {
        SyncWebTabletPayload state = menu.snapshot();
        PacketDistributor.sendToServer(new WebTabletActionPayload(menu.containerId, action,
                state == null ? "" : state.selectedDimension(), state == null ? 0 : state.selectedPos(), value, number));
    }
    private void cycleMapDimension() {
        var map = menu.tabletMap();
        if (map == null) return;
        var dimensions = map.dimensions();
        if (adsbMode) {
            var flight = menu.adsbSnapshot();
            if (flight == null) return;
            dimensions = flight.servers().stream().map(SyncAdsbTabletPayload.Entry::dimension).distinct().sorted().toList();
        }
        if (dimensions.size() < 2) return;
        String next = dimensions.get((dimensions.indexOf(terrain.dimension()) + 1) % dimensions.size());
        var player = minecraft.player;
        boolean local = next.equals(player.level().dimension().location().toString());
        terrain.reset(next, local ? player.getX() : 0, local ? player.getZ() : 0, 4096);
        if (adsbMode) {
            menu.clearAdsbSnapshot();
            PacketDistributor.sendToServer(new WebTabletActionPayload(menu.containerId, "adsb_dim", next, 0, "", 0));
        }
        fitOnEntry = true;
        mapScroll = 0;
        selectedSite = null;
        selectedFlight = "";
    }
    private void tune() {
        try {
            double mhz = Double.parseDouble(frequency.getValue());
            if (Double.isFinite(mhz)) send("tune", "", (int) Math.round(mhz * 1000));
        } catch (NumberFormatException ignored) { }
        frequency.setFocused(false);
    }
    private void saveConfig() {
        if (!menu.localConfig() || menu.snapshot() == null) return;
        if (!location.getValue().equals(lastLocation)) send("location", location.getValue(), 0);
        if (!background.getValue().equals(lastBackground)) send("background", background.getValue(), 0);
        if (color.getValue().matches("(?i)[0-9a-f]{6}") && !color.getValue().equalsIgnoreCase(lastColor))
            send("color", "", Integer.parseInt(color.getValue(), 16));
    }
    @Override public void onClose() { saveConfig(); stopAudio(); super.onClose(); }
    private boolean leavingMagicDab;
    void returnFromMagicDab() {
        if (menu.laptopMode()) showHome();
        else if (menu.localConfig()) configPage = true;
        else leavingMagicDab = true;
    }
    private void stopAudio() { playing = false; WebTabletAudio.get().stop(); }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (textFocused() && minecraft != null && minecraft.options.keyInventory.matches(key, scan)) return true;
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && textFocused()) {
            if (frequency.isFocused()) tune(); else saveConfig();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
    private boolean textFocused() {
        return frequency.isFocused() || location.isFocused() || background.isFocused() || color.isFocused();
    }
    @Override protected void containerTick() {
        super.containerTick();
        if (homePage) {
            WebTabletAudio.get().stop();
            if (menu.laptopMode() && menu.snapshot() != null) syncConfig(menu.snapshot());
            updateWidgets();
            return;
        }
        if (propagationMode) { WebTabletAudio.get().stop(); updateWidgets(); return; }
        if (worldMapActive()) {
            WebTabletAudio.get().stop();
            var flight = menu.adsbSnapshot();
            if (followFlightDimension && flight != null) {
                followFlightDimension = false;
                terrain.reset(flight.selectedDimension(), flight.centerX(), flight.centerZ(), 4096);
            }
            if (fitOnEntry && fitMap()) fitOnEntry = false;
            terrain.tick(menu.containerId, transmitterMode, menu.tabletMap());
            updateWidgets();
            return;
        }
        SyncWebTabletPayload state = menu.snapshot();
        if (state == null) return;
        if (!state.selected()) leavingMagicDab = false;
        if (state.magicDab() && !configPage && !leavingMagicDab && minecraft.screen == this) {
            stopAudio();
            minecraft.setScreen(new MagicDabScreen(this, menu));
            return;
        }
        String nextFrequency = String.format(Locale.ROOT, "%.3f", state.frequencyKhz() / 1000.0);
        if (!frequency.isFocused() && !frequency.getValue().equals(nextFrequency)) frequency.setValue(nextFrequency);
        syncConfig(state);
        boolean receiving = playing && state.selected() && (!menu.laptopMode() || state.connected());
        if (receiving && !state.drm())
            WebTabletAudio.get().playProfile(minecraft, state.signal(), state.streamUrl(), state.sourceUrl(),
                    com.radiomod.signal.FmAudioProfile.sample(state.signal(), state.signalTenths() / 10.0,
                            state.snrTenths() / 10.0, 200, state.multipathTenths() / 10.0));
        else if (receiving)
            WebTabletAudio.get().play(minecraft, state.drm(), state.signal(),
                    state.signalTenths() / 10.0, state.snrTenths() / 10.0,
                    state.streamUrl(), state.sourceUrl());
        else WebTabletAudio.get().stop();
        play.setMessage(Component.literal(playing ? "■ STOP" : "▶ PLAY"));
        updateWidgets();
    }
    private void syncConfig(SyncWebTabletPayload state) {
        lastLocation = sync(location, lastLocation, state.location());
        lastBackground = sync(background, lastBackground, state.backgroundUrl());
        lastColor = sync(color, lastColor, String.format(Locale.ROOT, "%06X", state.themeColor()));
    }

    private String sync(EditBox box, String previous, String current) {
        if (box.getValue().equals(previous)) box.setValue(current);
        return current;
    }
    private void updateWidgets() {
        volume.visible = false;
        SyncWebTabletPayload state = menu.snapshot();
        home.visible = (!menu.localConfig() || menu.laptopMode()) && !homePage;
        home.setX(leftPos + (worldMapActive() || propagationMode ? 12 : 104));
        webApp.visible = flightApp.visible = propagationApp.visible = homePage;
        if (transmitterApp != null) transmitterApp.visible = homePage;
        mapFit.visible = mapDimension.visible = worldMapActive();
        if (homePage) {
            back.visible = fm.visible = drm.visible = af.visible = down.visible = up.visible = tune.visible = play.visible = false;
            frequency.visible = settings.visible = location.visible = background.visible = color.visible = save.visible = false;
            settings.visible = menu.laptopMode() && state != null && state.selected();
            settings.setMessage(Component.literal("SETTINGS"));
            return;
        }
        if (propagationMode) {
            back.visible = fm.visible = drm.visible = af.visible = down.visible = up.visible = tune.visible = play.visible = false;
            frequency.visible = settings.visible = location.visible = background.visible = color.visible = save.visible = false;
            return;
        }
        if (worldMapActive()) {
            back.visible = fm.visible = drm.visible = af.visible = down.visible = up.visible = tune.visible = play.visible = false;
            frequency.visible = settings.visible = location.visible = background.visible = color.visible = save.visible = false;
            mapDimension.active = adsbMode
                    ? menu.adsbSnapshot() != null && menu.adsbSnapshot().servers().stream()
                            .map(SyncAdsbTabletPayload.Entry::dimension).distinct().limit(2).count() > 1
                    : menu.tabletMap() != null && menu.tabletMap().dimensions().size() > 1;
            String dimension = terrain.dimension();
            if (dimension != null)
                mapDimension.setMessage(Component.literal(fit(dimension.substring(dimension.indexOf(':') + 1), 81)));
            return;
        }
        boolean selected = state != null && state.selected();
        boolean radio = selected && !configPage;
        back.visible = selected && !menu.localConfig();
        fm.visible = drm.visible = down.visible = up.visible = tune.visible = play.visible = radio;
        af.visible = radio && state != null && !state.drm();
        if (state != null && state.drm()) afPage = false;
        if (state != null) af.setMessage(Component.literal("AF " + state.afFrequenciesKhz().size()));
        frequency.visible = radio;
        volume.visible = radio;
        settings.visible = menu.localConfig() && selected;
        settings.setMessage(Component.literal(configPage ? menu.laptopMode() ? "APPS" : "RADIO" : "SETTINGS"));
        location.visible = background.visible = color.visible = save.visible = selected && configPage && menu.localConfig();
        if (state != null) {
            fm.active = state.drm(); drm.active = !state.drm();
            play.active = !menu.laptopMode() || state.connected();
        }
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (worldMapActive() && button == 0) {
            if (terrain.contains(mx, my)) {
                terrain.beginDrag(mx, my);
                return true;
            }
            if (mx >= sidebarX() && mx < leftPos + imageWidth - 10
                    && my >= mapY() + 21 && my < mapY() + 21 + visibleMapRows() * MAP_ROW) {
                var rows = mapRows();
                int index = scrollOffset(rows.size()) + ((int) my - mapY() - 21) / MAP_ROW;
                if (index < rows.size()) rows.get(index).action().run();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (worldMapActive()) {
            fitOnEntry = false;
            if (terrain.contains(mx, my)) terrain.zoom(mx, my, sy);
            else {
                int rows = mapRows().size();
                mapScroll = Math.clamp(scrollOffset(rows) - (int) Math.signum(sy),
                        0, Math.max(0, rows - visibleMapRows()));
            }
            return true;
        }
        SyncWebTabletPayload state = menu.snapshot();
        if (!homePage && !propagationMode && state != null && state.selected() && afPage) {
            int visible = Math.max(1, (imageHeight - 145) / 20);
            afScroll = Math.clamp(afScroll - (int) Math.signum(sy), 0,
                    Math.max(0, state.afFrequenciesKhz().size() - visible));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (worldMapActive() && button == 0 && terrain.drag(mx, my, dx, dy)) {
            fitOnEntry = false;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (worldMapActive() && button == 0 && terrain.dragging()) {
            if (terrain.finishDrag() && terrain.contains(mx, my)) {
                Marker marker = markerAt(mx, my);
                if (marker != null) marker.action().run();
                else if (transmitterMode) selectSite(null);
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    private boolean worldMapActive() {
        var state = menu.snapshot();
        return !menu.localConfig() && !homePage && !propagationMode
                && (adsbMode || transmitterMode || state == null || !state.selected());
    }

    private int mapX() { return leftPos + 10; }
    private int mapY() { return topPos + 40; }
    private int mapWidth() { return imageWidth - Math.min(179, imageWidth / 3) - 25; }
    private int mapHeight() { return imageHeight - 52; }
    private int sidebarX() { return mapX() + mapWidth() + 5; }
    private int visibleMapRows() { return Math.max(0, (mapHeight() - 34) / MAP_ROW); }
    private int scrollOffset(int size) { return Math.clamp(mapScroll, 0, Math.max(0, size - visibleMapRows())); }

    private record Marker(int x, int z, String label, int tint, int iconSize, ResourceLocation icon, Runnable action) {
        private Marker(int x, int z, String label, int tint, int iconSize, Runnable action) {
            this(x, z, label, tint, iconSize, null, action);
        }
    }
    private record MapRow(String name, String detail, int tint, boolean selected, String preview, Runnable action) {
        MapRow(String name, String detail, int tint, boolean selected, Runnable action) {
            this(name, detail, tint, selected, "", action);
        }
    }

    private List<SyncWebTabletPayload.Entry> webservers() {
        var state = menu.snapshot();
        if (state == null) return List.of();
        return state.servers().stream().filter(entry -> entry.dimension().equals(terrain.dimension())).toList();
    }

    private List<TabletMapPayloads.Site> sites() {
        var view = menu.tabletMap();
        return view != null && view.transmitters() && view.dimension().equals(terrain.dimension())
                ? view.sites() : List.of();
    }

    private SyncAdsbTabletPayload flight() {
        var view = menu.adsbSnapshot();
        return view != null && view.selectedDimension().equals(terrain.dimension()) ? view : null;
    }

    private void connect(SyncWebTabletPayload.Entry entry) {
        PacketDistributor.sendToServer(new WebTabletActionPayload(menu.containerId, "select",
                entry.dimension(), entry.pos(), "", 0));
    }

    private void selectSite(Long pos) {
        selectedSite = pos;
        terrain.coverage(pos);
        mapScroll = 0;
    }

    private List<Marker> markers() {
        var markers = new ArrayList<Marker>();
        if (transmitterMode) {
            for (var site : sites()) {
                if (!site.mode().equals("Site")) continue;
                BlockPos pos = BlockPos.of(site.pos());
                boolean selected = Objects.equals(selectedSite, site.pos());
                String power = site.power() < 500 ? "lo" : site.power() < 5000 ? "med" : "hi";
                int size = site.power() < 500 ? 19 : site.power() < 5000 ? 23 : 27;
                var icon = ResourceLocation.fromNamespaceAndPath("radio", "squaremap/tx-" + power + (selected ? "-sel" : "") + ".png");
                markers.add(new Marker(pos.getX(), pos.getZ(), site.label(), 0, size, icon, () -> selectSite(site.pos())));
            }
        } else if (adsbMode) {
            var flight = flight();
            if (flight != null) {
                for (var vor : flight.vors()) {
                    BlockPos pos = BlockPos.of(vor.pos());
                    markers.add(new Marker(pos.getX(), pos.getZ(), String.format(Locale.ROOT, "VOR %s · %.3f MHz%s",
                            vor.identifier(), vor.frequencyKhz() / 1000.0, vor.dme() ? " · DME" : ""),
                            0xFFFFC77C, 5, () -> {}));
                }
                for (var contact : flight.contacts())
                    markers.add(new Marker(contact.x(), contact.z(), contact.identifier() + " · Y " + contact.y(),
                            0xFF67E1D2, selectedFlight.equals(flightKey(contact)) ? 9 : 6,
                            () -> selectedFlight = flightKey(contact)));
            }
        } else {
            for (var entry : webservers()) {
                BlockPos pos = BlockPos.of(entry.pos());
                markers.add(new Marker(pos.getX(), pos.getZ(), entry.location(),
                        entry.magicDab() ? 0xFFC9A3FF : 0xFF71E0B0, 7, () -> connect(entry)));
            }
        }
        return markers;
    }

    private static String flightKey(SyncAdsbRadarPayload.Contact contact) {
        return contact.identifier() + "/" + contact.operator() + "/" + contact.carrier();
    }

    private Marker markerAt(double mx, double my) {
        double nearest = Double.POSITIVE_INFINITY;
        Marker match = null;
        for (Marker marker : markers()) {
            double distance = Math.hypot(mx - terrain.screenX(marker.x()), my - terrain.screenY(marker.z()));
            if (distance <= Math.max(6, marker.iconSize() / 2.0) && distance <= nearest) {
                nearest = distance;
                match = marker;
            }
        }
        return match;
    }

    private boolean fitMap() {
        var markers = markers();
        if (markers.isEmpty()) return false;
        int minX = markers.stream().mapToInt(Marker::x).min().orElseThrow();
        int maxX = markers.stream().mapToInt(Marker::x).max().orElseThrow();
        int minZ = markers.stream().mapToInt(Marker::z).min().orElseThrow();
        int maxZ = markers.stream().mapToInt(Marker::z).max().orElseThrow();
        double span = Math.max(maxZ - (double) minZ, (maxX - (double) minX) * mapHeight() / mapWidth());
        terrain.view((minX + (double) maxX) / 2, (minZ + (double) maxZ) / 2, Math.max(768, span * 1.24));
        return true;
    }

    private List<MapRow> mapRows() {
        var rows = new ArrayList<MapRow>();
        if (transmitterMode) {
            var view = menu.tabletMap();
            boolean current = view != null && Objects.equals(view.coverage(), terrain.coverage());
            if (selectedSite != null) {
                rows.add(new MapRow("‹  All sites", "", MAP_ACCENT, false, () -> selectSite(null)));
                if (current) for (var site : sites()) {
                    if (site.mode().equals("Site")) continue;
                    rows.add(new MapRow(site.label().isBlank() ? site.mode() : site.label(),
                            String.format(Locale.ROOT, "%s  %.3f MHz  %.3f kW", site.mode(), site.frequency() / 1000.0,
                                    site.power() / 1000.0),
                            MAP_ACCENT, Objects.equals(terrain.coverage(), site.pos()), () -> terrain.coverage(site.pos())));
                }
            } else {
                for (var site : sites()) {
                    if (!site.mode().equals("Site")) continue;
                    BlockPos pos = BlockPos.of(site.pos());
                    rows.add(new MapRow(site.label(), pos.toShortString(), MAP_ACCENT, false, () -> {
                        terrain.view(pos.getX(), pos.getZ(), terrain.span());
                        selectSite(site.pos());
                    }));
                }
            }
        } else if (adsbMode) {
            var flight = flight();
            if (flight != null) for (var contact : flight.contacts()) {
                String key = flightKey(contact);
                boolean selected = key.equals(selectedFlight);
                rows.add(new MapRow(contact.identifier(),
                        String.format(Locale.ROOT, "HDG %03d°  %.0f km/h  Y %d",
                                contact.headingDegrees(), contact.speedKmH(), contact.y()),
                        0xFF67E1D2, selected, () -> {
                            selectedFlight = key;
                            terrain.view(contact.x(), contact.z(), terrain.span());
                        }));
            }
        } else {
            for (var entry : webservers()) {
                BlockPos pos = BlockPos.of(entry.pos());
                rows.add(new MapRow(entry.location(),
                        (entry.magicDab() ? "Magic DAB" : "FM-DX") + "  ·  " + pos.getX() + ", " + pos.getZ(),
                        entry.magicDab() ? 0xFFC9A3FF : 0xFF71E0B0, false, entry.previewUrl(), () -> connect(entry)));
            }
        }
        return rows;
    }

    private void renderWorldMap(GuiGraphics g, int mouseX, int mouseY) {
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        g.fill(x, y, x + w, y + h, 0xFF101621);
        g.fill(x + 4, y + 4, x + w - 4, y + 35, MAP_PANEL);
        g.enableScissor(mapX(), mapY(), mapX() + mapWidth(), mapY() + mapHeight());
        terrain.draw(g);
        for (Marker marker : markers()) {
            int mx = terrain.screenX(marker.x()), my = terrain.screenY(marker.z());
            int size = marker.iconSize(), left = mx - size / 2, top = my - size / 2;
            if (marker.icon() != null) {
                g.blit(marker.icon(), left, top, size, size, 0, 0, size, size, size, size);
            } else {
                g.fill(left - 1, top - 1, left + size + 1, top + size + 1, 0xFF111827);
                g.fill(left, top, left + size, top + size, marker.tint());
                if (adsbMode ? size > 7 : terrain.span() <= 4000)
                    g.drawCenteredString(font, fit(marker.label(), 110), mx, top + size + 2, TEXT);
            }
        }
        g.drawString(font, "N ↑", mapX() + 6, mapY() + 5, TEXT);
        g.disableScissor();
        int sidebar = sidebarX(), right = x + w - 10;
        g.fill(sidebar, mapY(), right, mapY() + mapHeight(), MAP_PANEL);
        var rows = mapRows();
        String heading = transmitterMode ? selectedSite == null ? "Transmitter sites" : "Site coverage"
                : adsbMode ? "ADS-B contacts  ·  VOR map" : "Web receivers";
        g.drawString(font, fit(heading, right - sidebar - 12), sidebar + 6, mapY() + 7, MAP_ACCENT, false);
        if (rows.isEmpty()) {
            var flight = flight();
            String empty = transmitterMode ? "No transmitter sites" : adsbMode
                    ? flight == null ? "Connecting…" : flight.connected() ? "No ADS-B contacts" : "No linked receiver"
                    : menu.snapshot() == null ? "Connecting…" : "No webservers here";
            g.drawString(font, fit(empty, right - sidebar - 12), sidebar + 6, mapY() + 25, DIM, false);
        }
        int offset = scrollOffset(rows.size());
        for (int i = 0; i < visibleMapRows() && offset + i < rows.size(); i++) {
            var row = rows.get(offset + i);
            int top = mapY() + 21 + i * MAP_ROW;
            boolean hovered = mouseX >= sidebar && mouseX < right && mouseY >= top && mouseY < top + MAP_ROW;
            g.fill(sidebar + 3, top, right - 3, top + MAP_ROW - 2,
                    row.selected() ? 0xFF334966 : hovered ? 0xFF2A3A51 : 0xFF202A3A);
            g.fill(sidebar + 3, top + 3, sidebar + 5, top + MAP_ROW - 5, row.tint());
            int textX = sidebar + 9;
            boolean preview = !row.preview().isBlank() && right - sidebar > 125;
            if (preview) WebBackgroundCache.draw(g, row.preview(), right - 29, top + 4, 23, 17);
            int textWidth = right - textX - (preview ? 32 : 7);
            g.drawString(font, fit(row.name(), textWidth), textX, top + 4, TEXT, false);
            g.drawString(font, fit(row.detail(), textWidth), textX, top + 15, DIM, false);
        }
        String info = "Drag to pan · Scroll to zoom";
        var view = menu.tabletMap();
        if (transmitterMode && selectedSite != null && view != null && Objects.equals(view.coverage(), terrain.coverage()))
            info = view.plot().length == 0 ? "No cached coverage for this transmitter" : "Cached Squaremap coverage";
        var flight = flight();
        if (adsbMode && flight != null) for (var contact : flight.contacts()) {
            if (flightKey(contact).equals(selectedFlight)) {
                String operator = contact.operator().isBlank() ? contact.carrier() : contact.operator();
                info = String.format(Locale.ROOT, "%s · %s · X %d Y %d Z %d · %.1f dB SNR",
                        contact.identifier(), operator, contact.x(), contact.y(), contact.z(), contact.snrDb());
                break;
            }
        }
        g.drawString(font, fit(info, w - 24), mapX(), y + h - 12, DIM, false);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        if (homePage && menu.laptopMode()) {
            g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF151B26);
            g.fillGradient(leftPos + 5, topPos + 5, leftPos + imageWidth - 5, topPos + imageHeight - 5,
                    0xFF243E53, 0xFF141B2D);
            return;
        }
        if (homePage) { renderHomeBg(g); return; }
        if (propagationMode) { renderPropagationBg(g); return; }
        if (worldMapActive()) { renderWorldMap(g, mouseX, mouseY); return; }
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        SyncWebTabletPayload state = menu.snapshot();
        int panel = panelColor(state == null ? 0x8BD15B : state.themeColor());
        g.fill(x, y, x + w, y + h, 0xFF0B100D);
        if (state != null && state.selected() && !state.backgroundUrl().isBlank()) {
            WebBackgroundCache.draw(g, state.backgroundUrl(), x + 3, y + 3, w - 6, h - 6);
            g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0x8008100A);
        }
        g.fill(x + 4, y + 4, x + w - 4, y + 37, panel);
        if (state == null || !state.selected()) return;
        if (configPage && menu.localConfig()) {
            g.fill(x + 18, y + 56, x + w - 18, y + 269, panel);
            return;
        }
        if (afPage) {
            g.fill(x + 18, y + 48, x + w - 18, y + h - 48, panel);
            return;
        }
        g.fill(x + 18, y + 48, x + w - 18, y + 155, panel);
        g.fill(x + 18, y + 164, x + w / 3 - 4, y + 246, panel);
        g.fill(x + w / 3 + 4, y + 164, x + w * 2 / 3 - 4, y + 246, panel);
        g.fill(x + w * 2 / 3 + 4, y + 164, x + w - 18, y + 246, panel);
        g.fill(x + 18, y + 256, x + w / 2 - 4, y + h - 48, panel);
        g.fill(x + w / 2 + 4, y + 256, x + w - 18, y + h - 48, panel);
    }
    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (homePage && menu.laptopMode()) {
            var state = menu.snapshot();
            g.drawString(font, state == null ? "Radio Laptop" : fit(state.location(), imageWidth - 150),
                    19, 17, TEXT, false);
            g.drawCenteredString(font, state != null && state.connected() ? "Antenna connected"
                    : "Connect an antenna with the Linking Tool", imageWidth / 2, imageHeight / 2 - 47, DIM);
            return;
        }
        if (homePage) { renderHomeLabels(g); return; }
        if (propagationMode) { renderPropagationLabels(g); return; }
        if (worldMapActive()) {
            if (imageWidth >= 260)
                g.drawString(font, fit(transmitterMode ? "Transmitters" : adsbMode ? "Flight Tracking" : "Webservers",
                        imageWidth - 250), 78, 16, TEXT, false);
            return;
        }
        SyncWebTabletPayload state = menu.snapshot();
        if (state == null) { g.drawString(font, "Connecting...", 20, 52, DIM, false); return; }
        int accent = 0xFF000000 | state.themeColor();
        g.drawString(font, state.selected() ? fit(state.location(), imageWidth - 450) : "WEB RECEIVERS",
                state.selected() ? 316 : 210, 16, accent, false);
        if (!state.selected()) return;
        if (configPage && menu.localConfig()) {
            g.drawString(font, "WEBSERVER SETTINGS", 27, 61, accent, false);
            g.drawString(font, "Location", 28, 96, TEXT, false);
            g.drawString(font, "Background", 28, 140, TEXT, false);
            g.drawString(font, "Theme RGB", 28, 184, TEXT, false);
            g.drawString(font, state.connected() ? "Antenna connected" : menu.laptopMode()
                    ? "Connect an antenna with the Linking Tool" : "Link an antenna for stronger reception",
                    28, 263, state.connected() ? accent : DIM, false);
            return;
        }
        if (afPage) { renderAf(g, state, accent); return; }
        renderGraph(g, state, accent);
        int w = imageWidth, one = w / 3;
        g.drawString(font, state.drm() ? "DRM" : "FM", 27, 171, accent, false);
        g.drawString(font, String.format(Locale.ROOT, "%.3f MHz", state.frequencyKhz() / 1000.0),
                28, 199, TEXT, false);
        g.drawString(font, state.drm() ? "SERVICE" : "PS / LOGO", one + 13, 171, accent, false);
        String ps = state.ps().isBlank() ? "—" : state.ps();
        g.drawString(font, fit(ps, one - 32), one + 13, 197, TEXT, false);
        if (state.logo() != null) drawLogo(g, state.logo(), one * 2 - 64, 180, 52);
        g.drawString(font, "SIGNAL", one * 2 + 13, 171, accent, false);
        g.drawString(font, String.format(Locale.ROOT, "%.1f dBµV", state.signalTenths() / 10.0),
                one * 2 + 13, 194, TEXT, false);
        g.drawString(font, state.signal() ? String.format(Locale.ROOT, "SNR %.1f dB", state.snrTenths() / 10.0)
                : "NOISE FLOOR", one * 2 + 13, 216, DIM, false);
        g.drawString(font, state.drm() ? "DRM SERVICE" : "PI CODE", 27, 263, accent, false);
        g.drawString(font, state.drm() ? fit(state.ps(), w / 2 - 48)
                : state.pi().isBlank() ? "----" : state.pi() + "  " + state.country(), 28, 286, TEXT, false);
        g.drawString(font, state.drm() ? "TEXT" : "RADIO TEXT / ID", w / 2 + 13, 263, accent, false);
        if (state.identified()) {
            g.drawString(font, fit(state.stationName(),
                    w / 2 - 48), w / 2 + 13, 281, TEXT, false);
            g.drawString(font, state.powerW() + " W  ·  " + state.distance() + " m  ·  "
                    + state.bearing() + "°", w / 2 + 13, 296, DIM, false);
        } else g.drawString(font, state.drm() ? "DRM service" : "Decoding PI and PS...",
                w / 2 + 13, 282, DIM, false);
        if (!state.rt().isBlank()) g.drawString(font, fit(state.rt(), w - (w >= 548 ? 48 : 157)), 26, imageHeight - 61, TEXT, false);
        g.drawString(font, state.drm() ? "0.150–30.000 MHz" : "65.000–108.000 MHz",
                26, imageHeight - 49, DIM, false);
    }
    private void renderAf(GuiGraphics g, SyncWebTabletPayload state, int accent) {
        g.drawString(font, "DECODED ALTERNATIVE FREQUENCIES", 28, 58, accent, false);
        g.drawString(font, "RDS group 0A · " + state.afFrequenciesKhz().size() + " decoded", 28, 75, DIM, false);
        if (state.afFrequenciesKhz().isEmpty())
            g.drawString(font, state.signal() ? "Waiting for AF data..." : "No RDS signal", 28, 103, TEXT, false);
        int visible = Math.max(1, (imageHeight - 145) / 20);
        for (int row = 0; row < visible && row + afScroll < state.afFrequenciesKhz().size(); row++) {
            int khz = state.afFrequenciesKhz().get(row + afScroll);
            int y = 100 + row * 20;
            g.drawString(font, String.format(Locale.ROOT, "%02d   %.3f MHz", row + afScroll + 1, khz / 1000.0),
                    30, y, TEXT, false);
        }
    }
    private static int panelColor(int rgb) {
        int r = (18 * 4 + ((rgb >>> 16) & 255) * 3) / 7;
        int g = (18 * 4 + ((rgb >>> 8) & 255) * 3) / 7;
        int b = (18 * 4 + (rgb & 255) * 3) / 7;
        return 0xD8000000 | (r << 16) | (g << 8) | b;
    }
    private void renderGraph(GuiGraphics g, SyncWebTabletPayload state, int accent) {
        int left = 29, top = 56, width = imageWidth - 58, height = 89;
        g.drawString(font, "SIGNAL HISTORY · 60 s", left + 5, top + 3, accent, false);
        for (int i = 0; i < 60; i++) {
            int sample = state.history()[i];
            if (sample <= -1000) continue;
            int x = left + i * width / 60;
            int y = top + height - 8 - (int) Math.max(0, Math.min(height - 25, (sample / 10.0 + 20) / 120 * (height - 25)));
            g.fill(x, y, x + Math.max(2, width / 60), top + height - 7, (accent & 0x00FFFFFF) | 0x55000000);
            g.fill(x, y, x + Math.max(2, width / 60), y + 2, accent);
        }
        g.drawString(font, !state.signal() ? "NO RECEPTION" : state.drm() ? "DRM" : "BER " + state.ber() + "%",
                left + width - 80, top + 3, DIM, false);
    }
    private String fit(String value, int pixels) { return font.plainSubstrByWidth(value, Math.max(16, pixels)); }
    private void renderPropagationBg(GuiGraphics g) {
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        g.fill(x, y, x + w, y + h, 0xFF101820);
        g.fill(x + 8, y + 8, x + w - 8, y + h - 8, 0xFF173047);
        g.fill(x + 8, y + 8, x + w - 8, y + 42, 0xFF234969);
        for (int i = 0; i < 4; i++)
            g.fill(x + 18, y + 54 + i * 70, x + w - 18, y + 111 + i * 70, 0xFF22425B);
    }
    private void renderPropagationLabels(GuiGraphics g) {
        SyncPropagationPayload state = menu.propagationSnapshot();
        String[] names = {"METEOR SCATTER", "SPORADIC-E", "TROPOSPHERIC", "AURORASCATTER"};
        String[] values = state == null ? new String[]{"Loading...", "Loading...", "Loading...", "Loading..."}
                : new String[]{state.meteor(), state.sporadic(), state.tropo(), state.aurora()};
        g.drawString(font, "PROPAGATION", 20, 18, TEXT, false);
        for (int i = 0; i < 4; i++) {
            int row = 63 + i * 70;
            g.drawString(font, names[i], 28, row, 0xFF99D9F1, false);
            String message = values[i];
            var lines = font.split(Component.literal(message), imageWidth - 70);
            for (int line = 0; line < Math.min(2, lines.size()); line++)
                g.drawString(font, lines.get(line), 28, row + 18 + line * 12, TEXT, false);
        }
        g.drawString(font, "Rates are set with /radiomod <type> rate <value> by operators.",
                22, imageHeight - 28, DIM, false);
    }
    private Button appIcon(int index, String label, int tint, Runnable action) {
        int spacing = Math.min(87, (imageWidth - 24) / 4);
        int x = leftPos + imageWidth / 2 + (index * 2 - 3) * spacing / 2 - 21;
        int y = topPos + imageHeight / 2 - 35;
        return addRenderableWidget(new Button(x, y, 42, 42, Component.literal(label), b -> action.run(), message -> message.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                int x = getX(), y = getY();
                g.fill(x + 3, y, x + 39, y + 42, tint);
                g.fill(x, y + 3, x + 42, y + 39, tint);
                if (isHoveredOrFocused()) g.renderOutline(x, y, 42, 42, 0xFFBCD7FF);
                drawAppGlyph(g, index, x + 21, y + 21);
            }
        });
    }

    private static void drawAppGlyph(GuiGraphics g, int index, int x, int y) {
        int ink = 0xFFF0F6FF;
        switch (index) {
            case 0 -> {
                g.renderOutline(x - 11, y - 8, 22, 14, ink);
                g.fill(x - 5, y + 8, x + 5, y + 10, ink);
                g.fill(x - 1, y + 4, x + 1, y + 9, ink);
                g.fill(x - 7, y, x - 1, y + 2, ink);
            }
            case 1 -> {
                g.fill(x - 1, y - 7, x + 2, y + 11, ink);
                g.fill(x - 6, y + 9, x + 7, y + 11, ink);
                g.renderOutline(x - 7, y - 10, 14, 11, ink);
                g.fill(x - 11, y - 7, x - 9, y + 3, ink);
                g.fill(x + 9, y - 7, x + 11, y + 3, ink);
            }
            case 2 -> {
                g.fill(x - 1, y - 11, x + 2, y + 10, ink);
                g.fill(x - 11, y - 2, x + 12, y + 1, ink);
                g.fill(x - 5, y + 6, x + 6, y + 9, ink);
            }
            case 3 -> {
                for (int i = 0; i < 5; i++) {
                    int bar = 4 + (4 - Math.abs(2 - i) * 2) * 4;
                    g.fill(x - 10 + i * 4, y - bar / 2, x - 8 + i * 4, y + bar / 2, ink);
                }
            }
        }
    }

    private void renderHomeBg(GuiGraphics g) {
        g.fillGradient(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF24384E, 0xFF101A29);
        g.fill(leftPos + 8, topPos + 39, leftPos + imageWidth - 8, topPos + 40, 0xFF49617C);
    }

    private void renderHomeLabels(GuiGraphics g) {
        g.drawString(font, "Radio+ Tablet", 16, 16, TEXT, false);
        for (Button icon : List.of(webApp, transmitterApp, flightApp, propagationApp))
            g.drawCenteredString(font, icon.getMessage(), icon.getX() - leftPos + 21, icon.getY() - topPos + 49, TEXT);
    }
    private void renderTabletBezel(GuiGraphics g) {
        if (menu.localConfig()) return;
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        g.fill(x, y, x + w, y + 3, 0xFF050A0E);
        g.fill(x, y + h - 4, x + w, y + h, 0xFF050A0E);
        g.fill(x, y, x + 4, y + h, 0xFF050A0E);
        g.fill(x + w - 4, y, x + w, y + h, 0xFF050A0E);
        g.fill(x + w / 2 - 2, y + 1, x + w / 2 + 2, y + 3, 0xFF51728B);
    }
    private static void drawLogo(GuiGraphics g, int[] pixels, int x, int y, int size) {
        if (pixels.length != 4096) return;
        for (int py = 0; py < 64; py++) for (int px = 0; px < 64; px++) {
            int color = pixels[py * 64 + px];
            if ((color >>> 24) == 0) continue;
            int x0 = x + px * size / 64, x1 = x + (px + 1) * size / 64;
            int y0 = y + py * size / 64, y1 = y + (py + 1) * size / 64;
            if (x1 > x0 && y1 > y0) g.fill(x0, y0, x1, y1, color);
        }
    }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g, mouseX, mouseY, partial);
        super.render(g, mouseX, mouseY, partial);
        renderTabletBezel(g);
        renderTooltip(g, mouseX, mouseY);
        if (worldMapActive() && !terrain.dragging() && terrain.contains(mouseX, mouseY)) {
            Marker marker = markerAt(mouseX, mouseY);
            if (marker != null) g.renderTooltip(font, Component.literal(marker.label()), mouseX, mouseY);
        }
    }

    @Override public void removed() {
        terrain.close();
        super.removed();
    }
}
