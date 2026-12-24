package com.radiomod.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

abstract class DashboardConfigScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
    protected final DashboardControls.Dropdown dropdown = new DashboardControls.Dropdown();

    protected DashboardConfigScreen(T menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override protected void init() {
        super.init();
        dropdown.close();
    }

    protected Button control(Component label, Button.OnPress action, int x, int y, int w, int h,
                             String icon, String help) {
        return addRenderableWidget(DashboardControls.button(label, action, x, y, w, h, icon, help));
    }

    @Override public void render(GuiGraphics g, int x, int y, float partialTick) {
        renderBackground(g, x, y, partialTick);
        boolean overDropdown = dropdown.covers(x, y);
        super.render(g, overDropdown ? Integer.MIN_VALUE : x, y, partialTick);
        if (!overDropdown) renderTooltip(g, x, y);
        dropdown.render(g, font, this, x, y);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return dropdown.click(x, y, button) || super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return dropdown.scroll(vertical) || super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        return dropdown.key(key) || super.keyPressed(key, scanCode, modifiers);
    }
}
