package com.radiomod.menu;

import com.radiomod.Radio;
import com.radiomod.blockentity.WebserverBlockEntity;
import com.radiomod.blockentity.AdsbServerBlockEntity;
import com.radiomod.blockentity.AdsbReceiverBlockEntity;
import com.radiomod.blockentity.VorTransmitterBlockEntity;
import com.radiomod.network.SyncAdsbTabletPayload;
import com.radiomod.network.SyncPropagationPayload;
import com.radiomod.network.SyncAdsbRadarPayload;
import com.radiomod.signal.AdsbReception;
import com.radiomod.signal.MeteorScatter;
import com.radiomod.signal.PropagationEffects;
import com.radiomod.signal.AdsbServerNetwork;
import com.radiomod.signal.VorNetwork;
import com.radiomod.network.SyncWebTabletPayload;
import com.radiomod.network.SyncMagicDabPayload;
import com.radiomod.network.SyncMagicDabLogoPayload;
import com.radiomod.network.WebTabletActionPayload;
import com.radiomod.signal.WebserverNetwork;
import com.radiomod.signal.WebserverReception;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** Remote list and shared tuner; block opening also permits local configuration. */
public class WebTabletMenu extends AbstractContainerMenu {
    private final Player player;
    @Nullable private final BlockPos localPos;
    private String selectedDimension = "";
    private long selectedPos;
    private int laptopApp;
    private int lastSentTick = -1000;
    private SyncWebTabletPayload snapshot;
    private SyncMagicDabPayload magicDabSnapshot;
    private byte[] lastMot;
    private boolean watchMot = true;
    private static final byte[] EMPTY_ART = new byte[0];

    private final Map<String, byte[]> magicDabLogos = new java.util.LinkedHashMap<>();
    private final java.util.Set<String> sentMagicDabLogos = new java.util.HashSet<>();

    public byte[] magicDabLogo(String id) { return magicDabLogos.get(id); }
    public void setMagicDabLogo(SyncMagicDabLogoPayload logo) {
        if (!player.level().isClientSide()) return;
        magicDabLogos.put(logo.imageId(), logo.png());
        if (magicDabLogos.size() > 1024) magicDabLogos.remove(magicDabLogos.keySet().iterator().next());
    }

    public SyncMagicDabPayload magicDabSnapshot() { return magicDabSnapshot; }
    public void setMagicDabSnapshot(SyncMagicDabPayload next) {
        if (!player.level().isClientSide()) return;
        byte[] mot = next.mot();
        if (mot.length == 1) mot = magicDabSnapshot == null ? EMPTY_ART : magicDabSnapshot.mot();
        magicDabSnapshot = new SyncMagicDabPayload(containerId, next.view(), mot);
    }
    private SyncAdsbTabletPayload adsbSnapshot;
    private boolean adsbMode;
    private boolean propagationMode;
    private SyncPropagationPayload propagationSnapshot;
    private String adsbDimension = "";
    private int adsbCenterX, adsbCenterZ;
    private int adsbRangeKm = 70;

    public WebTabletMenu(int id, Inventory inventory) { this(id, inventory, null); }
    public WebTabletMenu(int id, Inventory inventory, @Nullable BlockPos localPos) {
        super(localPos == null ? Radio.WEB_TABLET_MENU.get() : Radio.WEBSERVER_MENU.get(), id);
        player = inventory.player;
        this.localPos = localPos;
        if (localPos != null) {
            selectedDimension = player.level().dimension().location().toString();
            selectedPos = localPos.asLong();
        }
    }
    public static void openLaptop(Player player, BlockPos pos) {
        player.openMenu(new SimpleMenuProvider((id, inventory, owner) -> new WebTabletMenu(id, inventory, pos),
                Component.translatable("container.radio.laptop")), buffer -> buffer.writeBlockPos(pos));
    }

    public boolean laptopMode() {
        return localPos != null && player.level().getBlockState(localPos).is(Radio.LAPTOP_BLOCK.get());
    }

    public boolean localConfig() { return localPos != null; }
    public SyncWebTabletPayload snapshot() { return snapshot; }
    public void setSnapshot(SyncWebTabletPayload value) {
        if (!player.level().isClientSide()) return;
        if (!value.magicDab() || snapshot == null || snapshot.selectedPos() != value.selectedPos()
                || !snapshot.selectedDimension().equals(value.selectedDimension())) {
            magicDabSnapshot = null;
            magicDabLogos.clear();
        }
        snapshot = value;
    }
    public SyncAdsbTabletPayload adsbSnapshot() { return adsbSnapshot; }
    public void setAdsbSnapshot(SyncAdsbTabletPayload value) {
        if (player.level().isClientSide()) adsbSnapshot = value;
    }
    public void clearAdsbSnapshot() { if (player.level().isClientSide()) adsbSnapshot = null; }
    public SyncPropagationPayload propagationSnapshot() { return propagationSnapshot; }
    public void setPropagationSnapshot(SyncPropagationPayload value) {
        if (player.level().isClientSide()) propagationSnapshot = value;
    }

    @Override public void broadcastChanges() {
        super.broadcastChanges();
        if (player instanceof ServerPlayer serverPlayer && player.tickCount - lastSentTick >= (propagationMode ? 20 : adsbMode ? 10 : 4)) {
            if (propagationMode) sendPropagation(serverPlayer);
            else if (adsbMode) sendAdsb(serverPlayer); else send(serverPlayer);
        }
    }
    private void sendPropagation(ServerPlayer receiver) {
        lastSentTick = player.tickCount;
        ServerLevel level = receiver.serverLevel();
        propagationSnapshot = new SyncPropagationPayload(containerId, MeteorScatter.status(level),
                PropagationEffects.status(level, PropagationEffects.Kind.SPORADIC),
                PropagationEffects.status(level, PropagationEffects.Kind.TROPO),
                PropagationEffects.status(level, PropagationEffects.Kind.AURORA, receiver.position()));
        PacketDistributor.sendToPlayer(receiver, propagationSnapshot);
    }
    private void send(ServerPlayer serverPlayer) {
        lastSentTick = player.tickCount;
        WebserverBlockEntity webserver = selected();
        List<SyncWebTabletPayload.Entry> entries = new ArrayList<>();
        if (webserver == null) {
            for (ServerLevel level : serverPlayer.getServer().getAllLevels()) {
                for (BlockPos pos : WebserverNetwork.get(level)) {
                    if (level.getBlockEntity(pos) instanceof WebserverBlockEntity listed)
                        entries.add(new SyncWebTabletPayload.Entry(level.dimension().location().toString(),
                                pos.asLong(), listed.location(), listed.magicDab(),
                                listed.magicDab() ? listed.backgroundUrl() : ""));
                }
            }
            entries.sort(Comparator.comparing(SyncWebTabletPayload.Entry::location, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(SyncWebTabletPayload.Entry::dimension)
                    .thenComparingLong(SyncWebTabletPayload.Entry::pos));
            if (entries.size() > 1024) entries = entries.subList(0, 1024);
        }
        boolean laptop = webserver != null && webserver.laptop();
        boolean magic = webserver != null && (webserver.magicDab() || laptop && laptopApp == 2);
        if (laptop && laptopApp == 1) webserver.sampleLaptopFm();
        WebserverReception.Sample sample = webserver == null || magic || laptop && laptopApp != 1
                ? WebserverReception.Sample.EMPTY : webserver.sample();
        int[] history = webserver == null || magic ? new int[60] : webserver.history();
        if (webserver == null) java.util.Arrays.fill(history, -1000);
        snapshot = new SyncWebTabletPayload(containerId, localConfig(), List.copyOf(entries),
                webserver == null ? "" : selectedDimension, webserver == null ? 0 : selectedPos,
                webserver != null, webserver == null ? "" : webserver.location(),
                webserver == null ? "" : webserver.backgroundUrl(),
                webserver == null ? 0x8BD15B : webserver.themeColor(magic),
                webserver != null && webserver.hasAntennaConnected(),
                webserver != null && webserver.drm(), webserver == null ? 101700 : webserver.frequencyKhz(),
                sample.signal(), (int) Math.round(sample.signalDbuv() * 10),
                (int) Math.round(sample.snrDb() * 10), sample.berPercent(),
                sample.ps(), sample.pi(), sample.country(), sample.rt(), sample.identified(),
                sample.stationName(), sample.txX(), sample.txY(), sample.txZ(), sample.powerW(),
                sample.azimuthDegrees(), sample.distanceMeters(), sample.logo(), history,
                sample.streamUrl(), sample.sourceUrl(), sample.afFrequenciesKhz(), webserver == null || magic ? 0
                        : (int) Math.round(com.radiomod.signal.ReceptionEnvironment.sample(webserver.getLevel(),
                                net.minecraft.world.phys.Vec3.atCenterOf(webserver.getBlockPos())).multipath() * 10), magic);
        PacketDistributor.sendToPlayer(serverPlayer, snapshot);
        if (magic) {
            if (laptop) webserver.touchLaptopDab();
            int viewers = (int) serverPlayer.getServer().getPlayerList().getPlayers().stream()
                    .filter(viewer -> viewer.containerMenu instanceof WebTabletMenu menu
                            && menu.selectedPos == selectedPos && menu.selectedDimension.equals(selectedDimension)
                            && (!laptop || menu.laptopApp == 2)
                            && !menu.adsbMode && !menu.propagationMode).count();
            var receiver = webserver.dabReception();
            var view = receiver.view(webserver, serverPlayer.connection.latency(), viewers);
            byte[] mot = receiver.mot(webserver);
            PacketDistributor.sendToPlayer(serverPlayer, new SyncMagicDabPayload(containerId, view,
                    !watchMot ? EMPTY_ART : mot == lastMot ? new byte[]{0} : mot == null ? EMPTY_ART : mot));
            lastMot = watchMot ? mot : null;
            var logoIds = new java.util.LinkedHashSet<String>();
            view.services().stream()
                    .filter(service -> service.channel() == view.channel() && service.sid().equalsIgnoreCase(view.sid()))
                    .forEach(service -> logoIds.add(service.logo()));
            view.services().forEach(service -> logoIds.add(service.logo()));
            sentMagicDabLogos.retainAll(logoIds);
            int sent = 0;
            for (String id : logoIds) {
                if (id.isBlank() || sentMagicDabLogos.contains(id)) continue;
                byte[] png = receiver.logoPng(id);
                if (png == null || png.length > 70_000) continue;
                PacketDistributor.sendToPlayer(serverPlayer, new SyncMagicDabLogoPayload(containerId, id, png));
                sentMagicDabLogos.add(id);
                if (++sent == 3) break;
            }
        } else {
            lastMot = null;
            sentMagicDabLogos.clear();
        }
    }
    @Nullable private WebserverBlockEntity selected() {
        if (localPos != null)
            return player.level().getBlockEntity(localPos) instanceof WebserverBlockEntity webserver ? webserver : null;
        if (selectedDimension.isBlank() || !(player instanceof ServerPlayer serverPlayer)) return null;
        try {
            ResourceKey<net.minecraft.world.level.Level> key = ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.parse(selectedDimension));
            ServerLevel level = serverPlayer.getServer().getLevel(key);
            BlockPos pos = BlockPos.of(selectedPos);
            return level != null && WebserverNetwork.get(level).contains(pos)
                    && level.getBlockEntity(pos) instanceof WebserverBlockEntity webserver ? webserver : null;
        } catch (IllegalArgumentException ignored) { return null; }
    }
    private int lastTabletMapTick = -20;
    private com.radiomod.network.TabletMapPayloads.View tabletMap;
    public com.radiomod.network.TabletMapPayloads.View tabletMap() { return tabletMap; }
    public void setTabletMap(com.radiomod.network.TabletMapPayloads.View view) { tabletMap = view; }

    public void requestTabletMap(ServerPlayer viewer, com.radiomod.network.TabletMapPayloads.Request request) {
        if (localConfig() || viewer.tickCount - lastTabletMapTick < 8) return;
        lastTabletMapTick = viewer.tickCount;
        com.radiomod.server.TabletMaps.send(viewer, request);
    }

    private int lastTiiMapTick = -20;

    public void requestTiiMap(ServerPlayer viewer, com.radiomod.network.RequestTiiMapPayload request) {
        if (adsbMode || propagationMode || viewer.tickCount - lastTiiMapTick < 8) return;
        var webserver = selected();
        if (webserver == null || !(webserver.magicDab() || webserver.laptop() && laptopApp == 2)
                || !(webserver.getLevel() instanceof ServerLevel level)) return;
        lastTiiMapTick = viewer.tickCount;
        var point = com.radiomod.signal.MovingRadioPositions.world(level, webserver.receivePos());
        int frequency = com.radiomod.signal.DabChannel.byIndex(webserver.dabChannel()).frequencyKhz();
        com.radiomod.server.TiiMap.send(viewer, request, level, point, frequency,
                webserver.dabReception().tunedGroup(webserver), 0);
    }

    private void sendAdsb(ServerPlayer serverPlayer) {
        lastSentTick = player.tickCount;
        List<SyncAdsbTabletPayload.Entry> servers = new ArrayList<>();
        ServerLevel mapLevel = serverPlayer.serverLevel();
        for (ServerLevel level : serverPlayer.getServer().getAllLevels()) {
            if (level.dimension().location().toString().equals(adsbDimension)) mapLevel = level;
            for (BlockPos pos : AdsbServerNetwork.get(level))
                if (level.getBlockEntity(pos) instanceof AdsbServerBlockEntity)
                    servers.add(new SyncAdsbTabletPayload.Entry(level.dimension().location().toString(),
                            pos.asLong(), "ADS-B " + pos.toShortString()));
        }
        servers.sort(Comparator.comparing(SyncAdsbTabletPayload.Entry::name)
                .thenComparing(SyncAdsbTabletPayload.Entry::dimension));
        if (servers.size() > 512) servers = servers.subList(0, 512);
        if (adsbDimension.isBlank() || !mapLevel.dimension().location().toString().equals(adsbDimension)) {
            adsbDimension = mapLevel.dimension().location().toString();
            centerOnNetwork(mapLevel, serverPlayer);
        }
        BlockPos center = new BlockPos(adsbCenterX, 64, adsbCenterZ);
        boolean connected = false;
        Map<String, AdsbReception.Contact> strongest = new HashMap<>();
        for (BlockPos pos : AdsbServerNetwork.get(mapLevel)) {
            if (!(mapLevel.getBlockEntity(pos) instanceof AdsbServerBlockEntity server)) continue;
            AdsbReceiverBlockEntity receiver = server.receiver();
            if (receiver == null || !receiver.hasAntennaConnected()) continue;
            connected = true;
            for (AdsbReception.Contact contact : AdsbReception.receive(receiver)) {
                String key = contact.sourceId() + "/" + contact.identifier();
                AdsbReception.Contact previous = strongest.get(key);
                if (previous == null || contact.snrDb() > previous.snrDb()) strongest.put(key, contact);
            }
        }
        List<SyncAdsbRadarPayload.Contact> contacts = new ArrayList<>();
        List<AdsbReception.Contact> sorted = strongest.values().stream()
                .sorted(Comparator.comparing(AdsbReception.Contact::identifier, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(AdsbReception.Contact::sourceId)).limit(128).toList();
        for (AdsbReception.Contact contact : sorted)
            contacts.add(new SyncAdsbRadarPayload.Contact(contact.identifier(), contact.operator(), contact.carrier(),
                    contact.x(), contact.y(), contact.z(),
                    (float) ((contact.x() - center.getX()) * com.radiomod.Config.getKilometersPerBlock()),
                    (float) ((contact.z() - center.getZ()) * com.radiomod.Config.getKilometersPerBlock()),
                    (float) contact.rangeKm(), (float) contact.distanceKm(), (float) contact.snrDb(),
                    contact.headingDegrees(), (float) contact.speedKmH()));
        List<SyncAdsbTabletPayload.VorMarker> vors = new ArrayList<>();
        for (BlockPos pos : VorNetwork.get(mapLevel)) {
            if (!(mapLevel.getBlockEntity(pos) instanceof VorTransmitterBlockEntity vor)) continue;
            vors.add(new SyncAdsbTabletPayload.VorMarker(pos.asLong(), vor.identifier(),
                    vor.frequencyKhz(), vor.hasDmeAttached(), vor.hasAntennaConnected()));
            if (vors.size() == 512) break;
        }
        vors.sort(Comparator.comparing(SyncAdsbTabletPayload.VorMarker::identifier)
                .thenComparingInt(SyncAdsbTabletPayload.VorMarker::frequencyKhz));
        adsbSnapshot = new SyncAdsbTabletPayload(containerId, List.copyOf(servers),
                adsbDimension, 0, true, connected, center.getX(), center.getY(), center.getZ(), adsbRangeKm,
                com.radiomod.Config.getKilometersPerBlock(), List.copyOf(vors),
                List.copyOf(contacts));
        PacketDistributor.sendToPlayer(serverPlayer, adsbSnapshot);
    }
    private void centerOnNetwork(ServerLevel level, ServerPlayer viewer) {
        var positions = AdsbServerNetwork.get(level);
        if (positions.isEmpty()) {
            adsbCenterX = viewer.getBlockX(); adsbCenterZ = viewer.getBlockZ();
        } else {
            adsbCenterX = (int) (positions.stream().mapToLong(BlockPos::getX).sum() / positions.size());
            adsbCenterZ = (int) (positions.stream().mapToLong(BlockPos::getZ).sum() / positions.size());
        }
    }
    public void action(ServerPlayer sender, WebTabletActionPayload request) {
        if (sender != player || request.containerId() != containerId || !stillValid(sender)) return;
        if ("propagation_mode".equals(request.action()) && localPos == null) {
            propagationMode = request.number() != 0;
            if (propagationMode) {
                adsbMode = false;
                sendPropagation(sender);
            } else send(sender);
            return;
        }
        if ("adsb_mode".equals(request.action()) && localPos == null) {
            propagationMode = false;
            adsbMode = request.number() != 0;
            if (adsbMode) { selectedDimension = ""; selectedPos = 0; }
            if (adsbMode && adsbDimension.isBlank()) {
                adsbDimension = sender.serverLevel().dimension().location().toString();
                centerOnNetwork(sender.serverLevel(), sender);
            }
            if (adsbMode) sendAdsb(sender); else send(sender);
            return;
        }
        if (adsbMode) {
            switch (request.action()) {
                case "adsb_dim" -> {
                    for (ServerLevel level : sender.getServer().getAllLevels()) {
                        if (!level.dimension().location().toString().equals(request.dimension())
                                || AdsbServerNetwork.get(level).isEmpty()) continue;
                        adsbDimension = request.dimension();
                        centerOnNetwork(level, sender);
                        break;
                    }
                }
                case "adsb_pan" -> {
                    adsbCenterX = Math.clamp(request.number(), -29_999_984, 29_999_984);
                    adsbCenterZ = (int) Math.clamp(request.position(), -29_999_984L, 29_999_984L);
                }
                case "adsb_range" -> {
                    if (request.number() == 1 || request.number() == 2 || request.number() == 5
                            || request.number() == 10 || request.number() == 25 || request.number() == 70
                            || request.number() == 140 || request.number() == 280) adsbRangeKm = request.number();
                }
                default -> { return; }
            }
            sendAdsb(sender);
            return;
        }
        if ("select".equals(request.action())) {
            if (localPos != null) return;
            selectedDimension = request.dimension(); selectedPos = request.position();
            lastMot = null;
            sentMagicDabLogos.clear();
            watchMot = true;
            if (selected() == null) { selectedDimension = ""; selectedPos = 0; }
        } else if ("back".equals(request.action())) {
            if (localPos == null) { selectedDimension = ""; selectedPos = 0; }
        } else {
            WebserverBlockEntity webserver = selected();
            if (webserver == null) return;
            boolean dabApp = webserver.magicDab() || webserver.laptop() && laptopApp == 2;
            switch (request.action()) {
                case "laptop_app" -> {
                    if (!webserver.laptop() || localPos == null) return;
                    if (request.number() == 3) {
                        sender.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                                new SpectrumAnalyserMenu(id, inventory, localPos),
                                Component.translatable("container.radio.laptop")),
                                buffer -> { buffer.writeBoolean(true); buffer.writeBlockPos(localPos); });
                        return;
                    }
                    laptopApp = Math.clamp(request.number(), 0, 2);
                    watchMot = true;
                    lastMot = null;
                }
                case "dab_favourite" -> {
                    if (webserver.laptop() && dabApp) webserver.toggleFavourite(request.value());
                }
                case "dab_channel" -> {
                    if (dabApp) webserver.tuneDab(request.number(), "");
                }
                case "dab_service" -> {
                    if (dabApp) webserver.dabReception().select(webserver, request.number(), request.value());
                }
                case "dab_scan" -> {
                    if (dabApp) webserver.dabReception().rescan(webserver);
                }
                case "dab_art" -> watchMot = request.number() != 0;
                case "mode" -> webserver.setMode(request.number() != 0);
                case "tune" -> webserver.setFrequencyKhz(request.number());
                case "step" -> webserver.setFrequencyKhz(webserver.frequencyKhz()
                        + (request.number() < 0 ? -1 : 1) * (webserver.drm() ? 1 : 100));
                case "location" -> { if (canConfigure(webserver)) webserver.setLocation(request.value()); }
                case "background" -> { if (canConfigure(webserver)) webserver.setBackgroundUrl(request.value()); }
                case "color" -> { if (canConfigure(webserver)) webserver.setThemeColor(request.number()); }
                default -> { return; }
            }
        }
        send(sender);
    }
    private boolean canConfigure(WebserverBlockEntity webserver) {
        return localPos != null && webserver.getLevel() == player.level()
                && localPos.equals(webserver.getBlockPos()) && stillValid(player);
    }
    @Override public boolean stillValid(Player player) {
        return localPos == null || player.level().getBlockEntity(localPos) instanceof WebserverBlockEntity
                && player.distanceToSqr(localPos.getX() + .5, localPos.getY() + .5, localPos.getZ() + .5) <= 64;
    }
    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
}
