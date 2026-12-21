package com.radiomod.client.screen;

import com.radiomod.menu.DabServerMenu;
import com.radiomod.network.SetDabServerConfigPayload;
import com.radiomod.network.SyncDabTiiEditorPayload;
import com.radiomod.network.SyncDabTiiEditorPayload.Transmitter;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class DabTiiEditorScreen extends Screen {
    private static final int PANEL = 0xFF182433, ACCENT = 0xFFD8B67E, ROW_HEIGHT = 23;
    private final Screen parent;
    private final DabServerMenu menu;
    private final TabletTerrainMap terrain = new TabletTerrainMap();
    private SyncDabTiiEditorPayload state;
    private BlockPos selected;
    private EditBox code;
    private Button save;
    private boolean fitOnLoad = true;
    private String status = "";
    private int ticks, pendingUntil, scroll;
    private int left, top, panelWidth, panelHeight, mapWidth, mapHeight, sidebar, sidebarWidth;

    DabTiiEditorScreen(Screen parent, DabServerMenu menu) {
        super(Component.literal("TII editor"));
        this.parent = parent;
        this.menu = menu;
        menu.setTiiEditor(null);
    }

    @Override protected void init() {
        panelWidth = Math.min(646, width - 12);
        panelHeight = Math.min(390, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        sidebarWidth = Math.min(174, Math.max(100, panelWidth / 3));
        mapWidth = panelWidth - sidebarWidth - 26;
        mapHeight = panelHeight - 47;
        sidebar = left + 16 + mapWidth;
        terrain.bounds(left + 10, top + 36, mapWidth, mapHeight);
        if (terrain.dimension() == null && minecraft.player != null) {
            var player = minecraft.player;
            terrain.reset(player.level().dimension().location().toString(), player.getX(), player.getZ(), 4096);
        }
        addRenderableWidget(Button.builder(Component.literal("Fit"), b -> fit())
                .bounds(left + panelWidth - 102, top + 8, 39, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(left + panelWidth - 58, top + 8, 48, 20).build());
        int footer = top + panelHeight - 34;
        String oldCode = code == null ? "" : code.getValue();
        code = new EditBox(font, sidebar + 7, footer, sidebarWidth - 58, 20, Component.literal("TII code"));
        code.setMaxLength(4);
        code.setFilter(value -> value.matches("(?i)[0-9a-f]{0,4}"));
        code.setHint(Component.literal("Hex code"));
        code.setValue(oldCode);
        addRenderableWidget(code);
        save = addRenderableWidget(Button.builder(Component.literal("Save"), b -> save())
                .bounds(sidebar + sidebarWidth - 46, footer, 39, 20).build());
        code.setResponder(value -> updateControls());
        updateControls();
    }

    private List<Transmitter> transmitters() { return state == null ? List.of() : state.transmitters(); }

    private void updateControls() {
        code.visible = save.visible = selected != null;
        code.setEditable(pendingUntil == 0);
        save.active = selected != null && pendingUntil == 0 && code.getValue().length() == 4;
    }

    @Override public void tick() {
        if (minecraft.player == null || minecraft.player.containerMenu != menu) {
            minecraft.setScreen(null);
            return;
        }
        ticks++;
        if (ticks % 100 == 1) send("tii_list", "");
        var next = menu.tiiEditor();
        if (next != null && next != state) {
            boolean changedMux = state != null && !state.mux().equals(next.mux());
            state = next;
            if (changedMux || selected != null && transmitters().stream().noneMatch(tx -> tx.pos().equals(selected))) {
                selected = null;
                code.setValue("");
                if (changedMux) fitOnLoad = true;
            }
            if (!next.status().isBlank()) {
                status = next.status();
                pendingUntil = 0;
            }
            if (fitOnLoad && !transmitters().isEmpty()) {
                fit();
                fitOnLoad = false;
            }
        }
        if (pendingUntil != 0 && ticks >= pendingUntil) {
            pendingUntil = 0;
            status = "No response from server";
        }
        updateControls();
        terrain.tick(menu.containerId, false, menu.tiiTerrain());
    }

    private void save() {
        if (!save.active || state == null) return;
        send("tii_set", state.mux() + "\n" + selected.asLong() + "\n" + code.getValue().toUpperCase(Locale.ROOT));
        pendingUntil = ticks + 100;
        status = "Saving…";
        updateControls();
    }

    private void send(String action, String value) {
        PacketDistributor.sendToServer(new SetDabServerConfigPayload(menu.containerId, action, value));
    }

    private void fit() {
        var list = transmitters();
        if (list.isEmpty()) return;
        int minX = list.getFirst().pos().getX(), maxX = minX;
        int minZ = list.getFirst().pos().getZ(), maxZ = minZ;
        for (Transmitter tx : list) {
            minX = Math.min(minX, tx.pos().getX());
            maxX = Math.max(maxX, tx.pos().getX());
            minZ = Math.min(minZ, tx.pos().getZ());
            maxZ = Math.max(maxZ, tx.pos().getZ());
        }
        double span = Math.max(maxZ - (double) minZ, (maxX - (double) minX) * mapHeight / mapWidth);
        terrain.view((minX + (double) maxX) / 2, (minZ + (double) maxZ) / 2, Math.max(128, span * 1.24));
    }

    private void select(Transmitter tx, boolean center) {
        if (pendingUntil != 0) return;
        selected = tx.pos();
        code.setValue(tx.code());
        status = "";
        if (center) terrain.view(tx.pos().getX() + .5, tx.pos().getZ() + .5, terrain.span());
        updateControls();
    }

    private int rows() { return Math.max(0, (panelHeight - 98) / ROW_HEIGHT); }
    private int rowStart() { return top + 57; }
    private int scrollLimit() { return Math.max(0, transmitters().size() - rows()); }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.renderBackground(g, mouseX, mouseY, delta);
        TransmitterUi.frame(g, left, top, panelWidth, panelHeight);
        g.drawString(font, fit("TII editor · " + menu.getEnsembleName(), panelWidth - 125),
                left + 12, top + 14, TransmitterUi.TEXT, false);
        g.enableScissor(left + 10, top + 36, sidebar - 6, top + 36 + mapHeight);
        terrain.draw(g);
        for (Transmitter tx : transmitters()) if (!tx.pos().equals(selected)) drawMarker(g, tx, false);
        for (Transmitter tx : transmitters()) if (tx.pos().equals(selected)) drawMarker(g, tx, true);
        g.disableScissor();

        g.fill(sidebar, top + 36, sidebar + sidebarWidth, top + 36 + mapHeight, PANEL);
        g.drawString(font, transmitters().size() + " transmitters", sidebar + 7, top + 42, ACCENT, false);
        if (transmitters().isEmpty()) g.drawString(font, fit(state == null ? "Loading…" : "No linked transmitters",
                sidebarWidth - 14), sidebar + 7, rowStart(), TransmitterUi.MUTED, false);
        scroll = Math.min(scroll, scrollLimit());
        for (int i = 0; i < rows() && scroll + i < transmitters().size(); i++) {
            var tx = transmitters().get(scroll + i);
            int y = rowStart() + i * ROW_HEIGHT;
            boolean hovered = mouseX >= sidebar && mouseX < sidebar + sidebarWidth && mouseY >= y && mouseY < y + ROW_HEIGHT;
            g.fill(sidebar + 3, y, sidebar + sidebarWidth - 3, y + ROW_HEIGHT - 2,
                    tx.pos().equals(selected) ? 0xFF445372 : hovered ? 0xFF35465E : 0xFF253449);
            g.drawString(font, tx.code(), sidebar + 7, y + 2, ACCENT, false);
            g.drawString(font, fit(tx.site().isBlank() ? String.format(Locale.ROOT, "%.3f MHz", tx.frequencyKhz() / 1000.0)
                    : tx.site(), sidebarWidth - 47), sidebar + 39, y + 2, TransmitterUi.TEXT, false);
            g.drawString(font, fit(tx.pos().toShortString(), sidebarWidth - 14), sidebar + 7, y + 12,
                    TransmitterUi.MUTED, false);
        }
        if (!status.isBlank()) {
            int y = top + panelHeight - 28;
            g.fill(left + 12, y, sidebar - 8, y + 15, PANEL);
            g.drawString(font, fit(status, mapWidth - 12), left + 16, y + 4, TransmitterUi.TEXT, false);
        }
    }

    private void drawMarker(GuiGraphics g, Transmitter tx, boolean active) {
        int x = terrain.screenX(tx.pos().getX() + .5), y = terrain.screenY(tx.pos().getZ() + .5);
        if (!terrain.contains(x, y)) return;
        g.fill(x - 4, y - 4, x + 5, y + 5, 0xFF1E2433);
        g.fill(x - 2, y - 2, x + 3, y + 3, active ? 0xFFFFFFFF : ACCENT);
        if (active) g.drawCenteredString(font, tx.code(), x, y - 14, 0xFFFFFFFF);
    }

    private String fit(String text, int pixels) { return font.plainSubstrByWidth(text, Math.max(0, pixels)); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button != 0) return false;
        if (terrain.contains(x, y)) {
            terrain.beginDrag(x, y);
            return true;
        }
        if (x >= sidebar && x < sidebar + sidebarWidth && y >= rowStart() && y < rowStart() + rows() * ROW_HEIGHT) {
            int index = scroll + ((int) y - rowStart()) / ROW_HEIGHT;
            if (index < transmitters().size()) select(transmitters().get(index), true);
            return true;
        }
        return false;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return button == 0 && terrain.drag(x, y, dx, dy) || super.mouseDragged(x, y, button, dx, dy);
    }

    private Transmitter markerAt(double x, double y) {
        Transmitter nearest = null;
        double distance = 8;
        for (var tx : transmitters()) {
            double d = Math.hypot(x - terrain.screenX(tx.pos().getX() + .5), y - terrain.screenY(tx.pos().getZ() + .5));
            if (d < distance) {
                nearest = tx;
                distance = d;
            }
        }
        return nearest;
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        if (!terrain.dragging() && terrain.contains(mouseX, mouseY)) {
            var tx = markerAt(mouseX, mouseY);
            if (tx != null) {
                String name = tx.site().isBlank() ? tx.pos().toShortString() : tx.site();
                g.renderTooltip(font, Component.literal(String.format(Locale.ROOT, "%s · %s · %.3f MHz",
                        tx.code(), name, tx.frequencyKhz() / 1000.0)), mouseX, mouseY);
            }
        }
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0 || !terrain.dragging()) return super.mouseReleased(x, y, button);
        if (terrain.finishDrag() && terrain.contains(x, y)) {
            var tx = markerAt(x, y);
            if (tx != null) select(tx, false);
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (terrain.contains(x, y)) terrain.zoom(x, y, vertical);
        else if (x >= sidebar && x < sidebar + sidebarWidth && y >= rowStart() && y < rowStart() + rows() * ROW_HEIGHT)
            scroll = Math.clamp(scroll - (int) Math.signum(vertical), 0, scrollLimit());
        else return super.mouseScrolled(x, y, horizontal, vertical);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (code.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            save();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { terrain.close(); }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
