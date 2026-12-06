package com.radiomod.item;
import com.radiomod.blockentity.TransmitterBlockEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
public final class FmPlusUpgradeItem extends Item {
    private final boolean opus;
    public FmPlusUpgradeItem(Properties properties, boolean opus) { super(properties); this.opus=opus; }
    @Override public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof TransmitterBlockEntity tx)) return InteractionResult.PASS;
        if (!context.getLevel().isClientSide()) {
            if (tx.fmPlus.enabled && tx.fmPlus.opus == opus) {
                if (context.getPlayer() != null) context.getPlayer().displayClientMessage(
                        net.minecraft.network.chat.Component.literal("This transmitter already has this upgrade."), true);
                return InteractionResult.SUCCESS;
            }
            tx.upgradeFmPlus(opus);
            if (context.getPlayer() != null) context.getPlayer().displayClientMessage(
                    net.minecraft.network.chat.Component.literal((opus ? "eFM+" : "FM+")
                            + " upgrade installed. Open the transmitter and select FM+ / eFM+."), true);
            if(context.getPlayer()!=null&&!context.getPlayer().isCreative()) context.getItemInHand().shrink(1);
        }
        return InteractionResult.SUCCESS;
    }
}
