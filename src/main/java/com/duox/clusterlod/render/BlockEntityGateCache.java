package com.duox.clusterlod.render;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class BlockEntityGateCache {
    public interface Holder {
        Entry clusterlodGateEntry();

        void clusterlodSetGateEntry(Entry entry);
    }

    public static final class Entry {
        private final BlockEntityRenderer<?> renderer;
        private final TypePolicy policy;
        private final long epoch;

        private Entry(BlockEntityRenderer<?> renderer, TypePolicy policy, long epoch) {
            this.renderer = renderer;
            this.policy = policy;
            this.epoch = epoch;
        }

        public BlockEntityRenderer<?> renderer() {
            return this.renderer;
        }

        public TypePolicy policy() {
            return this.policy;
        }
    }

    private static long epoch = 1L;

    private BlockEntityGateCache() {
    }

    public static Entry get(BlockEntity blockEntity) {
        if (!(blockEntity instanceof Holder holder)) {
            return null;
        }
        Entry entry = holder.clusterlodGateEntry();
        if (entry == null || entry.epoch != epoch) {
            return null;
        }
        return entry;
    }

    public static Entry put(
            BlockEntity blockEntity,
            BlockEntityRenderer<?> renderer,
            TypePolicy policy
    ) {
        Entry entry = new Entry(renderer, policy, epoch);
        if (blockEntity instanceof Holder holder) {
            holder.clusterlodSetGateEntry(entry);
        }
        return entry;
    }

    public static long epoch() {
        return epoch;
    }

    public static void clear() {
        epoch++;
    }
}
