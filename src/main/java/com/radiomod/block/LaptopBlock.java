package com.radiomod.block;

import com.mojang.serialization.MapCodec;
import com.radiomod.Radio;
import com.radiomod.blockentity.WebserverBlockEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class LaptopBlock extends WebserverBlock {
    private static final MapCodec<LaptopBlock> CODEC = simpleCodec(LaptopBlock::new);
    private static final VoxelShape BASE = box(1, 0, 3, 15, 2, 14);
    private static final VoxelShape[] SHAPES = {
            Shapes.or(BASE, box(1, 2, 12, 15, 11, 14)),
            Shapes.or(box(2, 0, 1, 13, 2, 15), box(2, 2, 1, 4, 11, 15)),
            Shapes.or(box(1, 0, 2, 15, 2, 13), box(1, 2, 2, 15, 11, 4)),
            Shapes.or(box(3, 0, 1, 14, 2, 15), box(12, 2, 1, 14, 11, 15))
    };

    public LaptopBlock(Properties properties) { super(properties.pushReaction(PushReaction.BLOCK)); }

    @Override protected MapCodec<? extends WebserverBlock> codec() { return CODEC; }
    @Override protected Component menuTitle() { return Component.translatable("container.radio.laptop"); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case EAST -> SHAPES[1];
            case SOUTH -> SHAPES[2];
            case WEST -> SHAPES[3];
            default -> SHAPES[0];
        };
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        var drops = super.getDrops(state, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof WebserverBlockEntity laptop)
            drops.forEach(stack -> copySettings(stack, laptop));
        return drops;
    }

    @Override public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.isCreative() && !player.isSpectator()
                && level.getBlockEntity(pos) instanceof WebserverBlockEntity laptop) {
            ItemStack stack = new ItemStack(Radio.LAPTOP_ITEM.get());
            copySettings(stack, laptop);
            popResource(level, pos, stack);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    private static void copySettings(ItemStack stack, WebserverBlockEntity laptop) {
        if (!stack.is(Radio.LAPTOP_ITEM.get()) || laptop.getLevel() == null) return;
        var tag = laptop.saveWithoutMetadata(laptop.getLevel().registryAccess());
        // A physical antenna link belongs to the old position.
        tag.remove("AntennaPos");
        tag.remove("AntennaPosOffset");
        tag.remove("AntennaPosFull");
        BlockItem.setBlockEntityData(stack, laptop.getType(), tag);
    }
}
