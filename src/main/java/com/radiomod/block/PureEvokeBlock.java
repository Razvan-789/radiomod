package com.radiomod.block;

import com.mojang.serialization.MapCodec;
import com.radiomod.Radio;
import com.radiomod.blockentity.PureEvokeBlockEntity;
import com.radiomod.menu.Dx3Menu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PureEvokeBlock extends Dx3ReceiverBlock {
    private static final MapCodec<PureEvokeBlock> CODEC = simpleCodec(PureEvokeBlock::new);
    private static final VoxelShape NORTH_SOUTH = box(0, 0, 3, 16, 12, 13);
    private static final VoxelShape EAST_WEST = box(3, 0, 0, 13, 12, 16);

    public PureEvokeBlock(Properties properties) { super(properties); }

    @Override protected MapCodec<? extends Dx3ReceiverBlock> codec() { return CODEC; }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == net.minecraft.core.Direction.Axis.X ? EAST_WEST : NORTH_SOUTH;
    }

    @Override public PureEvokeBlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PureEvokeBlockEntity(pos, state);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof PureEvokeBlockEntity receiver)) return InteractionResult.PASS;
        player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                new Dx3Menu(id, inventory, owner, receiver, true, Radio.PURE_EVOKE_MENU.get()),
                Component.translatable("container.radio.pure_evoke")), buffer -> buffer.writeBlockPos(pos));
        return InteractionResult.CONSUME;
    }
}
