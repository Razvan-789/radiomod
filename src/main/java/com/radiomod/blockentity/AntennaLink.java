package com.radiomod.blockentity;

import com.radiomod.signal.MovingRadioPositions;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** Preserves links when both endpoints move to a new Sable storage plot. */
final class AntennaLink {
    private AntennaLink() { }

    static void save(CompoundTag tag, String key, BlockEntity owner, @Nullable BlockPos target) {
        if (target == null) return;
        tag.putLong(key, target.asLong());
        BlockPos origin = owner.getBlockPos();
        if (MovingRadioPositions.shareContraption(owner.getLevel(), origin, target)) {
            BlockPos offset = target.subtract(origin);
            tag.putIntArray(key + "Offset", new int[]{offset.getX(), offset.getY(), offset.getZ()});
        } else if (!target.equals(BlockPos.of(target.asLong()))) {
            // Packed block positions only have 12 bits for Y, while Karman's build height is higher.
            tag.putIntArray(key + "Full", new int[]{target.getX(), target.getY(), target.getZ()});
        }
    }

    @Nullable
    static BlockPos load(CompoundTag tag, String key, BlockPos origin) {
        if (!tag.contains(key, Tag.TAG_LONG)) return null;
        int[] offset = tag.getIntArray(key + "Offset");
        if (offset.length == 3) return origin.offset(offset[0], offset[1], offset[2]);
        int[] full = tag.getIntArray(key + "Full");
        if (full.length == 3) return new BlockPos(full[0], full[1], full[2]);
        return BlockPos.of(tag.getLong(key));
    }
}
