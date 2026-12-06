package com.radiomod.blockentity;

import com.radiomod.Radio;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Evoke-1 uses the same legacy DAB receiver as The Bug. */
public final class PureEvokeBlockEntity extends PureBugBlockEntity {
    public PureEvokeBlockEntity(BlockPos pos, BlockState state) {
        super(Radio.PURE_EVOKE_BLOCK_ENTITY.get(), pos, state);
    }
}
