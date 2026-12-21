package com.radiomod.client.screen;

import com.radiomod.client.LocalAudioUpload;
import com.radiomod.network.AudioLibraryActionPayload;
import com.radiomod.network.SyncAudioLibraryPayload;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Shared server-owned audio catalog. The station or recorder menu stays open behind it. */
public class AudioLibraryScreen extends Screen {
    private record Entry(String id, String name, long bytes, String kind, int songs) {
        boolean playlist() { return kind.equals("Playlist") || kind.equals("Shuffle"); }
    }

    private final Screen parent;
    private final int containerId;
    private final boolean manage;
    private final int fmPlusService;
    private final List<Entry> playlistTracks = new ArrayList<>();
    private boolean composing;
    private Button addTrack;
    private Button removeTrack;
    private Button savePlaylist;
    private EditBox playlistName;
    private final List<Entry> entries = new ArrayList<>();
    private final Button[] rows = new Button[8];
    private Button previous;
    private Button next;
    private Button load;
    private Button rename;
    private Button delete;
    private Button shuffle;
    private EditBox nameInput;
    private String selectedId = "";
    private boolean confirmDelete;
    private int page;
    private int pageCount = 1;
    private long usedBytes, limitBytes;
    private int left;
    private int top;

    public AudioLibraryScreen(Screen parent, int containerId, boolean manage) {
        this(parent, containerId, manage, -1);
    }

    AudioLibraryScreen(Screen parent, int containerId, int fmPlusService) {
        this(parent, containerId, false, fmPlusService);
    }

    private AudioLibraryScreen(Screen parent, int containerId, boolean manage, int fmPlusService) {
        super(Component.literal(manage ? "RECORDER · AUDIO LIBRARY" : "SELECT LIBRARY AUDIO"));
        this.fmPlusService = fmPlusService;
        this.parent = parent;
        this.containerId = containerId;
        this.manage = manage;
    }

    @Override
    protected void init() {
        nameInput = playlistName = null;
        rename = delete = shuffle = addTrack = removeTrack = savePlaylist = null;
        left = (width - 360) / 2;
        top = (height - 300) / 2;
        addRenderableWidget(Button.builder(Component.literal("BACK"), button -> onClose())
                .bounds(left + 292, top + 8, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("REFRESH"), button -> request(page))
                .bounds(left + 226, top + 8, 62, 20).build());
        for (int index = 0; index < rows.length; index++) {
            int row = index;
            rows[index] = addRenderableWidget(Button.builder(Component.empty(), button -> selectRow(row))
                    .bounds(left + 14, top + 48 + index * 22, 332, 21).build());
        }
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> request(page - 1))
                .bounds(left + 14, top + 234, 28, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> request(page + 1))
                .bounds(left + 318, top + 234, 28, 20).build());
        if (manage) {
            addRenderableWidget(Button.builder(Component.literal(composing ? "CANCEL" : "PLAYLIST"), button -> {
                        composing = !composing;
                        playlistTracks.clear();
                        rebuildWidgets();
                    }).bounds(left + 15, top + 25, 68, 20).build());
            if (composing) {
                shuffle = addRenderableWidget(Button.builder(Component.literal("SHUFFLE ORDER"), button -> {
                            java.util.Collections.shuffle(playlistTracks);
                            refreshRows();
                        }).tooltip(Tooltip.create(Component.literal("Randomize the track order before saving")))
                        .bounds(left + 86, top + 25, 102, 20).build());
            } else {
                addRenderableWidget(Button.builder(Component.literal("IMPORT LINKS"), button ->
                                minecraft.setScreen(new LinkImportScreen(this, value -> send("youtube", "", value))))
                        .bounds(left + 86, top + 25, 102, 20).build());
                addRenderableWidget(Button.builder(Component.literal("IMPORT CSV"), button ->
                                LocalAudioUpload.choosePlaylistCsv(containerId))
                        .bounds(left + 193, top + 25, 72, 20).build());
                shuffle = addRenderableWidget(Button.builder(Component.literal("SHUFFLE COPY"), button ->
                                send("shuffle", selectedId, ""))
                        .tooltip(Tooltip.create(Component.literal("Save a copy that reshuffles every playback pass")))
                        .bounds(left + 269, top + 25, 78, 20).build());
            }
        }
        if (manage && composing) {
            playlistName = new EditBox(font, left + 14, top + 265, 126, 20, Component.literal("Playlist name"));
            playlistName.setMaxLength(80);
            playlistName.setHint(Component.literal("Playlist name"));
            playlistName.setResponder(value -> refreshRows());
            addRenderableWidget(playlistName);
            addTrack = addRenderableWidget(Button.builder(Component.literal("ADD ENTRY"), button -> {
                        Entry entry = selectedEntry();
                        if (canAdd(entry))
                            playlistTracks.add(entry);
                        refreshRows();
                    }).bounds(left + 145, top + 265, 65, 20).build());
            removeTrack = addRenderableWidget(Button.builder(Component.literal("REMOVE LAST"), button -> {
                        if (!playlistTracks.isEmpty()) playlistTracks.removeLast();
                        refreshRows();
                    }).bounds(left + 214, top + 265, 64, 20).build());
            savePlaylist = addRenderableWidget(Button.builder(Component.literal("CREATE"), button -> {
                        send("playlist", String.join(",", playlistTracks.stream().map(Entry::id).toList()),
                                playlistName.getValue());
                        composing = false;
                        playlistTracks.clear();
                        rebuildWidgets();
                    }).bounds(left + 282, top + 265, 64, 20).build());
        } else if (manage) {
            nameInput = new EditBox(font, left + 14, top + 267, 150, 18, Component.literal("Audio name"));
            nameInput.setMaxLength(80);
            nameInput.setHint(Component.literal("Name for selected audio"));
            addRenderableWidget(nameInput);
            rename = addRenderableWidget(Button.builder(Component.literal("RENAME"), button -> {
                        if (!selectedId.isEmpty() && !nameInput.getValue().isBlank()) {
                            send("rename", selectedId, nameInput.getValue());
                        }
                    }).bounds(left + 169, top + 265, 66, 20).build());
            delete = addRenderableWidget(Button.builder(Component.literal("DELETE"), button -> {
                        if (selectedId.isEmpty()) return;
                        if (!confirmDelete) {
                            confirmDelete = true;
                            delete.setMessage(Component.literal("CONFIRM"));
                        } else {
                            send("delete", selectedId, "");
                            selectedId = "";
                            confirmDelete = false;
                            delete.setMessage(Component.literal("DELETE"));
                        }
                    }).bounds(left + 239, top + 265, 67, 20).build());
            addRenderableWidget(Button.builder(Component.literal("UPLOAD"), button ->
                            LocalAudioUpload.chooseAndUpload(containerId, "library"))
                    .bounds(left + 310, top + 265, 44, 20).build());
        } else {
            load = addRenderableWidget(Button.builder(Component.literal("LOAD SELECTED AUDIO"), button -> {
                        if (!selectedId.isEmpty()) {
                            if (fmPlusService >= 0) {
                                send("select_plus", selectedId, "", fmPlusService);
                                if (parent instanceof FmPlusScreen plus && minecraft.player != null)
                                    plus.previewLibrarySource(fmPlusService, "radio-file://" + minecraft.player.getUUID() + "/" + selectedId);
                            } else send("select", selectedId, "");
                            onClose();
                        }
                    }).bounds(left + 82, top + 264, 196, 22).build());
        }
        refreshRows();
        request(page);
    }

    private void selectRow(int index) {
        if (index >= entries.size()) return;
        Entry entry = entries.get(index);
        selectedId = entry.id();
        confirmDelete = false;
        if (delete != null) delete.setMessage(Component.literal("DELETE"));
        if (nameInput != null) nameInput.setValue(entry.name());
        refreshRows();
    }

    private void request(int requestedPage) {
        if (requestedPage < 0 || requestedPage >= pageCount) return;
        send("list", "", "", requestedPage);
    }

    private void send(String action, String id, String name) {
        send(action, id, name, page);
    }

    private void send(String action, String id, String name, int requestedPage) {
        PacketDistributor.sendToServer(new AudioLibraryActionPayload(containerId, action, id, name, requestedPage));
    }

    public static void receive(SyncAudioLibraryPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof AudioLibraryScreen screen && screen.containerId == payload.containerId()) {
            screen.update(payload);
        } else if (minecraft.screen instanceof RecorderScreen recorder) {
            recorder.setStorage(payload);
        }
    }

    private void update(SyncAudioLibraryPayload payload) {
        page = payload.page();
        pageCount = payload.pageCount();
        usedBytes = payload.usedBytes();
        limitBytes = payload.limitBytes();
        if (parent instanceof RecorderScreen recorder) recorder.setStorage(payload);
        entries.clear();
        for (String line : payload.entries().split("\\n")) {
            String[] parts = line.split("\\|", 5);
            if (parts.length < 3) continue;
            try {
                entries.add(new Entry(parts[0], new String(Base64.getUrlDecoder().decode(parts[2]),
                        StandardCharsets.UTF_8), Long.parseLong(parts[1]), parts.length >= 4 ? parts[3] : "Song",
                        parts.length == 5 ? Integer.parseInt(parts[4]) : 1));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (entries.stream().noneMatch(entry -> entry.id().equals(selectedId))) {
            selectedId = "";
        }
        refreshRows();
    }

    private void refreshRows() {
        for (int index = 0; index < rows.length; index++) {
            Button button = rows[index];
            if (button == null) continue;
            boolean present = index < entries.size();
            button.visible = present;
            if (present) {
                Entry entry = entries.get(index);
                String name = font.plainSubstrByWidth(entry.name(), 198);
                String size = entry.bytes() < 1048576
                        ? String.format(java.util.Locale.ROOT, "%.0f KiB", Math.max(1.0, entry.bytes() / 1024.0))
                        : String.format(java.util.Locale.ROOT, "%.1f MiB", entry.bytes() / 1048576.0);
                button.setMessage(Component.literal((entry.id().equals(selectedId) ? "▶ " : "  ")
                        + name + "   ·   " + (entry.playlist() ? entry.songs() + " songs" + ("Shuffle".equals(entry.kind()) ? " · Shuffle" : "") : entry.kind())
                        + "   ·   " + size));
            }
        }
        if (previous != null) previous.active = page > 0;
        if (next != null) next.active = page + 1 < pageCount;
        if (load != null) load.active = !selectedId.isEmpty();
        if (rename != null) rename.active = !selectedId.isEmpty();
        if (delete != null) delete.active = !selectedId.isEmpty();
        Entry entry = selectedEntry();
        if (shuffle != null) shuffle.active = composing ? playlistTracks.size() >= 2
                : entry != null && entry.playlist() && entry.songs() >= 2;
        if (addTrack != null) {
            addTrack.active = canAdd(entry);
            removeTrack.active = !playlistTracks.isEmpty();
            removeTrack.setTooltip(playlistTracks.isEmpty() ? null : Tooltip.create(Component.literal(
                    "Remove last entry in playback order: " + playlistTracks.getLast().name())));
            savePlaylist.active = !playlistTracks.isEmpty() && !playlistName.getValue().isBlank();
        }
    }

    private int playlistSongCount() {
        return playlistTracks.stream().mapToInt(Entry::songs).sum();
    }

    private boolean canAdd(Entry entry) {
        return entry != null && entry.songs() > 0
                && playlistSongCount() + entry.songs() <= AudioLibraryActionPayload.MAX_PLAYLIST_TRACKS;
    }

    private Entry selectedEntry() {
        return entries.stream().filter(entry -> entry.id().equals(selectedId)).findFirst().orElse(null);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        TransmitterUi.frame(graphics, left, top, 360, 300);
        graphics.drawString(font, title, left + 14, top + 14, TransmitterUi.TEXT, false);
        if (!manage) graphics.drawString(font, "Choose a song, playlist, or YouTube import",
                left + 15, top + 33, TransmitterUi.MUTED, false);
        if (entries.isEmpty()) graphics.drawCenteredString(font, "No audio in your library", left + 180,
                top + 118, TransmitterUi.MUTED);
        if (composing) {
            String detail = playlistTracks.isEmpty() ? "Add songs or playlists in playback order."
                    : playlistSongCount() + " / " + AudioLibraryActionPayload.MAX_PLAYLIST_TRACKS + " songs · Last: " + playlistTracks.getLast().name();
            graphics.drawString(font, font.plainSubstrByWidth(detail, 330), left + 14, top + 253,
                    TransmitterUi.MUTED, false);
        }
        graphics.drawString(font, "Page " + (page + 1) + " / " + pageCount,
                left + 151, top + 240, TransmitterUi.TEXT, false);
        if (limitBytes > 0 && !composing) graphics.drawString(font, String.format(java.util.Locale.ROOT,
                "%.1f MiB free of %.0f MiB", Math.max(0, limitBytes - usedBytes) / 1048576.0,
                limitBytes / 1048576.0), left + 14, top + 252, TransmitterUi.MUTED, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (minecraft != null && (nameInput != null && nameInput.isFocused()
                || playlistName != null && playlistName.isFocused())
                && minecraft.options.keyInventory.matches(keyCode, scanCode)) return true;
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && nameInput != null && nameInput.isFocused() && !selectedId.isEmpty()) {
            send("rename", selectedId, nameInput.getValue());
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class LinkImportScreen extends Screen {
        private final Screen parent;
        private final Consumer<String> importVideo;
        private EditBox link;

        private LinkImportScreen(Screen parent, Consumer<String> importVideo) {
            super(Component.literal("Import audio links"));
            this.parent = parent;
            this.importVideo = importVideo;
        }

        @Override protected void init() {
            int left = width / 2 - 150, top = height / 2 - 49;
            link = new EditBox(font, left + 12, top + 32, 276, 19, title);
            link.setMaxLength(1024);
            link.setHint(Component.literal("Spotify or YouTube URLs separated by spaces"));
            addRenderableWidget(link);
            Button submit = addRenderableWidget(Button.builder(Component.literal("QUEUE IMPORTS"), button -> submit())
                    .bounds(left + 160, top + 64, 128, 20).build());
            submit.active = false;
            link.setResponder(value -> submit.active = !value.isBlank());
            addRenderableWidget(Button.builder(Component.literal("BACK"), button -> onClose())
                    .bounds(left + 12, top + 64, 70, 20).build());
            setInitialFocus(link);
        }

        @Override public void renderBackground(GuiGraphics graphics, int x, int y, float tick) {
            super.renderBackground(graphics, x, y, tick);
            int left = width / 2 - 150, top = height / 2 - 49;
            TransmitterUi.frame(graphics, left, top, 300, 98);
            graphics.drawString(font, title, left + 12, top + 12, TransmitterUi.TEXT, false);
        }

        @Override public boolean keyPressed(int key, int scan, int mods) {
            if (link.isFocused() && minecraft.options.keyInventory.matches(key, scan)) return true;
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submit();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }

        private void submit() {
            if (link.getValue().isBlank()) return;
            importVideo.accept(link.getValue());
            onClose();
        }

        @Override public void onClose() { minecraft.setScreen(parent); }
        @Override public boolean isPauseScreen() { return false; }
    }

}
