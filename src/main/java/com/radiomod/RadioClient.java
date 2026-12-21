package com.radiomod;

import com.radiomod.client.screen.DabTransmitterScreen;
import com.radiomod.client.screen.DrmTransmitterScreen;
import com.radiomod.client.screen.DrmRadioScreen;
import com.radiomod.client.screen.PortableDrmScreen;
import com.radiomod.client.screen.DrmImageCache;
import com.radiomod.client.screen.DabServerScreen;
import com.radiomod.client.screen.RecorderScreen;
import com.radiomod.client.screen.DirectionalAntennaScreen;
import com.radiomod.client.screen.RadioScreen;
import com.radiomod.client.screen.SonyRadioScreen;
import com.radiomod.client.screen.Dx3Screen;
import com.radiomod.client.screen.TechnisatScreen;
import com.radiomod.client.screen.PureBugScreen;
import com.radiomod.client.screen.TransmitterScreen;
import com.radiomod.client.screen.SignalMeterScreen;
import com.radiomod.client.screen.SpectrumAnalyserScreen;
import com.radiomod.client.screen.RegistryScreen;
import com.radiomod.client.screen.WebTabletScreen;
import com.radiomod.client.screen.AdsbRadarScreen;
import com.radiomod.client.screen.AdsbTransponderScreen;
import com.radiomod.client.screen.NavigatorScreen;
import com.radiomod.client.screen.VorTransmitterScreen;
import com.radiomod.client.screen.RadioDisplayScreen;
import com.radiomod.client.RadioDisplayRenderer;
import com.radiomod.client.Dx3SignalIndicator;
import com.radiomod.signal.DabArtwork.HudImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import com.radiomod.menu.RadioDisplayMenu;
import com.radiomod.menu.RegistryMenu;
import com.radiomod.menu.WebTabletMenu;
import com.radiomod.menu.AdsbRadarMenu;
import com.radiomod.menu.AdsbTransponderMenu;
import com.radiomod.menu.NavigatorMenu;
import com.radiomod.menu.VorTransmitterMenu;
import com.radiomod.client.FmAudioManager;
import com.radiomod.client.SpectrumAnalyserAudio;
import com.radiomod.client.SpectrumConstellation;
import com.radiomod.network.SyncSpectrumPayload;
import com.radiomod.client.PlacedReceiverAudioManager;
import com.radiomod.item.RadioItem;
import com.radiomod.item.TechnisatRadioItem;
import com.radiomod.item.PortableDrmRadioItem;
import com.radiomod.item.NavigatorItem;
import com.radiomod.signal.PortableDrmState;
import com.radiomod.signal.TechnisatPinnedState;
import com.radiomod.network.SyncPortableDrmPayload;
import com.radiomod.network.SyncNavigatorHudPayload;
import com.radiomod.signal.NavigatorHudState;
import com.radiomod.network.SyncTechnisatReceiverHudPayload;
import com.radiomod.signal.FmReceptionState;
import com.radiomod.signal.Dx3PlayerState;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.radiomod.network.SyncDx3PlayerPayload;
import java.util.Locale;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import com.radiomod.menu.RadioMenu;
import com.radiomod.menu.Dx3Menu;
import com.radiomod.menu.SignalMeterMenu;
import com.radiomod.menu.SpectrumAnalyserMenu;
import com.radiomod.signal.SignalMeterState;
import com.radiomod.signal.SpectrumAnalyserState;
import com.radiomod.network.SyncSignalMeterPayload;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = Radio.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = Radio.MODID, value = Dist.CLIENT)
public class RadioClient {
    private static Object pinnedLevel;

    static void onItemTooltip(ItemTooltipEvent event) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        if (Radio.MODID.equals(id.getNamespace()))
            event.getToolTip().add(Component.translatable("tooltip.radio." + id.getPath())
                    .withStyle(ChatFormatting.GRAY));
    }

    public RadioClient(ModContainer container) {
        NeoForge.EVENT_BUS.addListener(RadioClient::onItemTooltip);
        // Allows NeoForge to create a config screen for this mod's configs.
        // The config screen is accessed by going to the Mods screen > clicking on your mod > clicking on config.
        // Do not forget to add translations for your config options to the en_us.json file.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    static void registerScreens(RegisterMenuScreensEvent event) {
        event.<RadioDisplayMenu, RadioDisplayScreen>register(Radio.RADIO_DISPLAY_MENU.get(), RadioDisplayScreen::new);
        event.<RadioMenu, RadioScreen>register(
                Radio.RADIO_MENU.get(),
                (RadioMenu menu, Inventory inventory, Component title) -> new RadioScreen(menu, inventory, title)
        );
        event.<RadioMenu, RadioScreen>register(
                Radio.DIGITAL_RADIO_MENU.get(),
                (RadioMenu menu, Inventory inventory, Component title) -> new RadioScreen(menu, inventory, title, true)
        );
        event.<RadioMenu, SonyRadioScreen>register(Radio.SONY_RADIO_MENU.get(), SonyRadioScreen::new);
        event.<RadioMenu, SonyRadioScreen>register(Radio.DIGITRADIO_210_MENU.get(), SonyRadioScreen::new);
        event.<Dx3Menu, com.radiomod.client.screen.DashboardRadioScreen>register(Radio.DASHBOARD_MENU.get(),
                com.radiomod.client.screen.DashboardRadioScreen::new);
        event.<Dx3Menu, Dx3Screen>register(Radio.DX3_MENU.get(), Dx3Screen::new);
        event.<Dx3Menu, Dx3Screen>register(Radio.DX3_RECEIVER_MENU.get(), Dx3Screen::new);
        event.<Dx3Menu, TechnisatScreen>register(Radio.TECHNISAT_MENU.get(), TechnisatScreen::new);
        event.<Dx3Menu, TechnisatScreen>register(Radio.TECHNISAT_RECEIVER_MENU.get(), TechnisatScreen::new);
        event.<Dx3Menu, PureBugScreen>register(Radio.PURE_BUG_MENU.get(), PureBugScreen::new);
        event.<Dx3Menu, PureBugScreen>register(Radio.PURE_EVOKE_MENU.get(), PureBugScreen::new);
        event.<SignalMeterMenu, SignalMeterScreen>register(Radio.SIGNAL_METER_MENU.get(), SignalMeterScreen::new);
        event.<SpectrumAnalyserMenu, SpectrumAnalyserScreen>register(Radio.SPECTRUM_ANALYSER_MENU.get(), SpectrumAnalyserScreen::new);
        event.<RegistryMenu, RegistryScreen>register(Radio.REGISTRY_MENU.get(), RegistryScreen::new);
        event.<WebTabletMenu, WebTabletScreen>register(Radio.WEB_TABLET_MENU.get(), WebTabletScreen::new);
        event.<WebTabletMenu, WebTabletScreen>register(Radio.WEBSERVER_MENU.get(), WebTabletScreen::new);
        event.<AdsbRadarMenu, AdsbRadarScreen>register(Radio.ADSB_RADAR_MENU.get(), AdsbRadarScreen::new);
        event.<AdsbTransponderMenu, AdsbTransponderScreen>register(Radio.ADSB_TRANSPONDER_MENU.get(), AdsbTransponderScreen::new);
        event.<NavigatorMenu, NavigatorScreen>register(Radio.NAVIGATOR_MENU.get(), NavigatorScreen::new);
        event.<VorTransmitterMenu, VorTransmitterScreen>register(Radio.VOR_TRANSMITTER_MENU.get(), VorTransmitterScreen::new);
        event.register(Radio.SATELLITE_TRANSMITTER_MENU.get(),
                com.radiomod.client.screen.SatelliteTransmitterScreen::new);
        event.register(Radio.TRANSMITTER_MENU.get(), TransmitterScreen::new);
        event.register(Radio.DAB_TRANSMITTER_MENU.get(), DabTransmitterScreen::new);
        event.register(Radio.DRM_TRANSMITTER_MENU.get(), DrmTransmitterScreen::new);
        event.register(Radio.DRM_RADIO_MENU.get(), DrmRadioScreen::new);
        event.register(Radio.PORTABLE_DRM_MENU.get(), PortableDrmScreen::new);
        event.register(Radio.DAB_SERVER_MENU.get(), DabServerScreen::new);
        event.register(Radio.RECORDER_MENU.get(), RecorderScreen::new);
        event.register(Radio.DIRECTIONAL_ANTENNA_MENU.get(), DirectionalAntennaScreen::new);
    }

    @SubscribeEvent
    static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Radio.RADIO_DISPLAY_BLOCK_ENTITY.get(), RadioDisplayRenderer::new);
    }

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (pinnedLevel != minecraft.level) {
            TechnisatPinnedState.clear();
            Dx3PlayerState.clear();
            com.radiomod.client.screen.DashboardRadioScreen.clearPin();
            com.radiomod.client.screen.TiiMapView.clearPin();
            releasePinnedArtwork(minecraft);
            NavigatorHudState.clear();
            SpectrumAnalyserState.clearClient();
            pinnedLevel = minecraft.level;
        }
        if (minecraft.level == null) com.radiomod.client.AudioImportHud.clear();
        SpectrumAnalyserAudio.tick(minecraft);
        SpectrumConstellation.update(SpectrumAnalyserState.freshClient());
        com.radiomod.client.screen.TiiMapView.tickPin(minecraft);
        if (minecraft.isPaused()) {
            return;
        }
        FmAudioManager.get().tick(minecraft);
        PlacedReceiverAudioManager.get().tick(minecraft);
    }

    @SubscribeEvent
    static void onRenderHud(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        int nextY = 8;
        if (player != null) {
            nextY = com.radiomod.client.AudioImportHud.render(event.getGuiGraphics(), minecraft, nextY);
            nextY = renderSpectrumConstellationHud(event.getGuiGraphics(), minecraft, player, nextY);
            nextY = renderMeterHud(event.getGuiGraphics(), minecraft, player, nextY);
            nextY = renderNavigatorHud(event.getGuiGraphics(), minecraft, player, nextY);
            if (TechnisatPinnedState.hasPinned())
                nextY = renderTechnisatReceiverHud(event.getGuiGraphics(), minecraft, nextY);
            nextY = com.radiomod.client.screen.TiiMapView.renderPin(event.getGuiGraphics(), minecraft, nextY);
        }
        if (player != null && PortableDrmRadioItem.isSelected(player)
                && PortableDrmRadioItem.hasInInventory(player)) {
            if (PortableDrmRadioItem.pinned(player))
                renderPortableDrmHud(event.getGuiGraphics(), minecraft, player, false, nextY);
            return;
        }
        if (player == null || !hasRadioInInventory(player)) {
            return;
        }

        if (RadioItem.isDx3Pinned(player) && RadioItem.isDx3Selected(player)) {
            if (RadioItem.isTechnisatSelected(player) && RadioItem.getMode(player) == RadioItem.MODE_DRM)
                renderPortableDrmHud(event.getGuiGraphics(), minecraft, player, true, nextY);
            else if (!com.radiomod.client.screen.DashboardRadioScreen.renderPin(event.getGuiGraphics(), minecraft, nextY))
                renderDx3Hud(event.getGuiGraphics(), minecraft, player, nextY);
            return;
        }
        if (!RadioItem.isHudPinned(player)) {
            return;
        }

        GuiGraphics guiGraphics = event.getGuiGraphics();
        FmReceptionState.Snapshot snapshot = FmReceptionState.getFresh();
        int frequencyKhz = RadioItem.getFrequencyKhz(player);
        String frequencyText = String.format(Locale.ROOT, "%.2f MHz", frequencyKhz / 1000.0);
        String psText = snapshot != null && !snapshot.ps().isBlank() ? snapshot.ps() : "--------";
        String signalText = snapshot != null
                ? String.format(Locale.ROOT, "%.1f dBuV", snapshot.signalDbuv())
                : "--.- dBuV";
        String snrText = snapshot != null
                ? String.format(Locale.ROOT, "%.1f dB", snapshot.snrDb())
                : "--.- dB";
        int berPercent = snapshot != null ? snapshot.rdsBerPercent() : 100;
        String berText = "BER " + berPercent + "%";

        String line1 = "FM " + frequencyText + "  PS " + psText;
        String line2 = "SIG " + signalText + "  SNR " + snrText + "  ";
        int padding = 5;
        int lineHeight = 10;
        int line2Width = minecraft.font.width(line2) + minecraft.font.width(berText);
        int textWidth = Math.max(minecraft.font.width(line1), line2Width);
        int width = textWidth + (padding * 2);
        int height = (lineHeight * 2) + (padding * 2) + 2;
        int x = guiGraphics.guiWidth() - width - 8;
        int y = nextY;

        guiGraphics.fill(x, y, x + width, y + height, 0xC0101018);
        guiGraphics.fill(x, y, x + width, y + 1, 0xFF0CA8E2);
        guiGraphics.drawString(minecraft.font, line1, x + padding, y + padding, 0xFFE6ECF2, false);
        guiGraphics.drawString(minecraft.font, line2, x + padding, y + padding + lineHeight + 1, 0xFFFFFF33, false);
        guiGraphics.drawString(
                minecraft.font,
                berText,
                x + padding + minecraft.font.width(line2),
                y + padding + lineHeight + 1,
                berColor(berPercent),
                false
        );
    }

    private static int renderNavigatorHud(GuiGraphics g, Minecraft minecraft, Player player, int y) {
        var navigator = NavigatorItem.pinnedInInventory(player);
        if (navigator.isEmpty()) return y;
        SyncNavigatorHudPayload state = NavigatorHudState.fresh();
        int first = NavigatorItem.frequency(navigator, 1), second = NavigatorItem.frequency(navigator, 2);
        if (state != null && (state.frequency1Khz() != first || state.frequency2Khz() != second)) state = null;
        int width = Math.min(272, g.guiWidth() - 16), x = g.guiWidth() - width - 8;
        g.fill(x, y, x + width, y + 57, 0xE4162936);
        g.fill(x, y, x + width, y + 2, 0xFF74DCF6);
        g.drawString(minecraft.font, "NAVIGATOR · VOR", x + 6, y + 5, 0xFF74DCF6, false);
        drawNavigatorHudLine(g, minecraft, x + 6, y + 20, width - 12, 1, first, state == null ? null : state.vor1());
        drawNavigatorHudLine(g, minecraft, x + 6, y + 36, width - 12, 2, second, state == null ? null : state.vor2());
        return y + 57 + 6;
    }

    private static int renderSpectrumConstellationHud(GuiGraphics g, Minecraft minecraft, Player player, int y) {
        if (!SpectrumConstellation.pinned() || !SpectrumAnalyserState.hasAnalyser(player)) return y;
        SyncSpectrumPayload sample = SpectrumAnalyserState.freshClient();
        if (!SpectrumConstellation.supported(sample)) return y;
        int width = Math.min(164, g.guiWidth() - 16);
        SpectrumConstellation.render(g, minecraft, sample, g.guiWidth() - width - 8, y, width, 112);
        return y + 118;
    }
    private static void drawNavigatorHudLine(GuiGraphics g, Minecraft minecraft, int x, int y, int width,
                                             int channel, int khz, SyncNavigatorHudPayload.Fix fix) {
        String prefix = String.format(Locale.ROOT, "V%d %.2f  ", channel, khz / 1000.0);
        String detail = fix == null ? "Unavailable"
                : fix.identifier() + " " + String.format(Locale.ROOT, "%03d° %.0f dB", fix.radialDegrees(), fix.snrDb())
                + (fix.dme() ? String.format(Locale.ROOT, "  DME %.0f blocks", fix.dmeBlocks()) : "");
        g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(prefix + detail, width),
                x, y, fix == null ? 0xFFFFAE76 : 0xFFEAF5FF, false);
    }

    private static int renderMeterHud(GuiGraphics g, Minecraft minecraft, Player player, int y) {
        if (!SignalMeterState.hasMeter(player)) return y;
        SyncSignalMeterPayload p = SignalMeterState.freshClient();
        if (p == null || !p.pinned()) return y;
        int width = Math.min(260, g.guiWidth() - 16), x = g.guiWidth() - width - 8;
        int height = p.dab() ? 72 : 62;
        g.fill(x, y, x + width, y + height, 0xE410212A);
        g.fill(x, y, x + width, y + 2, 0xFF51C6C1);
        String tune = p.dab() ? "DAB " + com.radiomod.signal.DabChannel.byIndex(p.channelIndex()).label()
                : String.format(Locale.ROOT, "FM %.2f MHz", p.frequencyKhz() / 1000.0);
        g.drawString(minecraft.font, "METER  " + tune + (p.active() ? "" : "  NO SIGNAL"), x + 7, y + 7, 0xFF82E4DB, false);
        if (!p.active()) return y + height + 6;
        g.drawString(minecraft.font, String.format(Locale.ROOT, "SIG %.1f dBuV   SNR %.1f dB",
                p.signalTenths() / 10.0, p.snrTenths() / 10.0), x + 7, y + 23, 0xFFF1F8F8, false);
        if (p.dab()) {
            g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth("MUX " + p.mux() + "  " + p.correction(), width - 14),
                    x + 7, y + 36, 0xFFD4E8EB, false);
            g.drawString(minecraft.font, "FIC " + meterStatus(p.fic()) + "  MSC " + meterStatus(p.msc())
                    + "  FS " + meterStatus(p.fs()) + "  TII " + p.tii().size(), x + 7, y + 49, 0xFFD4E8EB, false);
        } else {
            g.drawString(minecraft.font, "RDS BER " + p.berPercent() + "%  PI "
                    + (p.pi().isBlank() ? "----" : p.pi()) + "  GRP "
                    + (p.currentGroup().isBlank() ? "--" : p.currentGroup()), x + 7, y + 37, 0xFFD4E8EB, false);
        }
        return y + height + 6;
    }

    private static int renderTechnisatReceiverHud(GuiGraphics g, Minecraft minecraft, int y) {
        SyncTechnisatReceiverHudPayload info = TechnisatPinnedState.fresh();
        int width = Math.min(270, g.guiWidth() - 16), x = g.guiWidth() - width - 8;
        boolean hasTags = info != null && info.active()
                && !info.title().isBlank() && !info.artist().isBlank();
        int height = hasTags ? 80 : 64;
        g.fill(x, y, x + width, y + height, 0xE4081530);
        g.fill(x, y, x + width, y + 2, 0xFF2873D0);
        String band = info == null ? "RADIO" : info.mode() == RadioItem.MODE_DAB ? "DAB+"
                : info.mode() == RadioItem.MODE_DRM ? "DRM" : "FM";
        g.drawString(minecraft.font, "TechniSat  " + band, x + 7, y + 7, 0xFFDCEAFF, false);
        if (info == null || !info.active()) {
            g.drawString(minecraft.font, "Signal unavailable", x + 7, y + 25, 0xFF9FB3D1, false);
            return y + height + 6;
        }
        String frequency = info.mode() == RadioItem.MODE_FM
                ? String.format(Locale.ROOT, "%.2f MHz", info.frequencyKhz() / 1000.0)
                : info.mode() == RadioItem.MODE_DRM ? info.frequencyKhz() + " kHz" : "DAB+";
        String title = info.label().isBlank() ? frequency : info.label();
        g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(title, width - 14),
                x + 7, y + 22, 0xFFF0F5FF, false);
        if (hasTags) {
            g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(info.title(), width - 14),
                    x + 7, y + 37, 0xFFF0F5FF, false);
            g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(info.artist(), width - 14),
                    x + 7, y + 52, 0xFFB8C9E4, false);
        } else {
            g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(info.text(), width - 14),
                    x + 7, y + 37, 0xFFB8C9E4, false);
        }
        g.drawString(minecraft.font, (info.rds() ? "RDS  " : "") + frequency
                + (info.ct() ? "  " + info.time() : ""), x + 7, y + (hasTags ? 67 : 51), 0xFF83ABDC, false);
        return y + height + 6;
    }

    private static void renderPortableDrmHud(GuiGraphics g, Minecraft minecraft, Player player,
                                             boolean technisat, int y) {
        SyncPortableDrmPayload info = PortableDrmState.fresh();
        int frequency = technisat ? TechnisatRadioItem.drmFrequency(player) : PortableDrmRadioItem.frequency(player);
        boolean active = info != null && info.active() && info.frequencyKhz() == frequency;
        int width = Math.min(270, g.guiWidth() - 16), x = g.guiWidth() - width - 8;
        g.fill(x, y, x + width, y + 72, 0xE4122028);
        g.fill(x, y, x + width, y + 2, 0xFF6DDAD1);
        g.drawString(minecraft.font, (technisat ? "TechniSat DRM  " : "DRM  ")
                + com.radiomod.signal.DrmSignal.band(frequency)
                + "  " + frequency + " kHz", x + 7, y + 6, 0xFF6DDAD1, false);
        if (!active) {
            g.drawString(minecraft.font, "DRM Unavailable", x + 7, y + 28, 0xFFFF9B92, false);
            return;
        }
        int textX = info.imageUrl().isBlank() ? 7 : 48;
        if (!info.imageUrl().isBlank()) DrmImageCache.draw(g, info.imageUrl(), x + 7, y + 21, 36);
        String label = info.serviceLabel().isBlank() ? info.shortLabel() : info.serviceLabel();
        g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(label, width - textX - 7),
                x + textX, y + 24, 0xFFEAF4F8, false);
        g.drawString(minecraft.font, "Mode " + "ABCD".charAt(Math.max(0, Math.min(3, info.mode())))
                + "  Opus " + info.opusBitrateKbps() + "k", x + textX, y + 37, 0xFFA3BBC7, false);
        g.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(info.message(), width - textX - 7),
                x + textX, y + 51, 0xFFEAF4F8, false);
    }

    private static String meterStatus(int state) {
        return state == 2 ? "OK" : state == 1 ? "ERR" : "LOST";
    }

    private static ResourceLocation pinnedArtworkTexture;
    private static HudImage pinnedArtwork;
    private static int artworkWidth, artworkHeight;
    private static int hudTop = 0xDB142530, hudBottom = 0xDB142530, hudAccent = 0xFF70C2DC;

    private static void releasePinnedArtwork(Minecraft minecraft) {
        if (pinnedArtworkTexture != null) minecraft.getTextureManager().release(pinnedArtworkTexture);
        pinnedArtworkTexture = null;
        pinnedArtwork = null;
        hudTop = hudBottom = 0xDB142530;
        hudAccent = 0xFF70C2DC;
    }

    private static void preparePinnedArtwork(Minecraft minecraft, HudImage artwork) {
        if (pinnedArtwork == artwork) return;
        releasePinnedArtwork(minecraft);
        pinnedArtwork = artwork;
        if (artwork == null) return;
        int[] pixels = artwork.pixels();
        artworkWidth = artworkHeight = 64;
        if (artwork.slideshow()) {
            try {
                var decoded = ImageIO.read(new ByteArrayInputStream(artwork.mot()));
                if (decoded == null) return;
                artworkWidth = decoded.getWidth();
                artworkHeight = decoded.getHeight();
                if (artworkWidth > 640 || artworkHeight > 480) return;
                pixels = decoded.getRGB(0, 0, artworkWidth, artworkHeight, null, 0, artworkWidth);
                hudTop = sampleHudColor(pixels, artworkWidth, artworkHeight, 0, artworkHeight / 2, 0xDB, 14, .26);
                hudBottom = sampleHudColor(pixels, artworkWidth, artworkHeight, artworkHeight / 2,
                        artworkHeight, 0xDB, 12, .23);
                hudAccent = sampleHudColor(pixels, artworkWidth, artworkHeight, 0, artworkHeight, 0xFF, 102, .58);
            } catch (IOException ignored) {
                return;
            }
        }
        if (pixels == null) return;
        var image = new NativeImage(artworkWidth, artworkHeight, false);
        for (int row = 0; row < artworkHeight; row++) {
            for (int column = 0; column < artworkWidth; column++) {
                int color = pixels[row * artworkWidth + column];
                image.setPixelRGBA(column, row, (color & 0xFF00FF00)
                        | (color & 0xFF0000) >>> 16 | (color & 0xFF) << 16);
            }
        }
        pinnedArtworkTexture = minecraft.getTextureManager().register("dx3_pin_artwork", new DynamicTexture(image));
    }

    private static int sampleHudColor(int[] pixels, int width, int height, int fromY, int toY,
                                      int alpha, int base, double blend) {
        int red = 0, green = 0, blue = 0, count = 0;
        for (int y = fromY; y < toY; y += Math.max(1, height / 16)) {
            for (int x = 0; x < width; x += Math.max(1, width / 16)) {
                int color = pixels[y * width + x];
                red += (color >>> 16) & 255;
                green += (color >>> 8) & 255;
                blue += color & 255;
                count++;
            }
        }
        double weight = blend / Math.max(1, count);
        return (alpha << 24) | ((base + (int) (red * weight)) << 16)
                | ((base + (int) (green * weight)) << 8) | (base + (int) (blue * weight));
    }

    private static void drawPinnedArtwork(GuiGraphics graphics, int x, int y, int width, int height) {
        float scale = Math.min((float) width / artworkWidth, (float) height / artworkHeight);
        graphics.pose().pushPose();
        graphics.pose().translate(x + (width - scale * artworkWidth) / 2,
                y + (height - scale * artworkHeight) / 2, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.blit(pinnedArtworkTexture, 0, 0, 0, 0, artworkWidth, artworkHeight, artworkWidth, artworkHeight);
        graphics.pose().popPose();
    }

    private static void renderDx3Hud(GuiGraphics graphics, Minecraft minecraft, Player player, int y) {
        SyncDx3PlayerPayload info = Dx3PlayerState.getFresh();
        boolean dab = RadioItem.getMode(player) == RadioItem.MODE_DAB;
        boolean fmPlus = RadioItem.getMode(player) == RadioItem.MODE_FM_PLUS;
        boolean active = info != null && info.active();
        String mode = fmPlus ? info != null && info.codec().startsWith("eFM+") ? "eFM+" : "FM+" : dab ? "DAB" : "FM";
        String name = active
                ? !info.longPs().isBlank() ? info.longPs() : info.ps().isBlank() ? mode : info.ps()
                : dab || fmPlus ? mode + " Unavailable" : "FM Signal Lost";
        String radioText = active ? info.rt() : "";
        boolean hasTags = active && !info.title().isBlank() && !info.artist().isBlank();
        var artwork = (dab || fmPlus) && active ? Dx3PlayerState.getArtwork() : null;
        preparePinnedArtwork(minecraft, artwork);
        boolean largeMot = artwork != null && artwork.slideshow() && graphics.guiWidth() >= 170;
        boolean showArtwork = pinnedArtworkTexture != null;
        int width = Math.min(280, graphics.guiWidth() - 16);
        int height = 70;
        int x = graphics.guiWidth() - width - 8;
        graphics.fillGradient(x, y, x + width, y + height, hudTop, hudBottom);
        graphics.fill(x, y, x + width, y + 2, hudAccent);
        String header = (RadioItem.isTechnisatSelected(player) ? "TechniSat  " : "DX3  ") + mode;
        graphics.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(header, Math.max(20, width - 122)),
                x + 7, y + 6, hudAccent, false);
        if (dab) Dx3SignalIndicator.draw(graphics, minecraft.font, info == null ? Double.NaN : info.snrDb(),
                x + width - 49, y + 6);
        int textX = !showArtwork ? 7 : largeMot ? 78 : 46;
        if (showArtwork) {
            if (largeMot) graphics.fill(x + 6, y + 18, x + 72, y + 68, 0x55405764);
            else graphics.fill(x + 6, y + 19, x + 41, y + 54, 0x55405764);
            drawPinnedArtwork(graphics, x + (largeMot ? 7 : 8), y + (largeMot ? 19 : 21),
                    largeMot ? 64 : 32, largeMot ? 48 : 32);
        }
        graphics.drawString(minecraft.font, minecraft.font.plainSubstrByWidth(name, width - textX - 7),
                x + textX, y + 20, 0xFFF0F5F8, false);
        if (hasTags) {
            graphics.drawString(minecraft.font,
                    minecraft.font.plainSubstrByWidth(info.title(), width - textX - 7),
                    x + textX, y + 38, 0xFFF0F5F8, false);
            graphics.drawString(minecraft.font,
                    minecraft.font.plainSubstrByWidth(info.artist(), width - textX - 7),
                    x + textX, y + 53, 0xFFA3BBC7, false);
        } else {
            graphics.drawString(minecraft.font, dab ? "DLS" : "RT", x + textX, y + 34, hudAccent, false);
            if (!radioText.isBlank()) {
                var lines = minecraft.font.split(Component.literal(radioText), width - textX - 7);
                for (int line = 0; line < Math.min(2, lines.size()); line++) {
                    graphics.drawString(minecraft.font, lines.get(line), x + textX,
                            y + 46 + line * 11, 0xFFA3BBC7, false);
                }
            } else {
                graphics.drawString(minecraft.font, "—", x + textX, y + 46, 0xFF78919D, false);
            }
        }
        for (int bar = 0; bar < 5; bar++) {
            int barHeight = 3 + bar * 2;
            graphics.fill(x + width - 43 + bar * 7, y + 17 - barHeight,
                    x + width - 39 + bar * 7, y + 17,
                    active && bar < info.signalBars() ? hudAccent : 0xFF405764);
        }
    }

    private static boolean hasRadioInInventory(Player player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.items.size(); i++) {
            if (inventory.items.get(i).is(Radio.RADIO_ITEM.get())) {
                return true;
            }
            if (inventory.items.get(i).is(Radio.DIGITAL_RADIO_ITEM.get())) {
                return true;
            }
            if (inventory.items.get(i).is(Radio.BLACK_DIGITAL_RADIO_ITEM.get())) {
                return true;
            }
            if (inventory.items.get(i).getItem() instanceof com.radiomod.item.Dx3RadioItem) {
                return true;
            }
            if (inventory.items.get(i).is(Radio.TECHNISAT_RADIO_ITEM.get())) return true;
            if (inventory.items.get(i).getItem() instanceof com.radiomod.item.SonyRadioItem) return true;
        }
        for (int i = 0; i < inventory.offhand.size(); i++) {
            if (inventory.offhand.get(i).is(Radio.RADIO_ITEM.get())) {
                return true;
            }
            if (inventory.offhand.get(i).is(Radio.DIGITAL_RADIO_ITEM.get())) {
                return true;
            }
            if (inventory.offhand.get(i).is(Radio.BLACK_DIGITAL_RADIO_ITEM.get())) {
                return true;
            }
            if (inventory.offhand.get(i).getItem() instanceof com.radiomod.item.Dx3RadioItem) {
                return true;
            }
            if (inventory.offhand.get(i).is(Radio.TECHNISAT_RADIO_ITEM.get())) return true;
            if (inventory.offhand.get(i).getItem() instanceof com.radiomod.item.SonyRadioItem) return true;
        }
        return false;
    }

    private static int berColor(int berPercent) {
        if (berPercent <= 8) {
            return 0xFF8BC34A;
        }
        if (berPercent <= 25) {
            return 0xFFFFEB3B;
        }
        if (berPercent <= 60) {
            return 0xFFFFA726;
        }
        return 0xFFFF5252;
    }
}
