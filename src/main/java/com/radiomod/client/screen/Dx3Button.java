package com.radiomod.client.screen;

import com.radiomod.Config;
import java.util.function.BooleanSupplier;
import net.minecraft.util.FastColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class Dx3Button extends Button {
    private final BooleanSupplier selected;

    Dx3Button(Component label, OnPress action, int x, int y, int width, int height, BooleanSupplier selected) {
        super(x, y, width, height, label, action, DEFAULT_NARRATION);
        this.selected = selected;
    }

    @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
        boolean chosen = selected.getAsBoolean();
        var theme = Config.DX3_THEME.get();
        int background = chosen ? theme.selected() : FastColor.ARGB32.lerp(
                isHoveredOrFocused() && active ? 0.6f : 0.25f, theme.panel(), theme.selected());
        int border = FastColor.ARGB32.lerp(chosen || isFocused() ? 0.75f : 0.22f, theme.panel(), theme.accent());
        int x = getX(), y = getY();
        g.fill(x + 2, y, x + width - 2, y + height, border);
        g.fill(x, y + 2, x + width, y + height - 2, border);
        g.fill(x + 1, y + 2, x + width - 1, y + height - 2, background);
        g.fill(x + 2, y + 1, x + width - 2, y + height - 1, background);
        renderScrollingString(g, Minecraft.getInstance().font, 4,
                !active && !chosen ? 0xFFA0A3B5 : chosen ? theme.accent() : 0xFFEDEDFC);
    }
}
