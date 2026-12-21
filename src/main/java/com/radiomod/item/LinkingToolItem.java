package com.radiomod.item;

import com.radiomod.blockentity.AntennaBlockEntity;
import com.radiomod.blockentity.DabTransmitterBlockEntity;
import com.radiomod.blockentity.DabServerBlockEntity;
import com.radiomod.blockentity.TransmitterBlockEntity;
import com.radiomod.blockentity.Dx3ReceiverBlockEntity;
import com.radiomod.blockentity.DrmTransmitterBlockEntity;
import com.radiomod.blockentity.DrmRadioBlockEntity;
import com.radiomod.blockentity.LoopAntennaBlockEntity;
import com.radiomod.blockentity.YagiAntennaBlockEntity;
import com.radiomod.blockentity.WebserverBlockEntity;
import com.radiomod.blockentity.AdsbReceiverBlockEntity;
import com.radiomod.blockentity.AdsbServerBlockEntity;
import com.radiomod.blockentity.VorTransmitterBlockEntity;
import com.radiomod.blockentity.RadioDisplayBlockEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.entity.BlockEntity;

public class LinkingToolItem extends Item {
    private static final Map<UUID, BlockPos> SELECTED_ANTENNA_POSITIONS = new HashMap<>();
    private static final Map<UUID, GlobalPos> SELECTED_DAB_SERVERS = new HashMap<>();
    private static final Map<UUID, GlobalPos> SELECTED_ADSB_RECEIVERS = new HashMap<>();
    private static final Map<UUID, GlobalPos> SELECTED_RADIOS = new HashMap<>();

    public LinkingToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            return InteractionResult.SUCCESS;
        }

        BlockEntity blockEntity = context.getLevel().getBlockEntity(context.getClickedPos());
        if (blockEntity instanceof RadioDisplayBlockEntity display) {
            GlobalPos selected = SELECTED_RADIOS.get(player.getUUID());
            if (selected == null || !selected.dimension().equals(context.getLevel().dimension())
                    || !(context.getLevel().getBlockEntity(selected.pos()) instanceof Dx3ReceiverBlockEntity
                    || context.getLevel().getBlockEntity(selected.pos()) instanceof DrmRadioBlockEntity)) {
                player.displayClientMessage(Component.literal("Select a placeable radio first, then click this display")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            display.link(selected.pos());
            player.displayClientMessage(Component.literal("Display linked to radio at "
                    + selected.pos().toShortString()).withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }
        if (blockEntity instanceof DabServerBlockEntity server) {
            if (server.getEnsembleCount() == 0) {
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.no_mux")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            SELECTED_DAB_SERVERS.put(player.getUUID(), GlobalPos.of(context.getLevel().dimension(),
                    context.getClickedPos().immutable()));
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            SELECTED_ADSB_RECEIVERS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("message.radio.linking_tool.server_selected",
                    context.getClickedPos().toShortString()).withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.CONSUME;
        }
        if (blockEntity instanceof AntennaBlockEntity) {
            SELECTED_ANTENNA_POSITIONS.put(player.getUUID(), context.getClickedPos().immutable());
            SELECTED_DAB_SERVERS.remove(player.getUUID());
            SELECTED_ADSB_RECEIVERS.remove(player.getUUID());
            player.displayClientMessage(
                    Component.translatable("message.radio.linking_tool.antenna_selected", context.getClickedPos().toShortString())
                            .withStyle(ChatFormatting.YELLOW),
                    true
            );
            return InteractionResult.CONSUME;
        }

        BlockPos satLink = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
        BlockEntity selectedAntenna = satLink != null && (context.getLevel().hasChunkAt(satLink)
                || com.radiomod.signal.MovingRadioPositions.isOnContraption(context.getLevel(), satLink))
                ? context.getLevel().getBlockEntity(satLink) : null;
        if (blockEntity instanceof com.radiomod.blockentity.SatelliteTransmitterBlockEntity satellite) {
            if (!(selectedAntenna instanceof AntennaBlockEntity antenna)
                    || !antenna.getBlockState().is(com.radiomod.Radio.SATELLITE_ANTENNA_BLOCK.get())) {
                player.displayClientMessage(Component.literal("Select a Satellite Antenna first."), true);
                return InteractionResult.CONSUME;
            }
            if (satellite.antenna() != null && context.getLevel().hasChunkAt(satellite.antenna())
                    && context.getLevel().getBlockEntity(satellite.antenna()) instanceof AntennaBlockEntity old
                    && satellite.getBlockPos().equals(old.getLinkedTransmitterPos())) old.setLinkedTransmitterPos(null);
            if (antenna.getLinkedTransmitterPos() != null)
                clearAntennaFromAnyTransmitter(context, antenna.getLinkedTransmitterPos());
            satellite.setAntenna(satLink);
            antenna.setLinkedTransmitterPos(satellite.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.literal("Satellite antenna linked."), true);
            return InteractionResult.CONSUME;
        }
        if (selectedAntenna instanceof AntennaBlockEntity antenna
                && (antenna.getBlockState().is(com.radiomod.Radio.SATELLITE_ANTENNA_BLOCK.get())
                || antenna.getBlockState().is(com.radiomod.Radio.SATELLITE_DISH_BLOCK.get())
                && !(blockEntity instanceof WebserverBlockEntity webserver && webserver.laptop()))) {
            player.displayClientMessage(Component.literal("Link the Satellite Antenna to a satellite transmitter or the dish to a laptop."), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof Dx3ReceiverBlockEntity receiver) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null) {
                SELECTED_RADIOS.put(player.getUUID(), GlobalPos.of(context.getLevel().dimension(), receiver.getBlockPos()));
                player.displayClientMessage(Component.literal("Radio selected; click a display to link it")
                        .withStyle(ChatFormatting.YELLOW), true);
                return InteractionResult.CONSUME;
            }
            if (!(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)) {
                SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.antenna_missing")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (antenna instanceof LoopAntennaBlockEntity) {
                player.displayClientMessage(Component.literal("Loop antennas are for DRM radios only").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            BlockPos oldAntennaPos = receiver.getAntennaPos();
            if (oldAntennaPos != null && context.getLevel().getBlockEntity(oldAntennaPos) instanceof AntennaBlockEntity oldAntenna)
                oldAntenna.setLinkedTransmitterPos(null);
            BlockPos oldEndpoint = antenna.getLinkedTransmitterPos();
            if (oldEndpoint != null) clearAntennaFromAnyTransmitter(context, oldEndpoint);
            receiver.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(receiver.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("message.radio.linking_tool.linked",
                    antennaPos.toShortString(), receiver.getBlockPos().toShortString())
                    .withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof AdsbReceiverBlockEntity receiver) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null) {
                SELECTED_ADSB_RECEIVERS.put(player.getUUID(), GlobalPos.of(context.getLevel().dimension(),
                        receiver.getBlockPos().immutable()));
                SELECTED_DAB_SERVERS.remove(player.getUUID());
                player.displayClientMessage(Component.literal("ADS-B receiver selected at "
                        + receiver.getBlockPos().toShortString() + "; click an ADS-B server")
                        .withStyle(ChatFormatting.YELLOW), true);
                return InteractionResult.CONSUME;
            }
            if (!(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)) {
                SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
                player.displayClientMessage(Component.literal("Selected antenna is missing").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (receiver.getAntennaPos() != null
                    && context.getLevel().getBlockEntity(receiver.getAntennaPos()) instanceof AntennaBlockEntity old)
                old.setLinkedTransmitterPos(null);
            if (antenna.getLinkedTransmitterPos() != null)
                clearAntennaFromAnyTransmitter(context, antenna.getLinkedTransmitterPos());
            receiver.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(receiver.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("message.radio.linking_tool.linked",
                    antennaPos.toShortString(), receiver.getBlockPos().toShortString())
                    .withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof AdsbServerBlockEntity server) {
            GlobalPos selected = SELECTED_ADSB_RECEIVERS.get(player.getUUID());
            if (selected == null || !selected.dimension().equals(context.getLevel().dimension())
                    || !(context.getLevel().getBlockEntity(selected.pos()) instanceof AdsbReceiverBlockEntity)) {
                player.displayClientMessage(Component.literal("Select a loaded ADS-B receiver in this dimension first")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            server.setReceiverPos(selected.pos());
            SELECTED_ADSB_RECEIVERS.remove(player.getUUID());
            player.displayClientMessage(Component.literal("ADS-B server linked to receiver at "
                    + selected.pos().toShortString()).withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof VorTransmitterBlockEntity vor) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null || !(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)
                    || antenna instanceof LoopAntennaBlockEntity
                    || antenna instanceof com.radiomod.blockentity.DirectionalAntennaBlockEntity
                    || antenna instanceof YagiAntennaBlockEntity) {
                player.displayClientMessage(Component.literal("Select a regular antenna first")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (vor.antennaPos() != null
                    && context.getLevel().getBlockEntity(vor.antennaPos()) instanceof AntennaBlockEntity old)
                old.setLinkedTransmitterPos(null);
            if (antenna.getLinkedTransmitterPos() != null)
                clearAntennaFromAnyTransmitter(context, antenna.getLinkedTransmitterPos());
            vor.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(vor.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.literal("VOR linked to antenna at " + antennaPos.toShortString())
                    .withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof WebserverBlockEntity webserver) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null || !(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)
                    || antenna instanceof LoopAntennaBlockEntity) {
                player.displayClientMessage(Component.literal("Select a regular, directional, or Yagi antenna first")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (webserver.antennaPos() != null
                    && context.getLevel().getBlockEntity(webserver.antennaPos()) instanceof AntennaBlockEntity old)
                old.setLinkedTransmitterPos(null);
            if (antenna.getLinkedTransmitterPos() != null)
                clearAntennaFromAnyTransmitter(context, antenna.getLinkedTransmitterPos());
            webserver.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(webserver.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("message.radio.linking_tool.linked",
                    antennaPos.toShortString(), webserver.getBlockPos().toShortString())
                    .withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof TransmitterBlockEntity transmitter) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null) {
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.select_antenna_first").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }

            if (!(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)) {
                SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.antenna_missing").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (antenna instanceof LoopAntennaBlockEntity || antenna instanceof YagiAntennaBlockEntity) {
                player.displayClientMessage(Component.literal("This antenna is receive only").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }

            BlockPos oldAntennaPos = transmitter.getAntennaPos();
            if (oldAntennaPos != null && context.getLevel().getBlockEntity(oldAntennaPos) instanceof AntennaBlockEntity oldAntenna) {
                oldAntenna.setLinkedTransmitterPos(null);
            }

            BlockPos oldTransmitterPos = antenna.getLinkedTransmitterPos();
            if (oldTransmitterPos != null) {
                clearAntennaFromAnyTransmitter(context, oldTransmitterPos);
            }

            transmitter.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(transmitter.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());

            player.displayClientMessage(
                    Component.translatable("message.radio.linking_tool.linked",
                                    antennaPos.toShortString(), transmitter.getBlockPos().toShortString())
                            .withStyle(ChatFormatting.GREEN),
                    true
            );
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof DabTransmitterBlockEntity transmitter) {
            GlobalPos selectedServer = SELECTED_DAB_SERVERS.get(player.getUUID());
            if (selectedServer != null) {
                if (!selectedServer.dimension().equals(context.getLevel().dimension())
                        || !(context.getLevel().getBlockEntity(selectedServer.pos()) instanceof DabServerBlockEntity server)
                        || server.getEnsembleCount() == 0) {
                    SELECTED_DAB_SERVERS.remove(player.getUUID());
                    player.displayClientMessage(Component.translatable("message.radio.linking_tool.server_missing")
                            .withStyle(ChatFormatting.RED), true);
                    return InteractionResult.CONSUME;
                }
                transmitter.linkToServer(selectedServer.pos());
                SELECTED_DAB_SERVERS.remove(player.getUUID());
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.mux_linked",
                        transmitter.getLinkedMuxName()).withStyle(ChatFormatting.GREEN), true);
                return InteractionResult.CONSUME;
            }
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null) {
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.select_antenna_first").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }

            if (!(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)) {
                SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
                player.displayClientMessage(Component.translatable("message.radio.linking_tool.antenna_missing").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (antenna instanceof LoopAntennaBlockEntity || antenna instanceof YagiAntennaBlockEntity) {
                player.displayClientMessage(Component.literal("This antenna is receive only").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }

            BlockPos oldAntennaPos = transmitter.getAntennaPos();
            if (oldAntennaPos != null && context.getLevel().getBlockEntity(oldAntennaPos) instanceof AntennaBlockEntity oldAntenna) {
                oldAntenna.setLinkedTransmitterPos(null);
            }

            BlockPos oldTransmitterPos = antenna.getLinkedTransmitterPos();
            if (oldTransmitterPos != null) {
                clearAntennaFromAnyTransmitter(context, oldTransmitterPos);
            }

            transmitter.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(transmitter.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());

            player.displayClientMessage(
                    Component.translatable("message.radio.linking_tool.linked",
                                    antennaPos.toShortString(), transmitter.getBlockPos().toShortString())
                            .withStyle(ChatFormatting.GREEN),
                    true
            );
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof DrmTransmitterBlockEntity transmitter) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null || !(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)
                    || antenna instanceof LoopAntennaBlockEntity || antenna instanceof YagiAntennaBlockEntity) {
                player.displayClientMessage(Component.literal("Select a normal or directional antenna first")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (transmitter.getAntennaPos() != null
                    && context.getLevel().getBlockEntity(transmitter.getAntennaPos()) instanceof AntennaBlockEntity old)
                old.setLinkedTransmitterPos(null);
            if (antenna.getLinkedTransmitterPos() != null)
                clearAntennaFromAnyTransmitter(context, antenna.getLinkedTransmitterPos());
            transmitter.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(transmitter.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("message.radio.linking_tool.linked",
                    antennaPos.toShortString(), transmitter.getBlockPos().toShortString()).withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        if (blockEntity instanceof DrmRadioBlockEntity receiver) {
            BlockPos antennaPos = SELECTED_ANTENNA_POSITIONS.get(player.getUUID());
            if (antennaPos == null) {
                SELECTED_RADIOS.put(player.getUUID(), GlobalPos.of(context.getLevel().dimension(), receiver.getBlockPos()));
                player.displayClientMessage(Component.literal("Radio selected; click a display to link it")
                        .withStyle(ChatFormatting.YELLOW), true);
                return InteractionResult.CONSUME;
            }
            if (!(context.getLevel().getBlockEntity(antennaPos) instanceof AntennaBlockEntity antenna)
                    || !(antenna instanceof LoopAntennaBlockEntity || antenna instanceof YagiAntennaBlockEntity)) {
                player.displayClientMessage(Component.literal("Select a loop or Yagi antenna first").withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (receiver.getAntennaPos() != null
                    && context.getLevel().getBlockEntity(receiver.getAntennaPos()) instanceof AntennaBlockEntity old)
                old.setLinkedTransmitterPos(null);
            if (antenna.getLinkedTransmitterPos() != null)
                clearAntennaFromAnyTransmitter(context, antenna.getLinkedTransmitterPos());
            receiver.setAntennaPos(antennaPos);
            antenna.setLinkedTransmitterPos(receiver.getBlockPos());
            SELECTED_ANTENNA_POSITIONS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("message.radio.linking_tool.linked",
                    antennaPos.toShortString(), receiver.getBlockPos().toShortString()).withStyle(ChatFormatting.GREEN), true);
            return InteractionResult.CONSUME;
        }

        return InteractionResult.PASS;
    }

    private static void clearAntennaFromAnyTransmitter(UseOnContext context, BlockPos transmitterPos) {
        BlockEntity be = context.getLevel().getBlockEntity(transmitterPos);
        if (be instanceof com.radiomod.blockentity.SatelliteTransmitterBlockEntity satellite) {
            satellite.setAntenna(null);
        } else if (be instanceof TransmitterBlockEntity fmTransmitter) {
            fmTransmitter.setAntennaPos(null);
        } else if (be instanceof DabTransmitterBlockEntity dabTransmitter) {
            dabTransmitter.setAntennaPos(null);
        } else if (be instanceof Dx3ReceiverBlockEntity receiver) {
            receiver.setAntennaPos(null);
        } else if (be instanceof DrmTransmitterBlockEntity transmitter) {
            transmitter.setAntennaPos(null);
        } else if (be instanceof DrmRadioBlockEntity receiver) {
            receiver.setAntennaPos(null);
        } else if (be instanceof WebserverBlockEntity webserver) {
            webserver.setAntennaPos(null);
        } else if (be instanceof AdsbReceiverBlockEntity receiver) {
            receiver.setAntennaPos(null);
        } else if (be instanceof VorTransmitterBlockEntity vor) {
            vor.setAntennaPos(null);
        }
    }
}
