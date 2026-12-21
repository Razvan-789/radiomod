package com.radiomod.server;

import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.blockentity.DrmTransmitterBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.network.TabletMapPayloads;
import com.radiomod.network.TabletMapPayloads.Site;
import com.radiomod.signal.SignalNetwork;
import com.radiomod.signal.TransmitterSites;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

public final class TabletMaps {
    private static final Map<ServerLevel, Catalog> CATALOGS = new WeakHashMap<>();
    private record Catalog(long revision, List<Site> sites, Map<Long, List<Site>> members) { }

    private TabletMaps() { }

    public static void send(ServerPlayer player, TabletMapPayloads.Request request) {
        if (request.span() < 128 || request.span() > 2_000_000 || request.aspect() < 256 || request.aspect() > 4096
                || Math.abs((long) request.x()) > 35_000_000 || Math.abs((long) request.z()) > 35_000_000) return;
        var dimensions = new ArrayList<String>();
        ServerLevel chosen = null;
        for (ServerLevel level : player.getServer().getAllLevels()) {
            String id = level.dimension().location().toString();
            if (id.length() > 128) continue;
            dimensions.add(id);
            if (id.equals(request.dimension())) chosen = level;
        }
        if (chosen == null) return;
        int horizontal = (int) Math.round(request.span() * request.aspect() / 1024.0);
        int columns = TabletMapPayloads.COLUMNS, rows = TabletMapPayloads.ROWS;
        short[] terrain = TerrainSurvey.mapHeights(chosen, request.x(), request.z(), horizontal, request.span(), columns, rows);
        byte[] coverage = new byte[0];
        List<Site> sites = List.of();
        if (request.transmitters()) {
            Catalog catalog = catalog(chosen);
            List<Site> selected = request.coverage() == null ? List.of()
                    : catalog.members.getOrDefault(request.coverage(), List.of());
            var entries = new ArrayList<>(selected);
            for (Site site : catalog.sites) {
                if (entries.size() >= 1024) break;
                entries.add(site);
            }
            sites = entries;
            if (!selected.isEmpty() && ModList.get().isLoaded("squaremap"))
                coverage = SquaremapData.plot(chosen, selected.getFirst().pos(), request, horizontal);
        }
        dimensions.sort(String::compareTo);
        PacketDistributor.sendToPlayer(player, new TabletMapPayloads.View(request.menuId(),
                request.dimension(), request.x(), request.z(), horizontal, request.span(),
                request.transmitters(), request.coverage(), terrain, coverage, sites, dimensions.stream().limit(256).toList()));
    }

    private static Catalog catalog(ServerLevel level) {
        long revision = SignalNetwork.revision(level);
        Catalog previous = CATALOGS.get(level);
        if (previous != null && previous.revision == revision) return previous;
        var sites = new ArrayList<Site>();
        var members = new HashMap<Long, List<Site>>();
        var remaining = new HashSet<>(SignalNetwork.getTransmitters(level));
        var order = remaining.stream().sorted().toList();
        Comparator<Site> strongest = Comparator.comparingInt(Site::power);
        for (BlockPos pos : order) {
            if (!remaining.contains(pos)) continue;
            var group = new ArrayList<Site>();
            for (BlockPos member : TransmitterSites.members(level, pos)) {
                if (!remaining.remove(member) || !level.hasChunkAt(member)) continue;
                Site entry = transmitter(level, member);
                if (entry != null) group.add(entry);
            }
            if (group.isEmpty()) continue;
            group.sort(strongest.reversed());
            Site first = group.getFirst();
            String name = TransmitterSites.name(level, BlockPos.of(first.pos()));
            if (name.isBlank()) name = first.label().isBlank() ? "Unnamed transmitter site" : first.label();
            sites.add(new Site(first.pos(), name, first.power(), first.frequency(), "Site"));
            for (Site entry : group) {
                var selected = new ArrayList<Site>();
                selected.add(entry);
                group.stream().filter(other -> other != entry).limit(30).forEach(selected::add);
                members.put(entry.pos(), List.copyOf(selected));
            }
        }
        sites.sort(Comparator.comparing(Site::label, String.CASE_INSENSITIVE_ORDER).thenComparingLong(Site::pos));
        Catalog updated = new Catalog(revision, List.copyOf(sites), Map.copyOf(members));
        CATALOGS.put(level, updated);
        return updated;
    }

    private static Site transmitter(ServerLevel level, BlockPos pos) {
        return switch (level.getBlockEntity(pos)) {
            case TransmitterBlockEntity fm -> new Site(pos.asLong(), fm.getRdsLongPs().isBlank()
                    ? fm.getRdsPs() : fm.getRdsLongPs(), fm.getPowerW(), fm.getFrequencyKhz(), "FM");
            case DabTransmitterBlockEntity dab -> {
                var mux = dab.resolveBroadcastMux();
                yield new Site(pos.asLong(), mux == null ? "DAB transmitter" : mux.name(), dab.getPowerW(),
                        dab.getFrequencyKhz(), "DAB");
            }
            case DrmTransmitterBlockEntity drm -> new Site(pos.asLong(), drm.getServiceLabel(),
                    drm.getPowerW(), drm.getFrequencyKhz(), "DRM");
            case null, default -> null;
        };
    }

    private static final class SquaremapData {
        private static byte[] plot(ServerLevel level, long pos, TabletMapPayloads.Request p, int horizontal) {
            return SquaremapIntegration.tabletCoverage(level, pos, p.x(), p.z(), horizontal, p.span(),
                    TabletMapPayloads.COLUMNS, TabletMapPayloads.ROWS);
        }
    }
}
