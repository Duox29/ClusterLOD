package com.duox.clusterlod.render;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;

public final class RenderBoundsCache {
    public interface Holder {
        Entry clusterlodRenderBounds();

        void clusterlodSetRenderBounds(Entry entry);
    }

    public static final class Entry {
        private final BlockEntityRenderer<?> renderer;
        private final AABB bounds;
        private final double maxExtent;
        private final ChunkGeneration chunk;
        private final long generation;
        private final long epoch;

        private Entry(
                BlockEntityRenderer<?> renderer,
                AABB bounds,
                double maxExtent,
                ChunkGeneration chunk,
                long generation,
                long epoch
        ) {
            this.renderer = renderer;
            this.bounds = bounds;
            this.maxExtent = maxExtent;
            this.chunk = chunk;
            this.generation = generation;
            this.epoch = epoch;
        }

        public AABB bounds() {
            return this.bounds;
        }

        public double maxExtent() {
            return this.maxExtent;
        }
    }

    private static final class ChunkGeneration {
        private long value;
    }

    private static final int MAX_CHUNK_ENTRIES = 65536;
    private static final Long2ObjectOpenHashMap<ChunkGeneration> CHUNKS = new Long2ObjectOpenHashMap<>();
    private static long epoch = 1L;
    private static long invalidationVersion = 1L;

    private RenderBoundsCache() {
    }

    public static Entry get(BlockEntity blockEntity, BlockEntityRenderer<?> renderer) {
        if (!(blockEntity instanceof Holder holder)) {
            return null;
        }
        Entry entry = holder.clusterlodRenderBounds();
        if (entry == null || entry.renderer != renderer || entry.epoch != epoch) {
            return null;
        }
        if (entry.chunk.value != entry.generation) {
            return null;
        }
        return entry;
    }

    public static long epoch() {
        return epoch;
    }

    public static long invalidationVersion() {
        return invalidationVersion;
    }

    public static long chunkVersion(int chunkX, int chunkZ) {
        ChunkGeneration chunk = CHUNKS.get(ChunkPos.asLong(chunkX, chunkZ));
        return chunk != null ? chunk.value : 0L;
    }

    public static void put(BlockEntity blockEntity, BlockEntityRenderer<?> renderer, AABB bounds) {
        if (!(blockEntity instanceof Holder holder)) {
            return;
        }
        BlockPos pos = blockEntity.getBlockPos();
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        ChunkGeneration chunk = chunkFor(chunkKey);
        holder.clusterlodSetRenderBounds(new Entry(
                renderer,
                bounds,
                computeMaxExtent(pos, bounds),
                chunk,
                chunk.value,
                epoch
        ));
    }

    public static double computeMaxExtent(BlockPos pos, AABB bounds) {
        if (bounds == null || bounds.isInfinite()) {
            return Double.POSITIVE_INFINITY;
        }
        double centerX = pos.getX() + 0.5D;
        double centerY = pos.getY() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        double dx = Math.max(Math.abs(bounds.minX - centerX), Math.abs(bounds.maxX - centerX));
        double dy = Math.max(Math.abs(bounds.minY - centerY), Math.abs(bounds.maxY - centerY));
        double dz = Math.max(Math.abs(bounds.minZ - centerZ), Math.abs(bounds.maxZ - centerZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static void invalidate(BlockEntity blockEntity) {
        if (blockEntity == null) {
            return;
        }
        if (blockEntity instanceof Holder holder) {
            holder.clusterlodSetRenderBounds(null);
        }
        BlockPos pos = blockEntity.getBlockPos();
        if (pos != null) {
            bumpChunk(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        }
        invalidationVersion++;
    }

    public static void invalidateAround(BlockPos pos) {
        invalidationVersion++;
        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        bumpChunk(ChunkPos.asLong(chunkX, chunkZ));

        int localX = pos.getX() & 15;
        int localZ = pos.getZ() & 15;
        boolean west = localX == 0;
        boolean east = localX == 15;
        boolean north = localZ == 0;
        boolean south = localZ == 15;
        if (west) {
            bumpChunk(ChunkPos.asLong(chunkX - 1, chunkZ));
        } else if (east) {
            bumpChunk(ChunkPos.asLong(chunkX + 1, chunkZ));
        }
        if (north) {
            bumpChunk(ChunkPos.asLong(chunkX, chunkZ - 1));
        } else if (south) {
            bumpChunk(ChunkPos.asLong(chunkX, chunkZ + 1));
        }
        if (west && north) {
            bumpChunk(ChunkPos.asLong(chunkX - 1, chunkZ - 1));
        } else if (west && south) {
            bumpChunk(ChunkPos.asLong(chunkX - 1, chunkZ + 1));
        } else if (east && north) {
            bumpChunk(ChunkPos.asLong(chunkX + 1, chunkZ - 1));
        } else if (east && south) {
            bumpChunk(ChunkPos.asLong(chunkX + 1, chunkZ + 1));
        }
    }

    public static void invalidateChunk(int chunkX, int chunkZ) {
        invalidationVersion++;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                bumpChunk(ChunkPos.asLong(chunkX + dx, chunkZ + dz));
            }
        }
    }

    public static void clear() {
        CHUNKS.clear();
        epoch++;
        invalidationVersion++;
    }

    private static ChunkGeneration chunkFor(long chunkKey) {
        ChunkGeneration chunk = CHUNKS.get(chunkKey);
        if (chunk != null) {
            return chunk;
        }
        if (CHUNKS.size() >= MAX_CHUNK_ENTRIES) {
            CHUNKS.clear();
            epoch++;
            invalidationVersion++;
        }
        chunk = new ChunkGeneration();
        CHUNKS.put(chunkKey, chunk);
        return chunk;
    }

    private static void bumpChunk(long chunkKey) {
        ChunkGeneration chunk = CHUNKS.get(chunkKey);
        if (chunk != null) {
            chunk.value++;
        }
    }
}
