package com.radiomod.client.screen;

import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class DashboardControls {
    static final int TEXT = 0xFFF5F6FA, MUTED = 0xFFADB5C6, BLUE = 0xFF27B5FF;
    private static final int PANEL = 0xFF101521, EDGE = 0xFF354050, SELECTED = 0xFF075CB1;

    private DashboardControls() { }

    static void frame(GuiGraphics g, int x, int y, int w, int h) {
        g.fillGradient(x, y, x + w, y + h, 0xFF131A2A, 0xFF080B13);
        g.fill(x, y, x + w, y + 32, PANEL);
        g.fill(x + 10, y + 31, x + w - 10, y + 32, EDGE);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL);
        g.fill(x, y, x + 2, y + h, EDGE);
    }

    static Button button(Component label, Button.OnPress action, int x, int y, int w, int h,
                         String icon, String help) {
        Button button = new Button(x, y, w, h, label, action, message -> message.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
                Font font = Minecraft.getInstance().font;
                int left = getX(), top = getY(), width = getWidth(), height = getHeight();
                String text = getMessage().getString();
                boolean selected = text.startsWith("> ");
                if (selected) text = text.substring(2);
                pill(g, left, top, width, height, selected ? BLUE : EDGE);
                pill(g, left + 1, top + 1, width - 2, height - 2,
                        selected ? SELECTED : isHoveredOrFocused() && active ? 0xFF25364E : 0xFF181E2A);
                String caption = icon.isEmpty() ? text : icon + "  " + text;
                g.drawCenteredString(font, font.plainSubstrByWidth(caption, width - 8), left + width / 2,
                        top + (height - 8) / 2, active || selected ? TEXT : MUTED);
            }
        };
        button.setTooltip(Tooltip.create(Component.literal(help)));
        return button;
    }

    private static void pill(GuiGraphics g, int x, int y, int width, int height, int color) {
        g.fill(x + 2, y, x + width - 2, y + height, color);
        g.fill(x + 1, y + 1, x + width - 1, y + height - 1, color);
        g.fill(x, y + 2, x + width, y + height - 2, color);
    }

    record Choice(String label, String help) {}

    static final class Dropdown {
        private static final int ROW = 18, MAX_ROWS = 8;
        private Button anchor;
        private List<Choice> choices = List.of();
        private IntConsumer choose;
        private int left, top, width, rows, first, selected;

        void toggle(Button button, List<Choice> entries, int current, int screenWidth, int screenHeight, IntConsumer action) {
            if (anchor == button) {
                close();
                return;
            }
            if (entries.isEmpty()) return;
            anchor = button;
            choices = entries;
            choose = action;
            Font font = Minecraft.getInstance().font;
            width = Math.min(screenWidth - 8, Math.max(button.getWidth(),
                    entries.stream().mapToInt(option -> font.width(option.label()) + 26).max().orElse(0)));
            rows = Math.min(MAX_ROWS, Math.min(choices.size(), Math.max(1, (screenHeight - 28) / ROW)));
            left = Math.clamp(button.getX(), 4, screenWidth - width - 4);
            int below = button.getY() + button.getHeight() + 2;
            top = below + rows * ROW <= screenHeight - 4 ? below
                    : Math.max(4, button.getY() - rows * ROW - 2);
            selected = current < 0 ? 0 : Math.min(current, choices.size() - 1);
            first = Math.clamp(selected - rows / 2, 0, choices.size() - rows);
        }

        void close() {
            anchor = null;
            choices = List.of();
            choose = null;
        }

        private boolean open() {
            if (anchor != null && !anchor.visible) close();
            return anchor != null;
        }

        boolean covers(int mouseX, int mouseY) {
            return open() && indexAt(mouseX, mouseY) >= 0;
        }

        void render(GuiGraphics g, Font font, Screen screen, int mouseX, int mouseY) {
            if (!open()) return;
            int hovered = indexAt(mouseX, mouseY);
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            for (int row = 0; row < rows; row++) {
                int y = top + row * ROW, index = first + row;
                int background = index == hovered ? 0xFF25364E : index == selected ? SELECTED : PANEL;
                g.fill(left, y, left + width, y + ROW, background);
                g.drawString(font, font.plainSubstrByWidth(choices.get(index).label(), width - 20),
                        left + 7, y + 5, TEXT, false);
            }
            if (choices.size() > rows) {
                int height = rows * ROW;
                int thumb = Math.max(5, height * rows / choices.size());
                int offset = (height - thumb) * first / (choices.size() - rows);
                g.fill(left + width - 4, top + offset, left + width - 2, top + offset + thumb, BLUE);
            }
            g.renderOutline(left, top, width, rows * ROW, EDGE);
            g.pose().popPose();
            if (hovered >= 0) screen.setTooltipForNextRenderPass(font.split(
                    Component.literal(choices.get(hovered).help()), Math.min(220, g.guiWidth() - 24)));
        }

        boolean click(double x, double y, int button) {
            if (!open()) return false;
            int index = indexAt(x, y);
            if (button == 0 && index >= 0) select(index);
            else close();
            return true;
        }

        boolean scroll(double amount) {
            if (!open() || amount == 0) return false;
            first = Math.clamp(first - (int) Math.signum(amount), 0, choices.size() - rows);
            return true;
        }

        boolean key(int key) {
            if (!open()) return false;
            switch (key) {
                case GLFW.GLFW_KEY_ESCAPE -> close();
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> select(selected);
                case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN -> {
                    selected = Math.clamp(selected + (key == GLFW.GLFW_KEY_UP ? -1 : 1), 0, choices.size() - 1);
                    first = Math.clamp(first, Math.max(0, selected - rows + 1), Math.min(selected, choices.size() - rows));
                }
                default -> { return true; }
            }
            return true;
        }

        private int indexAt(double x, double y) {
            return x >= left && x < left + width && y >= top && y < top + rows * ROW
                    ? first + (int) (y - top) / ROW : -1;
        }

        private void select(int index) {
            IntConsumer action = choose;
            close();
            action.accept(index);
        }
    }
}
