package com.radiomod.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.radiomod.Config;
import com.radiomod.Radio;
import com.radiomod.network.RequestTiiMapPayload;
import com.radiomod.network.SyncTiiMapPayload;
import com.radiomod.network.SyncTiiMapPayload.Transmitter;
import com.radiomod.signal.DabChannel;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

public final class TiiMapView implements AutoCloseable {
    private static TiiMapView pinned;
    private static final int PIN_HEIGHT = 96;
    interface Host {
        TiiMapView tiiMap();
        int tiiContainerId();
        boolean tiiVisible();
    }

    private static final int COLUMNS = SyncTiiMapPayload.COLUMNS;
    private static final int ROWS = SyncTiiMapPayload.ROWS;
    private static final int PANEL = 0xF41B2532;
    private static final int TEXT = 0xFFF0F4FA;
    private static final int DIM = 0xFFB4C3D0;
    private SyncTiiMapPayload state;
    private DynamicTexture texture;
    private ResourceLocation textureId;
    private int x, z, span;
    private int tileX, tileZ, tileSpan, tileHorizontalSpan;
    private int ticks, refreshAt, mapAt;
    private int nextRequestAt;
    private boolean dirty = true;
    private int scroll, selected = -1;
    private boolean dragging;
    private double dragX, dragZ;
    private int left, top, width, height;
    private static final int SIDEBAR_WIDTH = 174;
    private static final int SIDEBAR_GAP = 6;
    private static final int SIDEBAR_ROW_TOP = 40;
    private static final int SIDEBAR_ROW_HEIGHT = 18;
    private static final int SIDEBAR_ROWS = 5;
    private boolean sidebar;

    public static void receive(SyncTiiMapPayload payload) {
        if (payload.containerId() == RequestTiiMapPayload.PINNED_HUD) {
            if (pinned != null) {
                pinned.span = 0;
                pinned.accept(payload);
            }
        } else if (Minecraft.getInstance().screen instanceof Host host && host.tiiVisible()
                && host.tiiContainerId() == payload.containerId()) host.tiiMap().accept(payload);
    }

    static boolean isPinned() { return pinned != null; }

    static void togglePin() {
        if (pinned == null) pinned = new TiiMapView();
        else clearPin();
    }

    public static void clearPin() {
        if (pinned != null) pinned.close();
        pinned = null;
    }

    private static int pinWidth(int guiWidth) {
        return Math.clamp(guiWidth - 16, PIN_HEIGHT, 200);
    }

    public static void tickPin(Minecraft client) {
        if (pinned == null) return;
        if (client.player == null || !client.player.getInventory().contains(new ItemStack(Radio.DX3_RADIO_ITEM.get()))) {
            clearPin();
            return;
        }
        if (client.screen != null || client.isPaused()) return;
        if (pinned.ticks++ % 20 == 0) {
            int aspect = (int) Math.round(pinWidth(client.getWindow().getGuiScaledWidth()) * 1024.0 / PIN_HEIGHT);
            PacketDistributor.sendToServer(new RequestTiiMapPayload(RequestTiiMapPayload.PINNED_HUD, 0, 0, -1, aspect));
        }
    }

    public static int renderPin(GuiGraphics g, Minecraft client, int y) {
        if (pinned == null || client.screen != null || y + PIN_HEIGHT + 22 > g.guiHeight()) return y;
        int width = pinWidth(g.guiWidth()), left = g.guiWidth() - width - 8;
        int accent = Config.DX3_THEME.get().accent();
        g.fill(left, y, left + width, y + 16, PANEL);
        String header = "DX3 · Map";
        String reading = "";
        if (pinned.state != null) {
            if (pinned.state.fm()) reading = strength(pinned.state.signalDbuv());
            else if (!pinned.state.ensemble().isBlank()) reading = "SNR " + db(pinned.state.snr());
            if (pinned.state.fm()) header += " · FM";
            else if (pinned.state.frequency() == 0) header += " · Tune to FM or DAB";
            else if (pinned.state.transmitters().isEmpty()) header += " · No TII";
            else if (!pinned.state.ensemble().isBlank()) header += " · " + pinned.state.ensemble();
        }
        int readingWidth = client.font.width(reading);
        g.drawString(client.font, client.font.plainSubstrByWidth(header, width - 18 - readingWidth),
                left + 6, y + 4, accent, false);
        g.drawString(client.font, reading, left + width - 6 - readingWidth, y + 4, TEXT, false);
        pinned.renderMap(g, client.font, left, y + 16, width, PIN_HEIGHT, accent, true);
        return y + PIN_HEIGHT + 22;
    }

    void open() {
        dirty = true;
        mapAt = refreshAt = ticks;
    }

    void tick(int menuId) {
        ticks++;
        if (ticks < nextRequestAt || height <= 0) return;
        int aspect = (int) Math.round(aspect() * 1024);
        if (!dragging && (dirty || ticks >= mapAt)) {
            PacketDistributor.sendToServer(new RequestTiiMapPayload(menuId, x, z, span == 0 ? -1 : span, aspect));
            dirty = false;
            mapAt = ticks + 100;
        } else if (ticks >= refreshAt) {
            PacketDistributor.sendToServer(new RequestTiiMapPayload(menuId, 0, 0, 0, aspect));
        } else return;
        refreshAt = ticks + 12;
        nextRequestAt = ticks + 10;
    }

    private void accept(SyncTiiMapPayload next) {
        if (state != null && !state.dimension().equals(next.dimension())) {
            span = tileSpan = 0;
            dirty = true;
        }
        if (state == null || state.frequency() != next.frequency() || !state.ensemble().equals(next.ensemble())) {
            scroll = 0;
            selected = -1;
        }
        if (state != null && state.fm() != next.fm()) {
            span = tileSpan = 0;
            dirty = true;
        }
        state = next;
        if (next.span() == 0) return;
        if (span == 0) {
            x = next.x();
            z = next.z();
            span = next.span();
        }
        tileX = next.x();
        tileZ = next.z();
        tileSpan = next.span();
        tileHorizontalSpan = next.horizontalSpan();
        updateTexture(next.heights());
    }

    private void updateTexture(short[] heights) {
        if (texture == null) {
            texture = new DynamicTexture(new NativeImage(COLUMNS, ROWS, false));
            textureId = Minecraft.getInstance().getTextureManager().register("radio_tii_terrain", texture);
        }
        texture.setFilter(false, false);
        NativeImage pixels = texture.getPixels();
        for (int row = 0; row < ROWS; row++) {
            for (int column = 0; column < COLUMNS; column++) {
                int i = row * COLUMNS + column;
                int y = heights[i];
                if (y == SyncTiiMapPayload.UNKNOWN) {
                    pixels.setPixelRGBA(column, row, 0xFF332A26);
                    continue;
                }
                int west = column == 0 || heights[i - 1] == SyncTiiMapPayload.UNKNOWN ? y : heights[i - 1];
                int north = row == 0 || heights[i - COLUMNS] == SyncTiiMapPayload.UNKNOWN ? y : heights[i - COLUMNS];
                int shade = Math.clamp((y - west + y - north) * 2, -24, 32);
                int rise = Math.clamp((y - 60) / 4, 0, 65);
                int contour = Math.floorDiv(y, 20) != Math.floorDiv(west, 20)
                        || Math.floorDiv(y, 20) != Math.floorDiv(north, 20) ? 16 : 0;
                int r = 65 + rise + shade + contour;
                int g = 105 + rise + shade + contour;
                int b = 83 + rise + shade + contour;
                pixels.setPixelRGBA(column, row, 0xFF000000 | b << 16 | g << 8 | r);
            }
        }
        texture.upload();
    }

    void render(GuiGraphics g, Font font, int left, int top, int width, int height, int accent) {
        sidebar = false;
        renderMap(g, font, left, top, width, height, accent, false);
    }

    void renderWithSidebar(GuiGraphics g, Font font, int left, int top, int width, int height, int accent) {
        sidebar = true;
        renderMap(g, font, left, top, width - SIDEBAR_WIDTH - SIDEBAR_GAP, height, accent, false);
        int panelX = left + this.width + SIDEBAR_GAP;
        g.fill(panelX, top, panelX + SIDEBAR_WIDTH, top + height, PANEL);
        boolean fm = state != null && state.fm();
        g.drawString(font, fm ? "FM TRANSMITTERS" : "TII TRANSMITTERS", panelX + 6, top + 6, accent, false);
        if (state == null || span == 0) return;
        if (fm) {
            String frequency = String.format(Locale.ROOT, "%.3f MHz", state.frequency() / 1000.0);
            g.drawString(font, frequency + " · " + strength(state.signalDbuv()), panelX + 6, top + 18, TEXT, false);
            g.drawString(font, "Station     RDS BER      Strength", panelX + 6, top + 29, DIM, false);
        } else {
            String ensemble = state.ensemble().isBlank() ? "DAB ensemble" : state.ensemble();
            g.drawString(font, font.plainSubstrByWidth(ensemble, SIDEBAR_WIDTH - 12), panelX + 6, top + 18, TEXT, false);
        }
        if (!fm && state.frequency() != 0) {
            String channel = DabChannel.byIndex(DabChannel.nearestIndexForFrequencyKhz(state.frequency())).label();
            String info = String.format(Locale.ROOT, "%s · %.3f MHz · EId %04X",
                    channel, state.frequency() / 1000.0, state.eid());
            g.drawString(font, info, panelX + 6, top + 29, DIM, false);
        }
        List<Transmitter> transmitters = state.transmitters();
        if (transmitters.isEmpty()) {
            g.drawString(font, fm ? "No FM signal detected" : state.frequency() == 0 ? "Tune to FM or DAB" : "No TII signals detected",
                    panelX + 6, top + SIDEBAR_ROW_TOP, DIM, false);
            return;
        }
        scroll = Math.clamp(scroll, 0, Math.max(0, transmitters.size() - SIDEBAR_ROWS));
        for (int i = scroll; i < Math.min(transmitters.size(), scroll + SIDEBAR_ROWS); i++) {
            Transmitter tx = transmitters.get(i);
            int y = top + SIDEBAR_ROW_TOP + (i - scroll) * SIDEBAR_ROW_HEIGHT;
            if (selected == i) g.fill(panelX + 2, y, panelX + SIDEBAR_WIDTH - 2, y + SIDEBAR_ROW_HEIGHT, 0xFF35465A);
            g.drawString(font, font.plainSubstrByWidth(tx.code(), 47), panelX + 6, y + 1, TEXT, false);
            g.drawString(font, fm ? ber(tx.rdsBer()) : db(tx.relativeDb()) + " rel.", panelX + 55, y + 1, DIM, false);
            String value = fm ? strength(tx.signalDbuv()) : db(tx.snr());
            g.drawString(font, value, panelX + SIDEBAR_WIDTH - 6 - font.width(value), y + 1, signalColor(tx.snr()), false);
            double dx = tx.position().x - state.receiver().x, dz = tx.position().z - state.receiver().z;
            int bearing = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(dx, -dz))), 360);
            String detail = String.format(Locale.ROOT, "%.1f km / %d°  %s",
                    Math.hypot(dx, dz) * state.kilometersPerBlock(), bearing, tx.location());
            g.drawString(font, font.plainSubstrByWidth(detail, SIDEBAR_WIDTH - 12), panelX + 6, y + 10, DIM, false);
        }
        g.pose().pushPose();
        g.pose().translate(panelX, top, 0);
        if (!fm) histogram(g, font, transmitters, height, accent);
        g.pose().popPose();
    }

    private void renderMap(GuiGraphics g, Font font, int left, int top, int width, int height, int accent, boolean hud) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
        g.fill(left, top, left + width, top + height, 0xFF252E37);
        if (state == null || span == 0) {
            g.drawCenteredString(font, "Loading transmitter map…", left + width / 2, top + height / 2, DIM);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        // Keep terrain and markers inside the map while panning.
        var pose = g.pose().last().pose();
        Vector3f corner = pose.transformPosition(0, 0, 0, new Vector3f());
        Vector3f opposite = pose.transformPosition(width, height, 0, new Vector3f());
        g.enableScissor((int) Math.floor(corner.x), (int) Math.floor(corner.y),
                (int) Math.ceil(opposite.x), (int) Math.ceil(opposite.y));
        double pixelScale = height / (double) span;
        if (textureId != null && tileSpan > 0) {
            int tileWidth = (int) Math.round(tileHorizontalSpan * pixelScale);
            int tileHeight = (int) Math.round(tileSpan * pixelScale);
            int imageX = (int) Math.round((tileX - (double) x) * pixelScale);
            int imageZ = (int) Math.round((tileZ - (double) z) * pixelScale);
            g.blit(textureId, imageX, imageZ, tileWidth, tileHeight, 0, 0, COLUMNS, ROWS, COLUMNS, ROWS);
        }
        Vec3 receiver = state.receiver();
        int rx = (int) Math.round((receiver.x - x) * pixelScale);
        int rz = (int) Math.round((receiver.z - z) * pixelScale);
        List<Transmitter> transmitters = state.transmitters();
        for (int i = 0; i < transmitters.size(); i++) {
            Transmitter tx = transmitters.get(i);
            int mx = (int) Math.round((tx.position().x - x) * pixelScale);
            int mz = (int) Math.round((tx.position().z - z) * pixelScale);
            int color = signalColor(tx.snr());
            line(g, rx, rz, mx, mz, color, width, height);
            if (hud) {
                g.fill(mx - 2, mz - 2, mx + 3, mz + 3, color);
                String reading = state.fm() ? strength(tx.signalDbuv()) : db(tx.snr());
                g.drawCenteredString(font, reading, Math.clamp(mx, font.width(reading) / 2, width - font.width(reading) / 2),
                        mz - 12, TEXT);
                continue;
            }
            if (mx < 22 || mx >= width - 22 || mz < 12 || mz >= height - 19) continue;
            String value = state.fm() ? strength(tx.signalDbuv()) : db(tx.snr());
            int chip = Math.max(font.width(tx.code()), font.width(value)) / 2 + 5;
            g.fill(mx - chip, mz - 10, mx + chip, mz + 11, i == selected ? PANEL : color);
            g.drawCenteredString(font, tx.code(), mx, mz - 8, TEXT);
            g.drawCenteredString(font, value, mx, mz + 2, TEXT);
        }
        if (rx >= 4 && rx < width - 4 && rz >= 4 && rz < height - 4) {
            g.fill(rx - 4, rz - 4, rx + 5, rz + 5, TEXT);
            g.fill(rx - 2, rz - 2, rx + 3, rz + 3, accent);
        }

        g.disableScissor();
        if (!sidebar && !hud) {
            table(g, font, transmitters, receiver, width, height, accent);
            histogram(g, font, transmitters, height, accent);
        }
        g.pose().popPose();
    }

    private void table(GuiGraphics g, Font font, List<Transmitter> transmitters, Vec3 receiver, int width,
                       int height, int accent) {
        int tableWidth = Math.min(width - 18, 336);
        int x = width - tableWidth - 8;
        int columns = tableWidth >= 290 ? 5 : 4;
        int rows = visibleRows(height);
        int visible = Math.min(rows, Math.max(1, transmitters.size()));
        scroll = Math.clamp(scroll, 0, Math.max(0, transmitters.size() - rows));
        g.fill(x, 8, width - 8, 41 + visible * 13, PANEL);
        g.drawString(font, "TII TRANSMITTERS", x + 7, 13, accent, false);
        g.drawString(font, "Code", x + 7, 29, DIM, false);
        g.drawString(font, "Level", x + 47, 29, DIM, false);
        g.drawString(font, "SNR ≈", x + 102, 29, DIM, false);
        g.drawString(font, "Distance / bearing", x + 150, 29, DIM, false);
        if (columns == 5) g.drawString(font, "Location", x + 252, 29, DIM, false);
        if (transmitters.isEmpty()) {
            g.drawString(font, state.frequency() == 0 ? "Tune to a DAB service" : "No TII signals detected",
                    x + 7, 42, TEXT, false);
        }
        for (int i = scroll; i < Math.min(transmitters.size(), scroll + rows); i++) {
            Transmitter tx = transmitters.get(i);
            int y = 41 + (i - scroll) * 13;
            if (selected == i) g.fill(x + 2, y - 1, width - 10, y + 11, 0xFF35465A);
            g.drawString(font, tx.code(), x + 7, y, TEXT, false);
            g.drawString(font, db(tx.relativeDb()), x + 47, y, TEXT, false);
            g.drawString(font, db(tx.snr()), x + 102, y, signalColor(tx.snr()), false);
            double dx = tx.position().x - receiver.x, dz = tx.position().z - receiver.z;
            double distance = Math.hypot(dx, dz) * state.kilometersPerBlock();
            int bearing = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(dx, -dz))), 360);
            g.drawString(font, String.format(Locale.ROOT, "%.1f km / %d°", distance, bearing), x + 150, y, TEXT, false);
            if (columns == 5)
                g.drawString(font, font.plainSubstrByWidth(tx.location(), tableWidth - 258), x + 252, y, TEXT, false);
        }
        int y = height - 35;
        g.fill(width - Math.min(width - 16, 208), y, width - 8, height - 8, PANEL);
        int labelX = width - Math.min(width - 16, 208) + 6;
        String title = state.ensemble().isBlank() ? "DAB ensemble" : state.ensemble();
        g.drawString(font, font.plainSubstrByWidth(title, 130), labelX, y + 4, accent, false);
        if (state.frequency() != 0) {
            String label = DabChannel.byIndex(DabChannel.nearestIndexForFrequencyKhz(state.frequency())).label();
            String info = String.format(Locale.ROOT, "%s · %.3f MHz · EId %04X", label,
                    state.frequency() / 1000.0, state.eid());
            g.drawString(font, info, labelX, y + 15, DIM, false);
            if (!state.ensemble().isBlank()) {
                String snr = db(state.snr());
                g.drawString(font, snr, width - 14 - font.width(snr), y + 4, signalColor(state.snr()), false);
            }
        }
    }

    private static int visibleRows(int height) {
        return Math.clamp((height - 110) / 13, 1, 7);
    }

    private static void histogram(GuiGraphics g, Font font, List<Transmitter> tx, int height, int accent) {
        if (tx.isEmpty()) return;
        int y = height - 59;
        g.fill(8, y, 147, height - 8, PANEL);
        g.drawString(font, "TII LEVELS", 14, y + 5, accent, false);
        int step = Math.min(20, 118 / tx.size());
        for (int i = 0; i < tx.size(); i++) {
            int bar = (int) Math.round(29 * Math.clamp((tx.get(i).relativeDb() + 40) / 40, .05, 1));
            int x = 17 + i * step;
            g.fill(x, height - 13 - bar, x + Math.max(1, step / 2), height - 13,
                    signalColor(tx.get(i).snr()));
        }
    }

    private static void line(GuiGraphics g, int x, int y, int endX, int endY, int color, int width, int height) {
        int steps = Math.max(1, Math.max(Math.abs(endX - x), Math.abs(endY - y)));
        int count = Math.min(steps, 900);
        for (int i = 0; i <= count; i++) {
            int px = x + (int) ((endX - x) * (i / (double) count));
            int py = y + (int) ((endY - y) * (i / (double) count));
            if (px >= 0 && py >= 0 && px < width && py < height) g.fill(px, py, px + 1, py + 1, color);
        }
    }

    private static int signalColor(double snr) {
        return snr >= 11 ? 0xFF38B784 : snr >= 7 ? 0xFFCDAB43 : 0xFFE36A71;
    }

    private static String db(double value) { return String.format(Locale.ROOT, "%.1f dB", value); }
    private static String strength(double value) { return String.format(Locale.ROOT, "%.1f dBµV", value); }
    private static String ber(int value) { return value < 0 ? "—" : value + "%"; }

    boolean click(double mouseX, double mouseY, int button) {
        if (button != 0) return false;
        if (inSidebar(mouseX, mouseY) && state != null && span != 0) {
            double rowOffset = mouseY - top - SIDEBAR_ROW_TOP;
            if (rowOffset >= 0 && rowOffset < SIDEBAR_ROWS * SIDEBAR_ROW_HEIGHT) {
                int index = scroll + (int) rowOffset / SIDEBAR_ROW_HEIGHT;
                if (index < state.transmitters().size()) selectTransmitter(index);
            }
            return true;
        }
        if (!contains(mouseX, mouseY) || span == 0) return false;
        int row = ((int) mouseY - top - 41) / 13;
        if (!sidebar && state != null && mouseX >= left + width - Math.min(width - 18, 336) - 8
                && mouseY >= top + 41 && row < visibleRows(height) && scroll + row < state.transmitters().size()) {
            selectTransmitter(scroll + row);
            return true;
        }
        dragX = x;
        dragZ = z;
        dragging = true;
        return true;
    }

    private void selectTransmitter(int index) {
        selected = index;
        var point = state.transmitters().get(index).position();
        x = (int) Math.floor(point.x - span * aspect() / 2);
        z = (int) Math.floor(point.z - span / 2.0);
        dirty = true;
    }

    boolean drag(double dx, double dy, int button) {
        if (!dragging || button != 0 || span == 0) return false;
        double blocksPerPixel = span / (double) height;
        dragX -= dx * blocksPerPixel;
        dragZ -= dy * blocksPerPixel;
        x = (int) Math.clamp(dragX, -30_000_000, 30_000_000);
        z = (int) Math.clamp(dragZ, -30_000_000, 30_000_000);
        return true;
    }

    boolean release(int button) {
        if (!dragging || button != 0) return false;
        dragging = false;
        dirty = true;
        return true;
    }

    boolean scroll(double mouseX, double mouseY, double amount) {
        if (span == 0 || amount == 0) return false;
        if (inSidebar(mouseX, mouseY) && state != null) {
            scroll = Math.clamp(scroll - (int) Math.signum(amount), 0,
                    Math.max(0, state.transmitters().size() - SIDEBAR_ROWS));
            return true;
        }
        if (!contains(mouseX, mouseY)) return false;
        if (!sidebar && state != null && mouseX >= left + width - Math.min(width - 18, 336) - 8 && mouseY < top + 132
                && state.transmitters().size() > visibleRows(height)) {
            scroll = Math.clamp(scroll - (int) Math.signum(amount), 0,
                    state.transmitters().size() - visibleRows(height));
        } else zoom(amount > 0 ? .8 : 1.25);
        return true;
    }

    void zoom(double factor) {
        if (span == 0) return;
        int oldSpan = span;
        span = Math.clamp((int) Math.round(span * factor), SyncTiiMapPayload.MIN_SPAN, SyncTiiMapPayload.MAX_SPAN);
        x += (int) Math.round((oldSpan - span) * aspect() / 2);
        z += (oldSpan - span) / 2;
        dirty = true;
    }

    void fit() {
        span = tileSpan = 0;
        dirty = true;
    }

    private double aspect() {
        return Math.clamp(width / (double) height, 1, 4);
    }

    private boolean inSidebar(double mx, double my) {
        int panelX = left + width + SIDEBAR_GAP;
        return sidebar && mx >= panelX && mx < panelX + SIDEBAR_WIDTH && my >= top && my < top + height;
    }

    private boolean contains(double mx, double my) {
        return mx >= left && my >= top && mx < left + width && my < top + height;
    }

    @Override public void close() {
        if (textureId != null) Minecraft.getInstance().getTextureManager().release(textureId);
        textureId = null;
        texture = null;
        tileSpan = 0;
        dragging = false;
        open();
    }
}
