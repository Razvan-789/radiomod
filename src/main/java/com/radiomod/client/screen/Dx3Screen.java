package com.radiomod.client.screen;

import com.radiomod.Config;
import com.radiomod.Dx3Theme;
import net.minecraft.util.FastColor;
import com.radiomod.client.Dx3SignalIndicator;
import com.radiomod.item.RadioItem;
import com.radiomod.menu.Dx3Menu;
import com.radiomod.network.Dx3Station;
import com.radiomod.network.SelectDx3StationPayload;
import com.radiomod.network.SetDx3LinkModePayload;
import com.radiomod.network.RequestDx3CatalogPayload;
import com.radiomod.network.SyncDx3PlayerPayload;
import com.radiomod.network.SyncDx3ReceiverStatePayload;
import com.radiomod.signal.DabChannel;
import com.radiomod.signal.PtyNames;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

public class Dx3Screen extends AbstractContainerScreen<Dx3Menu> implements TiiMapView.Host {
    private static final int WIDTH = 440;
    private static final int HEIGHT = 314;
    private static final int ROW_TOP = 65;
    private boolean compactList;

    private int rowHeight() { return compactList ? 16 : 32; }
    private int rowCount() { return 192 / rowHeight(); }
    private Dx3Theme theme;
    private int edge;
    private int hoveredPanel;
    private static final int TEXT = 0xFFEDEDFC;
    private static final int DIM = 0xFFADB3C8;

    private enum Filter { FM, DAB, PLUS, ALL, PLAYER, MAP }
    private enum Sort { FREQUENCY, NAME, GROUP }

    private Filter filter = Filter.ALL;
    private Sort sort = Sort.NAME;
    private int firstRow;
    private Button fmTab;
    private Button dabTab;
    private Button plusTab;
    private Button allTab;
    private Button playerTab;
    private Button tiiTab, mapIn, mapOut, mapFit, mapPin;
    private final TiiMapView tiiMap = new TiiMapView();

    @Override public TiiMapView tiiMap() { return tiiMap; }
    @Override public int tiiContainerId() { return menu.containerId; }
    @Override public boolean tiiVisible() { return filter == Filter.MAP; }

    @Override protected void containerTick() {
        super.containerTick();
        if (tiiVisible()) tiiMap.tick(menu.containerId);
    }
    private Button previous;
    private Button next;
    private Button mute;
    private Button pin;
    private Button sortButton;
    private Button linkButton;
    private int shownLinkMode = -1;
    private SyncDx3PlayerPayload cachedFmRds;
    private int cachedFmTuning = -1;

    public Dx3Screen(Dx3Menu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
    }

    private final DabArtworkView dabArtwork = new DabArtworkView();

    @Override
    public void removed() {
        dabArtwork.close();
        tiiMap.close();
        super.removed();
    }

    @Override
    protected void init() {
        super.init();
        if (!menu.isReceiver()) DashboardRadioScreen.clearPin();
        compactList = Config.DX3_COMPACT_LIST.get();
        theme = Config.DX3_THEME.get();
        edge = FastColor.ARGB32.lerp(0.18f, theme.panel(), theme.accent());
        hoveredPanel = FastColor.ARGB32.lerp(0.35f, theme.panel(), theme.selected());
        addRenderableWidget(RadioVolumeSlider.dx3(leftPos + 194, topPos + 293, 148, 14, menu));
        fmTab = tab("FM", Filter.FM, 14, 66);
        dabTab = tab("DAB", Filter.DAB, 84, 66);
        plusTab = tab("FM+", Filter.PLUS, 154, 74);
        allTab = tab("All stations", Filter.ALL, 232, 82);
        playerTab = tab("Now Playing", Filter.PLAYER, 318, 67);
        tiiTab = tab("Map", Filter.MAP, 389, 37);
        mapIn = control(Component.literal("+"), button -> tiiMap.zoom(.8), 14, 269, 32, 20);
        mapOut = control(Component.literal("−"), button -> tiiMap.zoom(1.25), 50, 269, 32, 20);
        mapFit = control(Component.literal("Fit"), button -> tiiMap.fit(), 86, 269, 40, 20);
        mapPin = control(Component.literal("Pin map"), button -> {
            TiiMapView.togglePin();
            updateButtons();
        }, 130, 269, 90, 20);
        control(Component.literal("Settings"), button -> DabArtworkView.openSettings(this, menu),
                337, 10, 66, 18);
        control(Component.literal("×"), button -> onClose(), 408, 10, 20, 18);
        previous = control(Component.literal("‹"), button -> changePage(-1), 14, 269, 32, 20);
        next = control(Component.literal("›"), button -> changePage(1), 50, 269, 32, 20);
        linkButton = control(linkLabel(), button -> {
            if (minecraft != null && minecraft.player != null) {
                int mode = (linkMode() + 1) % 4;
                if (!menu.isReceiver()) RadioItem.setDx3LinkMode(minecraft.player, mode);
                PacketDistributor.sendToServer(new SetDx3LinkModePayload(menu.containerId, mode));
                updateButtons();
            }
        }, 86, 269, 104, 20);
        shownLinkMode = -1;
        mute = control(muteLabel(), button -> {
            if (minecraft != null && minecraft.player != null) {
                if (menu.isReceiver()) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, 1);
                else RadioItem.setMuted(minecraft.player, !RadioItem.isMuted(minecraft.player));
                mute.setMessage(muteLabel());
            }
        }, 349, 269, 78, 20);
        pin = control(Component.literal("PIN"), button -> {
            if (minecraft != null && minecraft.player != null) {
                boolean pinned = !RadioItem.isDx3Pinned(minecraft.player);
                RadioItem.setDx3Pinned(minecraft.player, pinned);
                if (!menu.isReceiver() && minecraft.gameMode != null)
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, Dx3Menu.pinHudButton(pinned));
                updateButtons();
            }
        }, 234, 269, 108, 20);
        sortButton = control(sortLabel(), button -> {
            sort = Sort.values()[(sort.ordinal() + 1) % Sort.values().length];
            firstRow = 0;
            updateButtons();
        }, 194, 269, 148, 20);
        updateButtons();
        PacketDistributor.sendToServer(new RequestDx3CatalogPayload(menu.containerId));
    }

    private Button tab(String label, Filter choice, int x, int width) {
        return addRenderableWidget(new Dx3Button(Component.literal(label), button -> chooseFilter(choice),
                leftPos + x, topPos + 36, width, 20, () -> filter == choice));
    }

    private Button control(Component label, Button.OnPress action, int x, int y, int width, int height) {
        return addRenderableWidget(new Dx3Button(label, action,
                leftPos + x, topPos + y, width, height, () -> false));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fillGradient(x, y, x + WIDTH, y + HEIGHT, theme.top(), theme.bottom());
        graphics.renderOutline(x, y, WIDTH, HEIGHT, edge);
        graphics.fill(x + 1, y + 1, x + WIDTH - 1, y + 32, theme.panel());
        graphics.fill(x + 1, y + 32, x + WIDTH - 1, y + 33, edge);
        graphics.fill(x + 1, y + 264, x + WIDTH - 1, y + 265, edge);
        if (filter == Filter.PLAYER) {
            graphics.fill(x + 14, y + 65, x + WIDTH - 14, y + 165, theme.panel());
            graphics.fill(x + 14, y + 170, x + WIDTH - 14, y + 219, theme.panel());
            graphics.fill(x + 14, y + 224, x + WIDTH - 14, y + 254, theme.panel());
            return;
        }
        if (tiiVisible()) {
            tiiMap.renderWithSidebar(graphics, font, x + 14, y + 63, WIDTH - 28, 194, theme.accent());
            return;
        }
        int count = visibleStations().size();
        for (int row = 0; row < Math.min(rowCount(), Math.max(0, count - firstRow)); row++) {
            int rowY = y + ROW_TOP + row * rowHeight();
            boolean hovered = mouseX >= x + 14 && mouseX < x + WIDTH - 14
                    && mouseY >= rowY && mouseY < rowY + rowHeight() - 2;
            graphics.fill(x + 14, rowY, x + WIDTH - 14, rowY + rowHeight() - 2,
                    hovered ? hoveredPanel : theme.panel());
        }
        if (count > rowCount()) {
            firstRow = Math.min(firstRow, count - rowCount());
            int trackTop = y + ROW_TOP;
            int trackHeight = rowCount() * rowHeight() - 2;
            int thumbHeight = Math.max(18, trackHeight * rowCount() / count);
            int maxFirst = count - rowCount();
            int thumbTop = trackTop + firstRow * (trackHeight - thumbHeight) / maxFirst;
            graphics.fill(x + 420, trackTop, x + 425, trackTop + trackHeight, edge);
            graphics.fill(x + 420, thumbTop, x + 425, thumbTop + thumbHeight, theme.accent());
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, Component.literal(menu.isReceiver() ? "DX3 RECEIVER" : "DX3 RADIO"), 15, 13, TEXT, false);
        if (menu.isReceiver()) {
            SyncDx3ReceiverStatePayload state = menu.getReceiverState();
            graphics.drawString(font, state != null && state.antenna() ? "ANTENNA LINKED" : "WEAK / NO ANTENNA",
                    134, 27, state != null && state.antenna() ? theme.accent() : 0xFFFFB982, false);
        }
        graphics.drawString(font, Component.literal(tiiVisible() ? "MAP" : filter == Filter.PLAYER ? "NOW PLAYING" : "STATIONS"),
                134, 15, theme.accent(), false);
        drawStatus(graphics);
        if (tiiVisible()) return;
        if (filter == Filter.PLAYER) {
            renderPlayer(graphics);
            updateButtons();
            return;
        }
        List<VisibleStation> visible = visibleStations();
        firstRow = Math.min(firstRow, Math.max(0, visible.size() - rowCount()));
        if (visible.isEmpty()) {
            graphics.drawCenteredString(font, Component.literal("No receivable stations"), WIDTH / 2, 150, DIM);
        }
        for (int row = 0; row < rowCount() && firstRow + row < visible.size(); row++) {
            VisibleStation listed = visible.get(firstRow + row);
            Dx3Station station = listed.station();
            int y = ROW_TOP + row * rowHeight();
            if (isSelected(station)) {
                graphics.fill(14, y, 418, y + rowHeight() - 2, theme.selected());
                graphics.fill(15, y + 3, 17, y + rowHeight() - 5, theme.accent());
            }
            if (compactList) {
                graphics.drawString(font, fit(station.label(), 382), 24, y + 3, TEXT, false);
                continue;
            }
            if (station.logoPixels() != null) {
                drawLogo(graphics, station.logoPixels(), 23, y + 7);
            } else {
                graphics.fill(23, y + 7, 39, y + 23, station.dab() ? theme.selected() : hoveredPanel);
                graphics.drawCenteredString(font, fit(station.label(), 12), 31, y + 11, TEXT);
            }
            graphics.drawString(font, fit(station.label(), 285), 48, y + 4, TEXT, false);
            graphics.drawString(font, fit(station.detail(), 300), 48, y + 17, DIM, false);
            graphics.fill(374, y + 8, 413, y + 24, hoveredPanel);
            graphics.drawCenteredString(font, station.typeLabel(), 393, y + 12, theme.accent());
        }
        graphics.drawString(font, visible.isEmpty() ? "0 / 0" : (firstRow + 1) + "–"
                + Math.min(firstRow + rowCount(), visible.size()) + " / " + visible.size(), 54, 275, DIM, false);
        updateButtons();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int x = (int) mouseX - leftPos;
        int y = (int) mouseY - topPos;
        if (tiiVisible()) return tiiMap.click(mouseX, mouseY, button) || super.mouseClicked(mouseX, mouseY, button);
        if (filter == Filter.PLAYER && x >= 29 && x < 93 && y >= 83 && y < 147) {
            Dx3Station station = selectedStation();
            if (station != null && station.dab() && DabArtworkView.openSlideshow(this, menu)) return true;
        }
        if (filter != Filter.PLAYER && x >= 420 && x < 426 && y >= ROW_TOP
                && y < ROW_TOP + rowCount() * rowHeight()) {
            int maxFirst = Math.max(0, visibleStations().size() - rowCount());
            firstRow = Math.min(maxFirst, Math.max(0, (y - ROW_TOP) * maxFirst / (rowCount() * rowHeight())));
            updateButtons();
            return true;
        }
        if (filter == Filter.PLAYER || x < 14 || x >= WIDTH - 14 || y < ROW_TOP || y >= ROW_TOP + rowCount() * rowHeight()) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int row = (y - ROW_TOP) / rowHeight();
        if ((y - ROW_TOP) % rowHeight() >= rowHeight() - 2) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        List<VisibleStation> entries = visibleStations();
        int position = firstRow + row;
        if (position >= entries.size()) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        select(entries.get(position));
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (tiiVisible() && tiiMap.scroll(mouseX, mouseY, scrollY)) return true;
        if (scrollY != 0 && !tiiVisible() && filter != Filter.PLAYER && mouseX >= leftPos + 14 && mouseX < leftPos + WIDTH - 14
                && mouseY >= topPos + ROW_TOP && mouseY < topPos + ROW_TOP + rowCount() * rowHeight()) {
            int amount = Math.max(1, (int) Math.ceil(Math.abs(scrollY)));
            scrollRows(scrollY > 0 ? -amount : amount);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return tiiVisible() && tiiMap.drag(dx, dy, button) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return tiiVisible() && tiiMap.release(button) || super.mouseReleased(x, y, button);
    }

    private void select(VisibleStation listed) {
        if (minecraft == null || minecraft.player == null) {
            return;
        }
        Dx3Station station = listed.station();
        if (menu.isReceiver()) {
            PacketDistributor.sendToServer(new SelectDx3StationPayload(menu.containerId, listed.catalogIndex(),
                    station.dab(), station.tuning(), station.sid(), station.mux()));
            return;
        }
        RadioItem.setDx3Selected(minecraft.player, true);
        if (station.digital()) {
            RadioItem.setMode(minecraft.player, station.fmPlus() ? RadioItem.MODE_FM_PLUS : RadioItem.MODE_DAB);
            RadioItem.setDabChannelIndex(minecraft.player, station.fmPlus() ? 0 : station.tuning());
            RadioItem.setDabStation(minecraft.player, station.mux(), station.sid());
            RadioItem.setDx3FmPi(minecraft.player, "");
            RadioItem.setDx3LinkId(minecraft.player, station.sid());
        } else {
            RadioItem.setMode(minecraft.player, RadioItem.MODE_FM);
            RadioItem.setFrequencyKhz(minecraft.player, station.tuning());
            RadioItem.setDx3FmPi(minecraft.player, station.sid());
            RadioItem.setDx3LinkId(minecraft.player, station.sid());
        }
        PacketDistributor.sendToServer(new SelectDx3StationPayload(menu.containerId, listed.catalogIndex(),
                station.dab(), station.tuning(), station.sid(), station.mux()));
    }

    private List<VisibleStation> visibleStations() {
        List<VisibleStation> result = new ArrayList<>();
        List<Dx3Station> catalog = menu.getStations();
        for (int index = 0; index < catalog.size(); index++) {
            Dx3Station station = catalog.get(index);
            if (filter == Filter.ALL || filter == Filter.DAB && station.dab()
                    || filter == Filter.PLUS && station.fmPlus()
                    || filter == Filter.FM && station.type() == Dx3Station.Type.FM) {
                result.add(new VisibleStation(index, station));
            }
        }
        Comparator<VisibleStation> comparator = switch (sort) {
            case FREQUENCY -> Comparator.comparingInt((VisibleStation entry) -> frequencyKhz(entry.station()))
                    .thenComparing(entry -> entry.station().sortName(), String.CASE_INSENSITIVE_ORDER);
            case NAME -> Comparator.comparing((VisibleStation entry) -> entry.station().sortName(),
                    String.CASE_INSENSITIVE_ORDER).thenComparingInt(entry -> frequencyKhz(entry.station()));
            case GROUP -> Comparator.comparing((VisibleStation entry) -> entry.station().type())
                    .thenComparing(entry -> entry.station().sortName(), String.CASE_INSENSITIVE_ORDER);
        };
        result.sort(comparator);
        return result;
    }

    private static int frequencyKhz(Dx3Station station) {
        return station.dab() ? DabChannel.byIndex(station.tuning()).frequencyKhz() : station.tuning();
    }

    private boolean isSelected(Dx3Station station) {
        if (menu.isReceiver()) {
            SyncDx3ReceiverStatePayload state = menu.getReceiverState();
            if (state == null) return false;
            return station.dab() ? state.dab() && state.channelIndex() == station.tuning()
                    && state.sid().equalsIgnoreCase(station.sid()) && state.mux().equals(station.mux())
                    : !state.dab() && (station.sid().isBlank() ? state.frequencyKhz() == station.tuning()
                    : station.sid().equalsIgnoreCase(state.pi()));
        }
        if (minecraft == null || minecraft.player == null || !RadioItem.isDx3Selected(minecraft.player)) {
            return false;
        }
        if (station.digital()) {
            return RadioItem.getMode(minecraft.player) == (station.fmPlus() ? RadioItem.MODE_FM_PLUS : RadioItem.MODE_DAB)
                    && RadioItem.getDabChannelIndex(minecraft.player) == (station.fmPlus() ? 0 : station.tuning())
                    && RadioItem.getDabStationSid(minecraft.player).equalsIgnoreCase(station.sid())
                    && RadioItem.getDabStationMux(minecraft.player).equals(station.mux());
        }
        return RadioItem.getMode(minecraft.player) == RadioItem.MODE_FM
                && (station.sid().isBlank() ? RadioItem.getFrequencyKhz(minecraft.player) == station.tuning()
                : station.sid().equalsIgnoreCase(RadioItem.getDx3FmPi(minecraft.player)));
    }

    private void chooseFilter(Filter nextFilter) {
        filter = nextFilter;
        if (tiiVisible()) tiiMap.open();
        else tiiMap.release(0);
        firstRow = 0;
        updateButtons();
    }

    private void changePage(int amount) {
        scrollRows(amount * rowCount());
    }

    private void scrollRows(int amount) {
        int maxFirst = Math.max(0, visibleStations().size() - rowCount());
        firstRow = Math.max(0, Math.min(maxFirst, firstRow + amount));
        updateButtons();
    }

    private void updateButtons() {
        if (fmTab == null) {
            return;
        }
        fmTab.active = filter != Filter.FM;
        dabTab.active = filter != Filter.DAB;
        plusTab.active = filter != Filter.PLUS;
        allTab.active = filter != Filter.ALL;
        playerTab.active = filter != Filter.PLAYER;
        tiiTab.active = !tiiVisible();
        mapIn.visible = mapOut.visible = mapFit.visible = tiiVisible();
        mapPin.visible = tiiVisible() && !menu.isReceiver();
        mapPin.setMessage(Component.literal(TiiMapView.isPinned() ? "Unpin map" : "Pin map"));
        previous.visible = filter != Filter.PLAYER && !tiiVisible();
        next.visible = filter != Filter.PLAYER && !tiiVisible();
        previous.active = filter != Filter.PLAYER && firstRow > 0;
        next.active = filter != Filter.PLAYER && firstRow + rowCount() < visibleStations().size();
        sortButton.visible = filter != Filter.PLAYER && !tiiVisible();
        sortButton.setMessage(sortLabel());
        linkButton.visible = !tiiVisible();
        linkButton.setMessage(linkLabel());
        int linkMode = linkMode();
        if (linkMode != shownLinkMode) {
            shownLinkMode = linkMode;
            linkButton.setTooltip(Tooltip.create(Component.literal(switch (linkMode) {
                case RadioItem.DX3_PREFER_DAB -> "Prefer DAB whenever the linked service is receivable";
                case RadioItem.DX3_PREFER_FM -> "Prefer FM whenever the linked service is receivable";
                case RadioItem.DX3_PREFER_QUALITY -> "Prefer DAB above 72 kbps DAB+ or 128 kbps DAB when FM is available";
                default -> "Switch when FM audio deteriorates or DAB reception weakens";
            })));
        }
        mute.setMessage(muteLabel());
        pin.visible = !menu.isReceiver() && filter == Filter.PLAYER && minecraft != null && minecraft.player != null
                && RadioItem.isDx3Selected(minecraft.player);
        pin.setMessage(Component.literal(minecraft != null && minecraft.player != null
                && RadioItem.isDx3Pinned(minecraft.player) ? "UNPIN" : "PIN"));
    }

    private Component sortLabel() {
        return Component.literal("SORT: " + sort.name());
    }

    private Component linkLabel() {
        int mode = linkMode();
        return Component.literal("PREF: " + switch (mode) {
            case RadioItem.DX3_PREFER_DAB -> "DAB";
            case RadioItem.DX3_PREFER_FM -> "FM";
            case RadioItem.DX3_PREFER_QUALITY -> "QUALITY";
            default -> "BALANCED";
        });
    }

    private Component muteLabel() {
        boolean muted = menu.isReceiver() ? menu.getReceiverState() != null && menu.getReceiverState().muted()
                : minecraft != null && minecraft.player != null && RadioItem.isMuted(minecraft.player);
        return Component.literal(muted ? "UNMUTE" : "MUTE");
    }

    private int linkMode() {
        if (menu.isReceiver()) return menu.getReceiverState() == null ? RadioItem.DX3_BALANCED
                : menu.getReceiverState().linkMode();
        return minecraft == null || minecraft.player == null ? RadioItem.DX3_BALANCED
                : RadioItem.getDx3LinkMode(minecraft.player);
    }

    private String fit(String value, int maxWidth) {
        if (font.width(value) <= maxWidth) {
            return value;
        }
        String result = value;
        while (!result.isEmpty() && font.width(result + "…") > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result + "…";
    }

    private void drawStatus(GuiGraphics graphics) {
        SyncDx3PlayerPayload info = menu.getPlayerInfo();
        if (info.ct() && !info.time().isBlank()) {
            graphics.fill(278, 14, 288, 24, theme.accent());
            graphics.fill(280, 16, 286, 22, theme.panel());
            graphics.fill(283, 16, 284, 20, theme.accent());
            graphics.fill(283, 19, 286, 20, theme.accent());
            graphics.drawString(font, info.time(), 292, 15, theme.accent(), false);
        }
        for (int index = 0; index < 5; index++) {
            int barHeight = 3 + index * 2;
            graphics.fill(230 + index * 7, 27 - barHeight, 235 + index * 7, 27,
                    index < info.signalBars() ? theme.accent() : edge);
        }
    }

    private void renderPlayer(GuiGraphics graphics) {
        Dx3Station station = selectedStation();
        SyncDx3PlayerPayload info = menu.getPlayerInfo();
        boolean dab = menu.isReceiver() ? menu.getReceiverState() != null && menu.getReceiverState().dab()
                : minecraft != null && minecraft.player != null && RadioItem.getMode(minecraft.player) == RadioItem.MODE_DAB;
        if (dab) Dx3SignalIndicator.draw(graphics, font, info.snrDb(), WIDTH - 28, 155);
        if (station == null) {
            graphics.drawCenteredString(font, "Select a station from the list", WIDTH / 2, 148, DIM);
            return;
        }
        if (!station.digital() && cachedFmTuning != station.tuning()) cachedFmRds = null;
        if (!station.digital() && info.active() && info.rds()) {
            cachedFmRds = info;
            cachedFmTuning = station.tuning();
        }
        boolean staleFmRds = !station.digital() && !info.rds() && cachedFmRds != null
                && cachedFmTuning == station.tuning();
        SyncDx3PlayerPayload shownRds = staleFmRds ? cachedFmRds : info;
        graphics.fill(25, 79, 97, 151, theme.bottom());
        graphics.renderOutline(25, 79, 72, 72, edge);
        boolean showingArtwork = station.dab() && dabArtwork.draw(graphics, menu, 29, 83, 64);
        if (!showingArtwork && station.digital() && menu.getPlayerLogo() != null) {
            drawLogo(graphics, menu.getPlayerLogo(), 29, 83, 1);
        } else if (!showingArtwork && station.digital() && station.logoPixels() != null) {
            drawLogo(graphics, station.logoPixels(), 29, 83, 4);
        } else if (!showingArtwork) {
            graphics.fill(29, 83, 93, 147, station.dab() ? theme.selected() : hoveredPanel);
            graphics.drawCenteredString(font, station.typeLabel(), 61, 111, TEXT);
        }
        int motProgress = menu.getDabArtwork().progress();
        if (station.dab() && motProgress >= 0) {
            graphics.drawCenteredString(font, motProgress + "%", 61, 154, DIM);
        }
        String name = (info.active() || staleFmRds) && !shownRds.longPs().isBlank() ? shownRds.longPs()
                : (info.active() || staleFmRds) && !shownRds.ps().isBlank() ? shownRds.ps()
                : station.digital() ? station.label()
                : String.format(java.util.Locale.ROOT, "FM %.1f", station.tuning() / 1000.0);
        int primaryColor = staleFmRds ? DIM : TEXT;
        drawCenteredPlayerLine(graphics, name, 261, 83, 300, 1.65f, primaryColor);
        String tuning = station.dab() ? DabChannel.byIndex(station.tuning()).label()
                : String.format(java.util.Locale.ROOT, "%.1f MHz", station.tuning() / 1000.0);
        String source = station.dab() ? station.mux() + "  ·  " + tuning : station.typeLabel() + "  ·  " + tuning;
        drawCenteredPlayerLine(graphics, source, 261, 105, 300, 1, theme.accent());

        String rt = info.active() || staleFmRds ? shownRds.rt() : "";
        boolean hasTrack = !shownRds.title().isBlank() && !shownRds.artist().isBlank();
        if (hasTrack) {
            drawCenteredPlayerLine(graphics, shownRds.title(), 261, 123, 300, 1.35f, primaryColor);
            drawCenteredPlayerLine(graphics, shownRds.artist(), 261, 143, 300, 1.1f, DIM);
        }

        graphics.fill(26, 169, WIDTH - 26, 170, edge);
        graphics.drawString(font, station.dab() ? "DLS" : "RT", 26, 178, theme.accent(), false);
        if (rt.isBlank()) {
            drawCenteredPlayerLine(graphics, "—", WIDTH / 2, 178, 330, 1, DIM);
        } else {
            float scale = hasTrack ? 1f : 1.2f;
            List<FormattedCharSequence> lines = font.split(Component.literal(rt), (int) (330 / scale));
            for (int index = 0; index < Math.min(3, lines.size()); index++) {
                FormattedCharSequence line = lines.get(index);
                graphics.pose().pushPose();
                graphics.pose().translate(WIDTH / 2f, 178 + index * 13, 0);
                graphics.pose().scale(scale, scale, 1);
                graphics.drawString(font, line, -font.width(line) / 2, 0, primaryColor, false);
                graphics.pose().popPose();
            }
        }

        graphics.fill(26, 221, WIDTH - 26, 222, edge);
        String pty = station.fmPlus() && station.detail().startsWith("PTY: ")
                ? station.detail() : "PTY: " + PtyNames.name(shownRds.pty());
        graphics.drawString(font, fit(pty, 126), 26, 229, DIM, false);
        String codec = info.codec();
        if (station.digital() && info.active() && !codec.isBlank()) {
            String bitrate = info.bitrateKbps() > 0 ? info.bitrateKbps() + " kbps" : "analogue audio";
            drawCenteredPlayerLine(graphics, codec + "  ·  " + bitrate, WIDTH / 2, 229, 136, 1, DIM);
        }
        String lic = fit("LIC: " + (info.lic().isBlank() ? "—" : info.lic()), 122);
        graphics.drawString(font, lic, WIDTH - 26 - font.width(lic), 229, DIM, false);
        if (station.dab()) {
            drawCenteredPlayerLine(graphics, DabArtworkView.cacheLabel(menu), WIDTH / 2, 242, 380, 1, DIM);
        }
    }

    private void drawCenteredPlayerLine(GuiGraphics graphics, String text, int x, int y,
                                        int maxWidth, float scale, int color) {
        String line = fit(text, (int) (maxWidth / scale));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(font, line, -font.width(line) / 2, 0, color, false);
        graphics.pose().popPose();
    }

    private Dx3Station selectedStation() {
        for (Dx3Station station : menu.getStations()) {
            if (isSelected(station)) {
                return station;
            }
        }
        return null;
    }

    private static void drawLogo(GuiGraphics graphics, int[] pixels, int x, int y) {
        drawLogo(graphics, pixels, x, y, 1);
    }

    private static void drawLogo(GuiGraphics graphics, int[] pixels, int x, int y, int scale) {
        int size = pixels.length == 64 * 64 ? 64 : pixels.length == 16 * 16 ? 16 : 0;
        if (size == 0) {
            return;
        }
        for (int row = 0; row < size; row++) {
            for (int column = 0; column < size; column++) {
                int color = pixels[row * size + column];
                if ((color >>> 24) != 0) {
                    graphics.fill(x + column * scale, y + row * scale,
                            x + (column + 1) * scale, y + (row + 1) * scale, color);
                }
            }
        }
    }

    private record VisibleStation(int catalogIndex, Dx3Station station) {
    }
}
