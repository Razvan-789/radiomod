package com.radiomod.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.radiomod.network.TabletMapPayloads;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

final class TabletTerrainMap {
    private static final int REFRESH_TICKS = 100, REQUEST_INTERVAL = 8;
    private static final int EMPTY = 0xFF121D2B;
    private static final int COLUMNS = TabletMapPayloads.COLUMNS, ROWS = TabletMapPayloads.ROWS;
    private TabletMapPayloads.View tile, lastReply;
    private DynamicTexture texture;
    private ResourceLocation textureId;
    private int x, y, width, height, ticks, nextRequest;
    private double centerX, centerZ, span;
    private double dragX, dragY;
    private boolean dragging, moved, dirty;
    private String dimension;
    private Long coverage;

    void bounds(int x, int y, int width, int height) {
        if (width != this.width || height != this.height) dirty = true;
        this.x = x;
        this.y = y;
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    void reset(String dimension, double centerX, double centerZ, double span) {
        this.dimension = dimension;
        this.coverage = null;
        this.tile = null;
        this.dragging = false;
        view(centerX, centerZ, span);
    }

    void view(double centerX, double centerZ, double span) {
        this.centerX = Math.clamp(centerX, -30_000_000, 30_000_000);
        this.centerZ = Math.clamp(centerZ, -30_000_000, 30_000_000);
        this.span = Math.clamp(span, 128, 2_000_000);
        dirty = true;
    }

    void coverage(Long pos) {
        coverage = pos;
        dirty = true;
        if (tile != null) upload();
    }

    void tick(int menuId, boolean transmitters, TabletMapPayloads.View reply) {
        if (dimension == null) return;
        ticks++;
        if (reply != null && reply != lastReply) {
            lastReply = reply;
            if (reply.dimension().equals(dimension) && reply.transmitters() == transmitters
                    && Objects.equals(reply.coverage(), coverage)) {
                tile = reply;
                upload();
            }
        }
        int earliestRequest = dirty ? nextRequest - REFRESH_TICKS + REQUEST_INTERVAL : nextRequest;
        if (dragging || ticks < earliestRequest) return;
        int aspect = Math.clamp((int) Math.round(width * 1024.0 / height), 256, 4096);
        PacketDistributor.sendToServer(new TabletMapPayloads.Request(menuId, dimension,
                (int) Math.floor(centerX - span * aspect / 2048.0), (int) Math.floor(centerZ - span / 2),
                (int) Math.round(span), aspect, transmitters, coverage));
        dirty = false;
        nextRequest = ticks + REFRESH_TICKS;
    }

    int screenX(double worldX) { return x + width / 2 + (int) Math.round((worldX - centerX) / blocksPerPixel()); }
    int screenY(double worldZ) { return y + height / 2 + (int) Math.round((worldZ - centerZ) / blocksPerPixel()); }
    private double blocksPerPixel() { return span / height; }
    String dimension() { return dimension; }
    Long coverage() { return coverage; }
    int span() { return (int) Math.round(span); }
    boolean contains(double mx, double my) { return mx >= x && mx < x + width && my >= y && my < y + height; }

    void beginDrag(double mx, double my) {
        dragging = true;
        moved = false;
        dragX = mx;
        dragY = my;
    }

    boolean drag(double mx, double my, double dx, double dy) {
        if (!dragging) return false;
        if (!moved && Math.hypot(mx - dragX, my - dragY) >= 3) {
            moved = true;
            dx = mx - dragX;
            dy = my - dragY;
        }
        if (moved) view(centerX - dx * blocksPerPixel(), centerZ - dy * blocksPerPixel(), span);
        return true;
    }

    boolean dragging() { return dragging; }
    boolean finishDrag() { dragging = false; return !moved; }

    void zoom(double mx, double my, double scroll) {
        double oldSpan = span;
        double newSpan = Math.clamp(oldSpan * Math.pow(1.45, -scroll), 128, 2_000_000);
        view(centerX + (mx - x - width / 2.0) * (oldSpan - newSpan) / height,
                centerZ + (my - y - height / 2.0) * (oldSpan - newSpan) / height, newSpan);
    }

    void draw(GuiGraphics g) {
        g.fill(x, y, x + width, y + height, EMPTY);
        if (tile == null || textureId == null) return;
        int left = screenX(tile.x()), top = screenY(tile.z());
        int right = screenX(tile.x() + tile.horizontal()), bottom = screenY(tile.z() + tile.span());
        if (right > left && bottom > top)
            g.blit(textureId, left, top, right - left, bottom - top, 0, 0, COLUMNS, ROWS, COLUMNS, ROWS);
    }

    private void upload() {
        if (texture == null) {
            texture = new DynamicTexture(new NativeImage(COLUMNS, ROWS, false));
            textureId = Minecraft.getInstance().getTextureManager().register("radio_tablet_terrain", texture);
        }
        texture.setFilter(false, false);
        NativeImage pixels = texture.getPixels();
        short[] terrain = tile.terrain();
        boolean showCoverage = tile.plot().length > 0 && Objects.equals(coverage, tile.coverage());
        for (int row = 0; row < ROWS; row++) {
            for (int column = 0; column < COLUMNS; column++) {
                int i = row * COLUMNS + column, height = terrain[i];
                int rgb = EMPTY;
                if (height != Short.MIN_VALUE) {
                    int north = row == 0 ? height : terrain[i - COLUMNS];
                    int west = column == 0 ? height : terrain[i - 1];
                    if (north == Short.MIN_VALUE) north = height;
                    if (west == Short.MIN_VALUE) west = height;
                    int shade = Math.clamp((height - north + height - west) * 2, -15, 15);
                    int contour = Math.floorDiv(height, 20) != Math.floorDiv(west, 20)
                            || Math.floorDiv(height, 20) != Math.floorDiv(north, 20) ? 13 : 0;
                    int elevation = Math.clamp((height - 62) / 5, -12, 46);
                    int light = elevation + shade + contour;
                    rgb = Math.clamp(31 + light, 0, 255) << 16 | Math.clamp(53 + light, 0, 255) << 8
                            | Math.clamp(57 + light, 0, 255);
                }
                int band = showCoverage ? tile.plot()[i] : 0;
                if (band != 0) rgb = blend(rgb, TabletMapPayloads.coverageColor(band), band >= 5 ? 42 : 38);
                int abgr = 0xFF000000 | (rgb & 255) << 16 | (rgb & 0xFF00) | ((rgb >>> 16) & 255);
                pixels.setPixelRGBA(column, row, abgr);
            }
        }
        texture.upload();
    }

    private static int blend(int base, int overlay, int percent) {
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8)
            result |= (((base >> shift & 255) * (100 - percent) + (overlay >> shift & 255) * percent) / 100) << shift;
        return result;
    }

    void close() {
        if (textureId != null) Minecraft.getInstance().getTextureManager().release(textureId);
        textureId = null;
        texture = null;
        tile = null;
        lastReply = null;
        nextRequest = ticks;
        dirty = true;
    }
}
