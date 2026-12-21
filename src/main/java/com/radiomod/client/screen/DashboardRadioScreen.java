package com.radiomod.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.radiomod.Radio;
import com.radiomod.item.RadioItem;
import com.radiomod.menu.Dx3Menu;
import com.radiomod.network.Dx3Station;
import com.radiomod.network.SelectDx3StationPayload;
import com.radiomod.network.SyncDx3PlayerPayload;
import com.radiomod.signal.DabChannel;
import com.radiomod.signal.Dx3PlayerState;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class DashboardRadioScreen extends AbstractContainerScreen<Dx3Menu> {
    private static final int BLUE = 0xFF27B5FF, WHITE = 0xFFF5F6FA, GRAY = 0xFFADB5C6;
    private static final int ACTIVE_BLUE = 0xFF0095E8, SELECTED_ROW = 0xFF075CB1;
    private static final int PANEL = 0xFF121824, ROW = 25;
    private static final int FM_MIN = 65_000, FM_MAX = 108_000, FM_STEP = 100;
    private static final String[] BANDS = {"All", "FM", "DAB"};
    private static final int GRID_LEFT = 85, GRID_TOP = 43, TILE_HEIGHT = 77;
    private static DashboardRadioScreen pinned;
    private enum Page { PLAYER, STATIONS, FAVORITES, TUNER, SETUP }
    private enum Dropdown { SORT, BAND }
    private Page page = Page.PLAYER;
    private Dropdown dropdown;
    private final DabArtworkView artwork = new DabArtworkView();
    private final Properties favorites = new Properties();
    private final HashMap<String, int[]> favoriteLogos = new HashMap<>();
    private record LogoTexture(int[] pixels, ResourceLocation location) {}
    private final LinkedHashMap<String, LogoTexture> stationTextures = new LinkedHashMap<>(32, .75f, true);
    private final Path favoritesFile;
    private final ArrayList<Button> controls = new ArrayList<>();
    private boolean scan, byFrequency;
    private int band, scroll, scanTicks;
    private boolean draggingFm;
    private int fmPoint;
    private List<Dx3Station> lastCatalog;
    private EditBox tuning;
    private Button favoriteButton;
    private RadioVolumeSlider volume;
    private String tuneError = "";

    public DashboardRadioScreen(Dx3Menu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        favoritesFile = Minecraft.getInstance().gameDirectory.toPath().resolve("config")
                .resolve("radio-dashboard-" + inventory.player.getUUID() + ".properties");
        if (Files.isRegularFile(favoritesFile)) {
            try (var input = Files.newInputStream(favoritesFile)) { favorites.load(input); }
            catch (IOException | IllegalArgumentException error) { Radio.LOGGER.warn("Could not read dashboard favorites", error); }
        }
    }

    @Override protected void init() {
        imageWidth = Math.min(484, width - 8);
        imageHeight = Math.min(266, height - 8);
        super.init();
        controls.clear();
        tuning = null;
        favoriteButton = null;
        volume = null;
        int spacing = Math.max(12, Math.min(42, (imageHeight - 76) / 4));
        iconButton("Favorites", "♡", 15, 41, 44, spacing - 3, true, page == Page.FAVORITES, () -> setPage(Page.FAVORITES));
        iconButton("Now playing", "♫", 15, 41 + spacing, 44, spacing - 3, true, page == Page.PLAYER, () -> setPage(Page.PLAYER));
        iconButton("Stations", "stations", 15, 41 + spacing * 2, 44, spacing - 3, true,
                page == Page.STATIONS || page == Page.TUNER, () -> setPage(Page.STATIONS));
        iconButton("Settings", "⚙", 15, 41 + spacing * 3, 44, spacing - 3, true, page == Page.SETUP, () -> setPage(Page.SETUP));
        boolean pinned = RadioItem.isDx3Pinned(minecraft.player);
        iconButton(pinned ? "Unpin" : "Pin", "pin", 15, imageHeight - 32, 44, 24, true, pinned, () -> {
            boolean on = !RadioItem.isDx3Pinned(minecraft.player);
            RadioItem.setDx3Pinned(minecraft.player, on);
            send(Dx3Menu.pinHudButton(on));
            if (!on) clearPin();
            rebuildWidgets();
        });
        int right = imageWidth - 10;
        if (page == Page.STATIONS || page == Page.FAVORITES) {
            button((byFrequency ? "Frequency" : "Name") + " ▾", right - 154, 10, 70,
                    () -> toggleDropdown(Dropdown.SORT));
            button(BANDS[band] + " ▾", right - 79, 10, 43, () -> toggleDropdown(Dropdown.BAND));
            button("Waveform", right - 31, 10, 31, () -> setPage(Page.TUNER))
                    .setTooltip(Tooltip.create(Component.literal("Direct tuning")));
            if (dropdown == Dropdown.SORT) {
                dropdownOption("Name", right - 154, 30, 70, !byFrequency, () -> byFrequency = false);
                dropdownOption("Frequency", right - 154, 48, 70, byFrequency, () -> byFrequency = true);
            } else if (dropdown == Dropdown.BAND) {
                for (int i = 0; i < BANDS.length; i++) {
                    int option = i;
                    dropdownOption(BANDS[i], right - 79, 30 + 18 * i, 43, band == i, () -> band = option);
                }
            }
        } else if (page == Page.PLAYER) {
            button("|◀", 90, imageHeight - 32, 24, () -> step(-1));
            boolean muted = RadioItem.isMuted(minecraft.player);
            iconButton(muted ? "Unmute" : "Mute", muted ? "muted" : "speaker",
                    127, imageHeight - 32, 36, 24, false, muted, () -> {
                boolean next = !RadioItem.isMuted(minecraft.player);
                RadioItem.setMuted(minecraft.player, next);
                send(Dx3Menu.dashboardMuteButton(next));
                rebuildWidgets();
            });
            button("▶|", 175, imageHeight - 32, 24, () -> step(1));
            button(scan ? "Stop scan" : "SCAN", right - 59, imageHeight - 32, 59, () -> {
                scan = !scan;
                scanTicks = 0;
                rebuildWidgets();
            });
            favoriteButton = addControl("♡ Favorite", "favorite", right - 74, 10, 74, 18, false, false, () -> {
                var station = currentStation();
                if (station != null) toggleFavorite(station);
                updateFavoriteButton();
            });
            updateFavoriteButton();
        } else if (page == Page.TUNER) {
            tuning = new EditBox(font, leftPos + 91, topPos + 62, Math.max(50, imageWidth - 179), 20,
                    Component.literal("FM frequency or DAB channel"));
            tuning.setHint(Component.literal("e.g. 101.5 or 12C"));
            tuning.setMaxLength(10);
            tuning.setValue(RadioItem.getMode(minecraft.player) == RadioItem.MODE_DAB
                    ? DabChannel.byIndex(RadioItem.getDabChannelIndex(minecraft.player)).label()
                    : fmText(fmPoint));
            addRenderableWidget(tuning);
            button("Tune", right - 56, 63, 56, this::tune);
        } else {
            volume = addRenderableWidget(RadioVolumeSlider.dx3(leftPos + 91, topPos + 60,
                    Math.min(156, imageWidth - 104), 17, menu));
            button("Clear SPI logos", 91, 94, 103, () -> send(Dx3Menu.RESET_SPI_CACHE));
        }
    }

    private void toggleDropdown(Dropdown target) {
        dropdown = dropdown == target ? null : target;
        rebuildWidgets();
    }

    private void dropdownOption(String name, int x, int y, int width, boolean selected, Runnable choose) {
        addControl(name, "option", x, y, width, 18, false, selected, () -> {
            choose.run();
            dropdown = null;
            scroll = 0;
            rebuildWidgets();
        });
    }

    private void iconButton(String label, String icon, int x, int y, int w, int h,
                            boolean navigation, boolean selected, Runnable action) {
        addControl(label, icon, x, y, w, h, navigation, selected, action)
                .setTooltip(Tooltip.create(Component.literal(label)));
    }

    private Button button(String text, int x, int y, int w, Runnable action) {
        int height = page == Page.PLAYER && y == imageHeight - 32 ? 24 : 18;
        return addControl(text, "", x, y, w, height, false, false, action);
    }

    private Button addControl(String text, String icon, int x, int y, int w, int h,
                              boolean navigation, boolean selected, Runnable action) {
        Button button = new Button(leftPos + x, topPos + y, w, h, Component.literal(text),
                ignored -> action.run(), message -> message.get()) {
            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
                int x = getX(), y = getY();
                boolean hover = isHoveredOrFocused();
                if (icon.equals("option")) {
                    g.fill(x, y, x + w, y + h, selected ? SELECTED_ROW : hover ? 0xFF27354B : PANEL);
                    g.drawString(font, getMessage(), x + 5, y + 5, WHITE, false);
                    return;
                }
                if (navigation) {
                    if (selected || hover) {
                        rounded(g, x, y, w, h, 5, selected ? ACTIVE_BLUE : 0xFF232E40);
                    }
                    drawIcon(g, icon, x + w / 2, y + h / 2, selected ? 0xFF06192C : WHITE, h >= 22);
                    return;
                }
                boolean favorited = icon.equals("favorite") && getMessage().getString().startsWith("♥");
                boolean enabled = selected || text.equals("Stop scan") || favorited;
                rounded(g, x, y, w, h, h / 2, enabled ? BLUE : 0xFF354050);
                rounded(g, x + 1, y + 1, w - 2, h - 2, h / 2 - 1,
                        favorited ? SELECTED_ROW : enabled ? 0xFF0C3B65 : hover ? 0xFF27354B : 0xFF181E2A);
                if (text.equals("Waveform")) waveform(g, x + w / 2, y + h / 2, WHITE);
                else if (!icon.isEmpty() && !icon.equals("favorite")) drawIcon(g, icon, x + w / 2, y + h / 2, WHITE, false);
                else g.drawCenteredString(font, getMessage(), x + w / 2, y + (h - 8) / 2, WHITE);
            }
        };
        controls.add(button);
        return addRenderableWidget(button);
    }

    private void drawIcon(GuiGraphics g, String icon, int x, int y, int color, boolean large) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        if (large) g.pose().scale(1.65f, 1.65f, 1);
        switch (icon) {
            case "stations" -> {
                g.renderOutline(-6, -3, 12, 8, color);
                g.fill(-4, -1, -1, 2, color);
                g.fill(1, -1, 4, 0, color);
                g.fill(1, 1, 4, 2, color);
                g.fill(-4, -5, 2, -4, color);
            }
            case "pin" -> {
                g.fill(-3, -5, 4, -4, color);
                g.fill(-2, -4, 3, 0, color);
                g.fill(-4, 0, 5, 1, color);
                g.fill(0, 1, 1, 5, color);
            }
            case "speaker", "muted" -> {
                g.fill(-6, -2, -2, 2, color);
                g.fill(-2, -3, 0, 3, color);
                g.fill(0, -4, 1, 4, color);
                if (icon.equals("muted")) {
                    for (int i = 0; i < 5; i++) {
                        g.fill(3 + i, -2 + i, 4 + i, -1 + i, color);
                        g.fill(7 - i, -2 + i, 8 - i, -1 + i, color);
                    }
                } else {
                    g.fill(3, -2, 4, 2, color);
                    g.fill(6, -4, 7, 4, color);
                }
            }
            default -> g.drawString(font, icon, -font.width(icon) / 2, -4, color, false);
        }
        g.pose().popPose();
    }

    private static void rounded(GuiGraphics g, int x, int y, int width, int height, int radius, int color) {
        g.fill(x, y + radius, x + width, y + height - radius, color);
        for (int row = 0; row < radius; row++) {
            double fromCenter = radius - row - .5;
            int inset = radius - (int) Math.round(Math.sqrt(radius * radius - fromCenter * fromCenter));
            g.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
            g.fill(x + inset, y + height - row - 1, x + width - inset, y + height - row, color);
        }
    }

    private static void waveform(GuiGraphics g, int x, int y, int color) {
        for (int i = -2; i <= 2; i++) {
            int height = 5 - 2 * Math.abs(i);
            g.fill(x + 3 * i - 1, y - height, x + 3 * i + 1, y + height, color);
        }
    }

    private void setPage(Page page) {
        this.page = page;
        dropdown = null;
        draggingFm = false;
        if (page == Page.TUNER) fmPoint = Math.clamp(RadioItem.getFrequencyKhz(minecraft.player), FM_MIN, FM_MAX);
        scroll = 0;
        rebuildWidgets();
    }

    private void send(int button) {
        if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    private void tune() {
        String value = tuning.getValue().strip();
        for (int i = 0; i < DabChannel.size(); i++) {
            if (DabChannel.byIndex(i).label().equalsIgnoreCase(value)) {
                for (var station : menu.getStations()) {
                    if (station.dab() && station.tuning() == i) {
                        select(station);
                        tuneError = "";
                        setPage(Page.PLAYER);
                        return;
                    }
                }
                manualTune(true, i);
                setPage(Page.PLAYER);
                return;
            }
        }
        try {
            double mhz = Double.parseDouble(value.replace(',', '.'));
            if (mhz * 1000 >= FM_MIN && mhz * 1000 <= FM_MAX) {
                manualTune(false, (int) Math.round(mhz * 1000));
                setPage(Page.PLAYER);
                return;
            }
        } catch (NumberFormatException ignored) { }
        tuneError = "Use 65–108 MHz or a DAB channel.";
    }

    private void manualTune(boolean dab, int value) {
        scan = false;
        var player = minecraft.player;
        RadioItem.setDx3Selected(player, true);
        RadioItem.setMode(player, dab ? RadioItem.MODE_DAB : RadioItem.MODE_FM);
        if (dab) RadioItem.setDabChannelIndex(player, value);
        else RadioItem.setFrequencyKhz(player, value);
        RadioItem.setDx3FmPi(player, "");
        RadioItem.setDx3LinkId(player, "");
        RadioItem.setDabStation(player, "", "");
        send((dab ? Dx3Menu.DASHBOARD_DAB : Dx3Menu.DASHBOARD_FM) + value);
        tuneError = "";
    }

    private static String fmText(int khz) {
        return String.format(Locale.ROOT, "%.3f", khz / 1000.0);
    }

    private int fmTrackLeft() { return leftPos + 96; }
    private int fmTrackRight() { return leftPos + Math.max(100, imageWidth - 23); }
    private int fmTrackY() { return topPos + Math.min(125, imageHeight - 22); }

    private void moveFmPoint(double mouseX) {
        double position = Math.clamp((mouseX - fmTrackLeft()) / (fmTrackRight() - fmTrackLeft()), 0.0, 1.0);
        fmPoint = FM_MIN + (int) Math.round(position * (FM_MAX - FM_MIN) / FM_STEP) * FM_STEP;
        tuning.setValue(fmText(fmPoint));
        tuneError = "";
    }

    private static String key(Dx3Station station) {
        return station.type() + "/" + (station.sid().isBlank() ? station.tuning() : station.sid());
    }

    private void toggleFavorite(Dx3Station station) {
        String key = key(station);
        if (favorites.containsKey(key)) {
            favorites.remove(key);
            favorites.remove("tuning." + key);
            favorites.remove("logo." + key);
            favoriteLogos.remove(key);
        } else {
            favorites.setProperty(key, station.label());
            rememberTuning(station);
            rememberLogo(key, station.logoPixels());
        }
        saveFavorites();
    }

    private boolean rememberLogo(String id, int[] pixels) {
        if (pixels == null || pixels.length == 0 || Arrays.equals(savedLogo(id), pixels)) return false;
        ByteBuffer data = ByteBuffer.allocate(pixels.length * Integer.BYTES);
        for (int pixel : pixels) data.putInt(pixel);
        favorites.setProperty("logo." + id, Base64.getEncoder().encodeToString(data.array()));
        favoriteLogos.put(id, pixels);
        return true;
    }

    private int[] savedLogo(String id) {
        return favoriteLogos.computeIfAbsent(id, key -> {
            String value = favorites.getProperty("logo." + key, "");
            if (value.isEmpty() || value.length() > 5_464) return new int[0];
            try {
                var data = ByteBuffer.wrap(Base64.getDecoder().decode(value)).asIntBuffer();
                if (data.remaining() != 256 && data.remaining() != 1024) return new int[0];
                int[] pixels = new int[data.remaining()];
                data.get(pixels);
                return pixels;
            } catch (IllegalArgumentException ignored) {
                return new int[0];
            }
        });
    }

    private void rememberTuning(Dx3Station station) {
        favorites.setProperty("tuning." + key(station), station.tuning() + "/" + station.mux());
    }

    private void saveFavorites() {
        try {
            Files.createDirectories(favoritesFile.getParent());
            try (var out = Files.newOutputStream(favoritesFile)) { favorites.store(out, "Radio+ dashboard favorites"); }
        } catch (IOException error) {
            Radio.LOGGER.warn("Could not save dashboard favorites", error);
        }
    }

    private ArrayList<Dx3Station> stations(boolean onlyFavorites) {
        var result = new ArrayList<Dx3Station>();
        var catalog = menu.getStations();
        if (onlyFavorites) {
            for (String id : favorites.stringPropertyNames()) {
                if (!id.startsWith("FM/") && !id.startsWith("DAB/")) continue;
                Dx3Station stored = savedStation(id);
                Dx3Station available = catalog.stream().filter(station -> key(station).equals(id)
                        && (stored == null || sameTuning(stored, station))).findFirst().orElse(null);
                if (available != null) result.add(available);
                else if (stored != null) result.add(stored);
            }
        } else {
            result.addAll(catalog);
        }
        result.removeIf(station -> station.fmPlus() || (band == 1 && station.dab()) || (band == 2 && !station.dab()));
        result.sort(byFrequency ? Comparator.comparingInt(DashboardRadioScreen::frequency)
                : Comparator.comparing(Dx3Station::sortName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private Dx3Station savedStation(String id) {
        boolean dab = id.startsWith("DAB/");
        String identity = id.substring(id.indexOf('/') + 1);
        String value = favorites.getProperty("tuning." + id, dab ? "" : identity);
        String[] parts = value.split("/", 2);
        try {
            int tuning = Integer.parseInt(parts[0]);
            if (dab ? tuning < 0 || tuning >= DabChannel.size() || parts.length < 2
                    : tuning < FM_MIN || tuning > FM_MAX) return null;
            String label = favorites.getProperty(id);
            return new Dx3Station(dab, tuning, !dab && identity.equals(Integer.toString(tuning)) ? "" : identity,
                    dab ? parts[1] : "", label, label,
                    (dab ? DabChannel.byIndex(tuning).label() : fmText(tuning) + " MHz") + " · Out of range", savedLogo(id));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static boolean sameTuning(Dx3Station first, Dx3Station second) {
        return first.tuning() == second.tuning() && first.mux().equals(second.mux());
    }

    private static int frequency(Dx3Station station) {
        return station.dab() ? DabChannel.byIndex(station.tuning()).frequencyKhz() : station.tuning();
    }

    private Dx3Station currentStation() {
        var player = minecraft.player;
        boolean dab = RadioItem.getMode(player) == RadioItem.MODE_DAB;
        Dx3Station unidentified = null;
        for (var station : menu.getStations()) {
            if (!matchesTuner(station, dab)) continue;
            if (dab || !station.sid().isBlank()) return station;
            unidentified = station;
        }
        for (String id : favorites.stringPropertyNames()) {
            if (!id.startsWith(dab ? "DAB/" : "FM/")) continue;
            var station = savedStation(id);
            if (station != null && matchesTuner(station, dab)) return station;
        }
        return unidentified;
    }

    private boolean matchesTuner(Dx3Station station, boolean dab) {
        var player = minecraft.player;
        if (station.fmPlus() || station.dab() != dab) return false;
        return dab ? station.tuning() == RadioItem.getDabChannelIndex(player)
                && station.sid().equalsIgnoreCase(RadioItem.getDabStationSid(player))
                && station.mux().equals(RadioItem.getDabStationMux(player))
                : station.tuning() == RadioItem.getFrequencyKhz(player);
    }

    private void selectFavorite(Dx3Station station) {
        scan = false;
        if (!station.dab()) {
            manualTune(false, station.tuning());
        } else {
            var player = minecraft.player;
            RadioItem.setDx3Selected(player, true);
            RadioItem.setMode(player, RadioItem.MODE_DAB);
            RadioItem.setDx3FmPi(player, "");
            RadioItem.setDx3LinkId(player, "");
            RadioItem.setDabChannelIndex(player, station.tuning());
            RadioItem.setDabStation(player, station.mux(), station.sid());
            PacketDistributor.sendToServer(new SelectDx3StationPayload(menu.containerId, -1, true,
                    station.tuning(), station.sid(), station.mux()));
        }
    }

    private void select(Dx3Station station) {
        int index = menu.getStations().indexOf(station);
        if (index < 0) return;
        var player = minecraft.player;
        RadioItem.setDx3Selected(player, true);
        RadioItem.setMode(player, station.dab() ? RadioItem.MODE_DAB : RadioItem.MODE_FM);
        RadioItem.setDx3LinkId(player, "");
        if (station.dab()) {
            RadioItem.setDx3FmPi(player, "");
            RadioItem.setDabChannelIndex(player, station.tuning());
            RadioItem.setDabStation(player, station.mux(), station.sid());
        } else {
            RadioItem.setFrequencyKhz(player, station.tuning());
            RadioItem.setDx3FmPi(player, station.sid());
        }
        PacketDistributor.sendToServer(new SelectDx3StationPayload(menu.containerId, index, station.dab(),
                station.tuning(), station.sid(), station.mux()));
    }

    private void step(int direction) {
        var list = stations(false);
        if (list.isEmpty()) return;
        int index = list.indexOf(currentStation());
        select(list.get(index < 0 ? (direction > 0 ? 0 : list.size() - 1)
                : Math.floorMod(index + direction, list.size())));
    }

    @Override protected void containerTick() {
        super.containerTick();
        var catalog = menu.getStations();
        if (lastCatalog != catalog) {
            lastCatalog = catalog;
            boolean changed = false;
            for (var station : catalog) {
                String key = key(station);
                if (!favorites.containsKey(key)) continue;
                if (!favorites.containsKey("tuning." + key)) {
                    rememberTuning(station);
                    changed = true;
                }
                if (rememberLogo(key, station.logoPixels())) changed = true;
            }
            if (changed) saveFavorites();
        }
        if (scan && ++scanTicks >= 200) {
            scanTicks = 0;
            step(1);
        }
        updateFavoriteButton();
    }

    private void updateFavoriteButton() {
        if (favoriteButton == null) return;
        var station = currentStation();
        favoriteButton.active = station != null;
        favoriteButton.setMessage(Component.literal(station != null && favorites.containsKey(key(station))
                ? "♥ Favorite" : "♡ Favorite"));
    }

    private int rowCount() { return Math.max(1, (imageHeight - 51) / ROW); }
    private int tileColumns() { return Math.max(1, (imageWidth - GRID_LEFT - 12) / 72); }
    private int tileRows() { return Math.max(1, (imageHeight - GRID_TOP - 10) / TILE_HEIGHT); }
    private int tileWidth() { return Math.max(1, (imageWidth - GRID_LEFT - 12) / tileColumns()); }
    private int tileSize() { return Math.clamp(Math.min(tileWidth() - 12, imageHeight - GRID_TOP - 29), 12, 54); }
    private int maxScroll(int count) {
        return page == Page.FAVORITES ? Math.max(0, (count + tileColumns() - 1) / tileColumns() - tileRows())
                : Math.max(0, count - rowCount());
    }
    private boolean listPage() { return page == Page.STATIONS || page == Page.FAVORITES; }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (listPage() && x >= leftPos + 80 && x < leftPos + imageWidth && y >= topPos + 38 && y < topPos + imageHeight) {
            scroll = Math.clamp(scroll - (int) Math.signum(vertical), 0,
                    maxScroll(stations(page == Page.FAVORITES).size()));
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (page == Page.TUNER && button == 0 && x >= fmTrackLeft() - 6 && x <= fmTrackRight() + 6
                && Math.abs(y - fmTrackY()) <= 11) {
            draggingFm = true;
            moveFmPoint(x);
            return true;
        }
        if (dropdown != null && button == 0) {
            if (super.mouseClicked(x, y, button)) return true;
            dropdown = null;
            rebuildWidgets();
            return true;
        }
        if (page == Page.FAVORITES && (button == 0 || button == 1) && clickFavorite(x, y, button)) return true;
        if (page == Page.STATIONS && button == 0 && x >= leftPos + 84 && x < leftPos + imageWidth - 9
                && y >= topPos + 40 && y < topPos + 40 + ROW * rowCount()) {
            var list = stations(false);
            int index = scroll + ((int) y - topPos - 40) / ROW;
            if (index < list.size()) {
                var station = list.get(index);
                if (x >= leftPos + imageWidth - 38) toggleFavorite(station);
                else {
                    select(station);
                    setPage(Page.PLAYER);
                }
            }
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    private boolean clickFavorite(double x, double y, int button) {
        int localX = (int) Math.floor(x) - leftPos - GRID_LEFT;
        int localY = (int) Math.floor(y) - topPos - GRID_TOP;
        if (localX < 0 || localX >= tileWidth() * tileColumns()
                || localY < 0 || localY >= tileRows() * TILE_HEIGHT || localY >= imageHeight - GRID_TOP - 6) return false;
        var list = stations(true);
        int index = (Math.min(scroll, maxScroll(list.size())) + localY / TILE_HEIGHT) * tileColumns() + localX / tileWidth();
        if (index >= list.size()) return false;
        if (button == 1) toggleFavorite(list.get(index));
        else {
            selectFavorite(list.get(index));
            setPage(Page.PLAYER);
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingFm && button == 0) {
            moveFmPoint(x);
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (draggingFm && button == 0) {
            draggingFm = false;
            moveFmPoint(x);
            manualTune(false, fmPoint);
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE && dropdown != null) {
            dropdown = null;
            rebuildWidgets();
            return true;
        }
        if (tuning != null && tuning.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { tune(); return true; }
            if (minecraft.options.keyInventory.matches(key, scanCode)) return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        draw(g, menu.getPlayerInfo(), false);
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) { }

    private void draw(GuiGraphics g, SyncDx3PlayerPayload info, boolean hud) {
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        g.fillGradient(x, y, x + w, y + h, 0xFF131A2A, 0xFF080B13);
        g.fill(x, y, x + 75, y + h, 0xFF101521);
        g.fill(x + 74, y + 8, x + 75, y + h - 8, 0xFF262F40);
        if (minecraft.level != null) {
            long day = Math.floorMod(minecraft.level.getDayTime() + 6000L, 24000L);
            String clock = String.format(Locale.ROOT, "%02d:%02d", day / 1000, day % 1000 * 60 / 1000);
            g.drawCenteredString(font, clock, x + 37, y + 11, WHITE);
        }
        for (int i = 0; i < 5; i++) g.fill(x + 24 + i * 6, y + 31 - i * 2, x + 27 + i * 6, y + 33,
                info != null && i < info.signalBars() ? BLUE : 0xFF3A4354);
        if (page == Page.FAVORITES) {
            drawFavorites(g, hud);
            return;
        }
        if (page == Page.STATIONS) {
            g.drawString(font, "Stations", x + 85, y + 15, WHITE, false);
            var list = stations(false);
            int first = Math.min(scroll, Math.max(0, list.size() - rowCount()));
            if (!hud) scroll = first;
            if (list.isEmpty()) g.drawString(font, "No stations in range", x + 87, y + 47, GRAY, false);
            var current = currentStation();
            for (int i = 0; i < rowCount() && first + i < list.size(); i++) {
                var station = list.get(first + i);
                int top = y + 40 + i * ROW;
                if (current != null && key(station).equals(key(current)) && sameTuning(station, current)) {
                    rounded(g, x + 84, top, w - 93, ROW - 2, 5, SELECTED_ROW);
                } else g.fill(x + 86, top + ROW - 2, x + w - 14, top + ROW - 1, 0xFF262F40);
                if (!drawStationLogo(g, station, x + 88, top + 2, 19)) {
                    rounded(g, x + 88, top + 2, 19, 19, 3, PANEL);
                    waveform(g, x + 97, top + 11, BLUE);
                }
                g.drawString(font, font.plainSubstrByWidth(station.label(), Math.max(10, w - 204)), x + 114, top + 3, WHITE, false);
                g.drawString(font, font.plainSubstrByWidth(station.detail(), Math.max(10, w - 204)), x + 114, top + 13, GRAY, false);
                g.drawString(font, station.typeLabel(), x + w - 64, top + 7, GRAY, false);
                g.drawString(font, favorites.containsKey(key(station)) ? "♥" : "♡", x + w - 29, top + 7, BLUE, false);
            }
            return;
        }
        if (page == Page.TUNER || page == Page.SETUP) {
            g.drawString(font, page == Page.TUNER ? "Direct tuning" : "Audio settings", x + 91, y + 16, WHITE, false);
            if (page == Page.TUNER) {
                g.drawString(font, "FM frequency or DAB channel", x + 91, y + 43, GRAY, false);
                if (!tuneError.isEmpty()) g.drawString(font, tuneError, x + 91, y + 91, GRAY, false);
                drawFmTrack(g);
            }
            return;
        }
        g.drawString(font, "Now playing", x + 90, y + 15, BLUE, false);
        int size = Math.clamp(Math.min((w - 105) / 3, (h - 72) / 2), 24, 104);
        int artX = x + 90, artY = y + 42;
        rounded(g, artX, artY, size, size, 6, PANEL);
        var liveArt = hud ? Dx3PlayerState.getArtwork() : null;
        boolean drawn = liveArt != null && liveArt.mot().length > 0
                ? artwork.drawImage(g, liveArt.mot(), artX, artY, size, size)
                : (!hud || liveArt == null) && artwork.draw(g, menu, artX, artY, size);
        if (!drawn && !drawPixels(g, liveArt != null ? liveArt.pixels() : menu.getPlayerLogo(), artX, artY, size)) {
            rounded(g, artX, artY, size, size, 6, ACTIVE_BLUE);
            drawIcon(g, "stations", artX + size / 2, artY + size / 2, 0xFF06192C, true);
        }
        int tx = artX + size + 13;
        int max = Math.max(1, x + w - tx - 10);
        var player = minecraft.player;
        boolean dab = RadioItem.getMode(player) == RadioItem.MODE_DAB;
        String station = info == null ? "" : info.longPs().isBlank() ? info.ps() : info.longPs();
        String tune = dab ? DabChannel.byIndex(RadioItem.getDabChannelIndex(player)).label()
                : String.format(Locale.ROOT, "%.2f MHz", RadioItem.getFrequencyKhz(player) / 1000.0);
        g.drawString(font, (dab ? "DAB  " : "FM  ") + tune, tx, artY + 1, BLUE, false);
        float labelScale = 1.5f;
        int labelWidth = Math.max(1, (int) (max / labelScale));
        if (station.isBlank()) {
            var selected = currentStation();
            station = selected == null ? tune : selected.label();
        }
        var label = Component.literal(station).withStyle(ChatFormatting.BOLD);
        var fitted = font.substrByWidth(label, labelWidth);
        g.pose().pushPose();
        g.pose().translate(tx, artY + 17, 0);
        g.pose().scale(labelScale, labelScale, 1);
        var labelLines = font.split(fitted, labelWidth);
        if (!labelLines.isEmpty()) g.drawString(font, labelLines.getFirst(), 0, 0, WHITE, false);
        g.pose().popPose();
        String title = info == null ? "" : info.title(), artist = info == null ? "" : info.artist();
        String rt = info == null ? "" : info.rt();
        if (title.isBlank() && rt.contains(" - ")) {
            int split = rt.indexOf(" - ");
            artist = rt.substring(0, split);
            title = rt.substring(split + 3);
        }
        if (title.isBlank()) title = rt.isBlank() ? "Radio text unavailable" : rt;
        float textScale = 1.25f;
        int textWidth = Math.max(1, (int) (max / textScale));
        var lines = font.split(Component.literal(title), textWidth);
        int rowSpace = Math.max(0, (int) ((y + h - 36 - artY - 38) / (11 * textScale)));
        int lineCount = Math.min(Math.min(3, lines.size()), Math.max(0, rowSpace - (artist.isBlank() ? 0 : 1)));
        g.pose().pushPose();
        g.pose().translate(tx, artY + 38, 0);
        g.pose().scale(textScale, textScale, 1);
        for (int i = 0; i < lineCount; i++) g.drawString(font, lines.get(i), 0, i * 11, WHITE, false);
        if (!artist.isBlank() && rowSpace > lineCount) g.drawString(font, font.plainSubstrByWidth(artist, textWidth),
                0, lineCount * 11, GRAY, false);
        g.pose().popPose();
    }

    private void drawFavorites(GuiGraphics g, boolean hud) {
        int x = leftPos + GRID_LEFT, y = topPos + GRID_TOP;
        int width = imageWidth - GRID_LEFT - 12;
        g.drawString(font, "Favorites", x, topPos + 15, WHITE, false);
        if (width <= 0) return;
        g.fillGradient(x - 4, y - 5, x + width + 3, topPos + imageHeight - 7, 0xFF17243D, 0xFF0D1424);
        var list = stations(true);
        int first = Math.min(scroll, maxScroll(list.size()));
        if (!hud) scroll = first;
        if (list.isEmpty()) {
            g.drawString(font, "Save stations with the heart button.", x + 8, y + 13, GRAY, false);
            return;
        }
        int columns = tileColumns(), size = tileSize(), step = tileWidth();
        Dx3Station current = currentStation();
        for (int tile = 0; tile < tileRows() * columns && first * columns + tile < list.size(); tile++) {
            var station = list.get(first * columns + tile);
            int center = x + (tile % columns) * step + step / 2;
            int top = y + tile / columns * TILE_HEIGHT;
            int left = center - size / 2;
            boolean selected = current != null && key(station).equals(key(current)) && sameTuning(station, current);
            rounded(g, left - 3, top, size + 6, size + 6, 5, selected ? BLUE : 0xFF465674);
            g.fill(left, top + 3, left + size, top + size + 3, PANEL);
            if (!drawStationLogo(g, station, left, top + 3, size)) {
                drawIcon(g, "stations", center, top + 3 + size / 2, BLUE, size >= 24);
            }
            g.drawCenteredString(font, font.plainSubstrByWidth(station.label(), Math.max(1, step - 6)),
                    center, top + size + 9, selected ? BLUE : WHITE);
        }
        if (maxScroll(list.size()) > 0) {
            int track = Math.max(8, imageHeight - GRID_TOP - 14);
            int thumb = Math.max(8, track * tileRows() / (tileRows() + maxScroll(list.size())));
            int offset = (track - thumb) * first / maxScroll(list.size());
            g.fill(x + width + 3, y, x + width + 5, y + track, PANEL);
            g.fill(x + width + 3, y + offset, x + width + 5, y + offset + thumb, BLUE);
        }
    }

    private boolean drawStationLogo(GuiGraphics g, Dx3Station station, int x, int y, int size) {
        int[] pixels = station.logoPixels();
        if ((pixels == null || pixels.length == 0) && favorites.containsKey(key(station))) pixels = savedLogo(key(station));
        if (pixels == null || pixels.length == 0) return false;
        String id = key(station);
        var logo = stationTextures.get(id);
        int side = (int) Math.sqrt(pixels.length);
        if (logo == null || !Arrays.equals(logo.pixels(), pixels)) {
            var textures = minecraft.getTextureManager();
            if (logo != null) textures.release(logo.location());
            NativeImage image = new NativeImage(side, side, false);
            for (int row = 0; row < side; row++) {
                for (int col = 0; col < side; col++) {
                    int color = pixels[row * side + col];
                    image.setPixelRGBA(col, row, (color & 0xFF00FF00) | (color & 0xFF0000) >>> 16 | (color & 0xFF) << 16);
                }
            }
            var texture = new DynamicTexture(image);
            var location = textures.register("radio_dashboard_logo", texture);
            texture.setFilter(true, false);
            logo = new LogoTexture(pixels, location);
            stationTextures.put(id, logo);
            if (stationTextures.size() > 40) {
                textures.release(stationTextures.pollFirstEntry().getValue().location());
            }
        }
        g.blit(logo.location(), x, y, size, size, 0, 0, side, side, side, side);
        return true;
    }

    private void releaseArtwork() {
        artwork.close();
        stationTextures.values().forEach(logo -> minecraft.getTextureManager().release(logo.location()));
        stationTextures.clear();
    }

    private void drawFmTrack(GuiGraphics g) {
        int left = fmTrackLeft(), right = fmTrackRight(), y = fmTrackY();
        g.fill(left, y, right + 1, y + 2, 0xFF354050);
        for (int mhz = 65; mhz <= 108; mhz++) {
            int tick = left + (int) Math.round((mhz * 1000 - FM_MIN) * (right - left) / (double) (FM_MAX - FM_MIN));
            boolean labeled = mhz == 65 || mhz % 10 == 0 || mhz == 108;
            g.fill(tick, y + 2, tick + 1, y + (labeled ? 10 : 6), labeled ? GRAY : 0xFF354050);
            if (labeled) g.drawCenteredString(font, Integer.toString(mhz), tick, y + 11, GRAY);
        }
        int point = left + (int) Math.round((fmPoint - FM_MIN) * (right - left) / (double) (FM_MAX - FM_MIN));
        rounded(g, point - 5, y - 5, 11, 11, 5, BLUE);
        g.drawCenteredString(font, fmText(fmPoint) + " MHz", Math.clamp(point, left + 31, Math.max(left + 31, right - 31)),
                y - 16, WHITE);
    }

    private static boolean drawPixels(GuiGraphics g, int[] pixels, int x, int y, int size) {
        if (pixels == null || pixels.length == 0) return false;
        int n = (int) Math.sqrt(pixels.length);
        if (n * n != pixels.length) return false;
        int samples = Math.min(n, size);
        for (int row = 0; row < samples; row++) for (int col = 0; col < samples; col++) {
            int color = pixels[row * n / samples * n + col * n / samples];
            if (color >>> 24 != 0) g.fill(x + col * size / samples, y + row * size / samples,
                    x + (col + 1) * size / samples, y + (row + 1) * size / samples, color);
        }
        return true;
    }

    @Override public void onClose() {
        scan = false;
        if (RadioItem.isDx3Pinned(minecraft.player)) {
            clearPin();
            pinned = this;
        }
        super.onClose();
    }

    @Override public void removed() {
        if (pinned != this) releaseArtwork();
        super.removed();
    }

    public static void clearPin() {
        if (pinned != null) pinned.releaseArtwork();
        pinned = null;
    }

    public static boolean renderPin(GuiGraphics g, Minecraft client, int y) {
        var screen = pinned;
        if (screen == null || client.player == null || RadioItem.isTechnisatSelected(client.player)
                || !client.player.getInventory().contains(new net.minecraft.world.item.ItemStack(Radio.DASHBOARD_RADIO_ITEM.get()))) return false;
        if (client.screen != null) return client.screen instanceof DashboardRadioScreen;
        float scale = Math.min(.60f, Math.min((g.guiWidth() - 16f) / screen.imageWidth,
                (g.guiHeight() - y - 8f) / screen.imageHeight));
        if (scale <= 0) return true;
        g.pose().pushPose();
        g.pose().translate(g.guiWidth() - 8 - screen.imageWidth * scale, y, 0);
        g.pose().scale(scale, scale, 1);
        g.pose().translate(-screen.leftPos, -screen.topPos, 0);
        screen.draw(g, Dx3PlayerState.getFresh(), true);
        screen.updateFavoriteButton();
        for (Button button : screen.controls) button.render(g, -1000, -1000, 0);
        if (screen.volume != null) screen.volume.render(g, -1000, -1000, 0);
        if (screen.tuning != null) screen.tuning.render(g, -1000, -1000, 0);
        g.pose().popPose();
        return true;
    }
}
