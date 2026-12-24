package com.radiomod.client.screen;

import com.radiomod.server.AudioLibraryManager;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;

public final class RadioConfigScreen extends Screen {
    private final ModContainer mod;
    private final Screen parent;
    private CompletableFuture<String> check;
    private Button recheckButton;
    private Component status = Component.empty();

    public RadioConfigScreen(ModContainer mod, Screen parent) {
        super(Component.literal("Radio+ configuration"));
        this.mod = mod;
        this.parent = parent;
    }

    @Override protected void init() {
        int x = width / 2 - 100, y = height / 2 - 45;
        addRenderableWidget(Button.builder(Component.literal("Mod settings"), button ->
                minecraft.setScreen(new ConfigurationScreen(mod, this))).bounds(x, y, 200, 20).build());
        if (canCheckLocally()) {
            recheckButton = addRenderableWidget(Button.builder(Component.literal("Recheck dependencies"), button -> {
                if (!canCheckLocally()) return;
                button.active = false;
                status = Component.literal("Checking locally installed dependencies…");
                check = AudioLibraryManager.recheckDependencies();
            }).bounds(x, y + 26, 200, 20).build());
            recheckButton.active = check == null;
        } else {
            recheckButton = null;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose())
                .bounds(x, y + 72, 200, 20).build());
    }

    private boolean canCheckLocally() {
        return minecraft.level == null || minecraft.getSingleplayerServer() != null;
    }

    @Override public void tick() {
        if (check == null || !check.isDone()) return;
        status = Component.literal(check.getNow(""));
        check = null;
        if (recheckButton != null) recheckButton.active = canCheckLocally();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 67, 0xFFFFFF);
        Component message = recheckButton == null
                ? Component.literal("Server operators can run /radiomod dependencies recheck.") : status;
        var lines = font.split(message, Math.max(100, Math.min(280, width - 24)));
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            graphics.drawCenteredString(font, lines.get(i), width / 2, height / 2 + 7 + i * 10, 0xFFFFFF);
        }
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
