package com.duox.clusterlod.light;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.compat.ModCompat;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.core.PackedLightCache;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

public final class LightCache {
    private static final class LookupContext {
        BlockAndTintGetter level;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    }

    private static final PackedLightCache.Sampler<LookupContext> SAMPLER = new PackedLightCache.Sampler<>() {
        @Override
        public int compute(LookupContext context, long packedPos) {
            BlockState state = context.level.getBlockState(context.pos);
            if (state.emissiveRendering(context.level, context.pos)) {
                return 15728880;
            }
            int sky = context.level.getBrightness(LightLayer.SKY, context.pos);
            int block = context.level.getBrightness(LightLayer.BLOCK, context.pos);
            int emission = state.getLightEmission(context.level, context.pos);
            if (block < emission) {
                block = emission;
            }
            return sky << 20 | block << 4;
        }
    };

    private static final ThreadLocal<LookupContext> LOOKUP = ThreadLocal.withInitial(LookupContext::new);
    private static PackedLightCache<LookupContext> cache = new PackedLightCache<>(16384);
    private static int configuredCapacity = 16384;

    private LightCache() {
    }

    public static void configure(int capacity) {
        if (capacity != configuredCapacity) {
            configuredCapacity = capacity;
            cache = new PackedLightCache<>(capacity);
        }
    }

    public static void setClock(long tick) {
        cache.setClock(tick, ConfigManager.lightCacheTtl());
    }

    public static int getPackedLight(BlockAndTintGetter level, BlockPos pos) {
        if (!ConfigManager.isLightCacheEffective()) {
            if (ModCompat.isRenderPulsePresent()) {
                return LevelRenderer.getLightColor(level, pos);
            }
            return computeVanilla(level, pos);
        }
        LookupContext context = LOOKUP.get();
        context.level = level;
        context.pos.set(pos);
        int encoded = cache.getEncoded(pos.asLong(), context, SAMPLER);
        Atlas.recordLightLookup((encoded & 0x80000000) != 0);
        return encoded & 0x7FFFFFFF;
    }

    public static boolean yieldsToRenderPulse() {
        return ModCompat.isRenderPulsePresent();
    }

    public static void onBlockChanged(BlockPos pos) {
        if (!ConfigManager.isLightCacheEffective()) {
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    cache.invalidate(BlockPos.asLong(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz));
                }
            }
        }
    }

    public static void onLightUpdate() {
        if (!ConfigManager.isLightCacheEffective()) {
            return;
        }
        cache.clear();
    }

    public static void onDimensionChanged() {
        if (!ConfigManager.isLightCacheEffective()) {
            return;
        }
        cache.clear();
    }

    public static void resetStats() {
        cache.resetStats();
    }

    public static long hits() {
        return cache.hits();
    }

    public static long misses() {
        return cache.misses();
    }

    public static long invalidations() {
        return cache.invalidations();
    }

    public static int size() {
        return cache.size();
    }

    public static int capacity() {
        return cache.capacity();
    }

    private static int computeVanilla(BlockAndTintGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.emissiveRendering(level, pos)) {
            return 15728880;
        }
        int sky = level.getBrightness(LightLayer.SKY, pos);
        int block = level.getBrightness(LightLayer.BLOCK, pos);
        int emission = state.getLightEmission(level, pos);
        if (block < emission) {
            block = emission;
        }
        return sky << 20 | block << 4;
    }
}
