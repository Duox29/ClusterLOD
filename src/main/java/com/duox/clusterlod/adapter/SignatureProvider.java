package com.duox.clusterlod.adapter;

import net.minecraft.world.level.block.entity.BlockEntity;

@FunctionalInterface
public interface SignatureProvider {
    long signature(BlockEntity blockEntity);
}
