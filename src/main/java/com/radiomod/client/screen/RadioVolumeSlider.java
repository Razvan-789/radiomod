package com.radiomod.client.screen;

import com.radiomod.Config;
import com.radiomod.menu.Dx3Menu;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

final class RadioVolumeSlider extends AbstractSliderButton {
    private final IntSupplier read;
    private final IntConsumer preview;
    private final IntConsumer commit;
    private int pending = -1;
    private long pendingUntil;
    private boolean dragging;

    static RadioVolumeSlider portable(int x, int y, int width, int height) {
        return local(x, y, width, height, Config.PORTABLE_RADIO_VOLUME);
    }

    static RadioVolumeSlider local(int x, int y, int width, int height, ModConfigSpec.IntValue setting) {
        return new RadioVolumeSlider(x, y, width, height, setting::get, setting::set, percent -> setting.save());
    }

    static RadioVolumeSlider dx3(int x, int y, int width, int height, Dx3Menu menu) {
        return menu.isReceiver()
                ? speaker(x, y, width, height, menu::getVolume, menu.containerId, Dx3Menu.VOLUME_BUTTON)
                : portable(x, y, width, height);
    }

    static RadioVolumeSlider speaker(int x, int y, int width, int height, IntSupplier read,
                                    int menuId, int buttonBase) {
        return new RadioVolumeSlider(x, y, width, height, read, percent -> {}, percent -> {
            var gameMode = Minecraft.getInstance().gameMode;
            if (gameMode != null) gameMode.handleInventoryButtonClick(menuId, buttonBase + percent);
        });
    }

    private RadioVolumeSlider(int x, int y, int width, int height, IntSupplier read,
                              IntConsumer preview, IntConsumer commit) {
        super(x, y, width, height, Component.empty(), read.getAsInt() / 200.0);
        this.read = read;
        this.preview = preview;
        this.commit = commit;
        updateMessage();
    }

    private int percent() { return (int) Math.round(value * 200); }

    @Override protected void updateMessage() {
        setMessage(Component.literal("Volume " + percent() + "%"));
    }

    @Override protected void applyValue() { preview.accept(percent()); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        dragging = super.mouseClicked(x, y, button);
        return dragging;
    }

    @Override public void onRelease(double x, double y) {
        if (dragging) {
            dragging = false;
            submit();
        }
        super.onRelease(x, y);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        int previous = percent();
        boolean handled = super.keyPressed(key, scanCode, modifiers);
        if (percent() != previous) submit();
        return handled;
    }

    private void submit() {
        pending = percent();
        pendingUntil = System.nanoTime() + 1_500_000_000L;
        commit.accept(pending);
    }

    @Override public void renderWidget(net.minecraft.client.gui.GuiGraphics graphics, int x, int y, float partialTick) {
        if (!dragging) {
            int current = read.getAsInt();
            if (pending == current || System.nanoTime() >= pendingUntil) pending = -1;
            value = (pending < 0 ? current : pending) / 200.0;
            updateMessage();
        }
        super.renderWidget(graphics, x, y, partialTick);
    }
}
