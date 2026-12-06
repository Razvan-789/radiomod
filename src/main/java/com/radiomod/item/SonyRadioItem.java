package com.radiomod.item;

import com.radiomod.Radio;
import com.radiomod.menu.RadioMenu;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Portable FM/DAB radio sharing the standard receiver's tuning and audio state. */
public class SonyRadioItem extends RadioItem {
    private static final Map<UUID, List<Station>> SCANS = new HashMap<>();
    public record Station(int channelIndex, String mux, String sid, String label) { }
    public static boolean hasScan(Player player) { return SCANS.containsKey(player.getUUID()); }
    public static List<Station> scannedStations(Player player) { return SCANS.getOrDefault(player.getUUID(), List.of()); }
    public static void storeScan(Player player, List<Station> stations) {
        SCANS.put(player.getUUID(), List.copyOf(stations));
    }
    public static boolean hasInInventory(Player player) {
        for (ItemStack stack : player.getInventory().items)
            if (stack.getItem() instanceof SonyRadioItem) return true;
        for (ItemStack stack : player.getInventory().offhand)
            if (stack.getItem() instanceof SonyRadioItem) return true;
        return false;
    }
    private final boolean digitRadio;

    public SonyRadioItem(Properties properties) { this(properties, false); }

    public SonyRadioItem(Properties properties, boolean digitRadio) {
        super(properties);
        this.digitRadio = digitRadio;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        setDx3Selected(player, false);
        setTechnisatSelected(player, false);
        setSonySelected(player, true);
        PortableDrmRadioItem.setSelected(player, false);
        if (getMode(player) == MODE_DRM || getMode(player) == MODE_FM_PLUS) setMode(player, MODE_FM);
        if (!level.isClientSide()) player.openMenu(new SimpleMenuProvider(
                (id, inventory, owner) -> new RadioMenu(digitRadio ? Radio.DIGITRADIO_210_MENU.get() : Radio.SONY_RADIO_MENU.get(), id, inventory, owner, stack),
                Component.translatable(digitRadio ? "container.radio.digitradio_210" : "container.radio.sony")));
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
