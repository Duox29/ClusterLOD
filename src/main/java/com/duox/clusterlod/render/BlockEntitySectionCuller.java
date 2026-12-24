package com.duox.clusterlod.render;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.atlas.RendererStats;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.runtime.FrameContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class BlockEntitySectionCuller {
    public interface Holder {
        SectionSummary clusterlodSectionSummary(boolean global);

        void clusterlodSetSectionSummary(boolean global, SectionSummary summary);
    }

    public static final class SectionSummary {
        private final int chunkX;
        private final int chunkZ;
        private BlockEntity[] entities;
        private long gateEpoch;
        private long boundsEpoch;
        private long seenInvalidationVersion;
        private long chunkVersion;
        private boolean cullable;
        private boolean alwaysSkip;
        private double skipThresholdSquared;
        private RendererStats[] statsGroups;
        private int[] statsCounts;
        private int statsCount;

        private SectionSummary(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        private boolean isValid(BlockEntity[] currentEntities) {
            if (this.entities != currentEntities
                    || this.gateEpoch != BlockEntityGateCache.epoch()
                    || this.boundsEpoch != RenderBoundsCache.epoch()) {
                return false;
            }
            long currentInvalidation = RenderBoundsCache.invalidationVersion();
            if (this.seenInvalidationVersion != currentInvalidation) {
                if (this.chunkVersion != RenderBoundsCache.chunkVersion(this.chunkX, this.chunkZ)) {
                    return false;
                }
                this.seenInvalidationVersion = currentInvalidation;
            }
            return true;
        }

        private void rebuild(BlockEntity[] currentEntities) {
            this.entities = currentEntities;
            this.gateEpoch = BlockEntityGateCache.epoch();
            this.boundsEpoch = RenderBoundsCache.epoch();
            this.seenInvalidationVersion = RenderBoundsCache.invalidationVersion();
            this.chunkVersion = RenderBoundsCache.chunkVersion(this.chunkX, this.chunkZ);
            this.cullable = false;
            this.alwaysSkip = false;
            this.skipThresholdSquared = 0.0D;
            this.statsGroups = null;
            this.statsCounts = null;
            this.statsCount = 0;

            Minecraft minecraft = Minecraft.getInstance();
            BlockEntityRenderDispatcher dispatcher = minecraft != null
                    ? minecraft.getBlockEntityRenderDispatcher()
                    : null;
            if (dispatcher == null) {
                return;
            }

            RendererStats[] groups = new RendererStats[4];
            int[] counts = new int[4];
            int groupCount = 0;
            double maxSkipLimit = -1.0D;
            boolean anyNonForceSkip = false;

            for (BlockEntity blockEntity : currentEntities) {
                if (blockEntity == null) {
                    return;
                }
                BlockEntityGateCache.Entry entry = BlockEntityGate.resolve(blockEntity, dispatcher);
                if (entry == null) {
                    return;
                }
                BlockEntityRenderer<?> renderer = entry.renderer();
                TypePolicy policy = entry.policy();
                if (renderer == null || policy == null || !policy.gated()) {
                    return;
                }
                RendererStats stats = policy.stats();
                if (stats == null) {
                    return;
                }

                int groupIndex = -1;
                for (int i = 0; i < groupCount; i++) {
                    if (groups[i] == stats) {
                        groupIndex = i;
                        break;
                    }
                }
                if (groupIndex < 0) {
                    if (groupCount == groups.length) {
                        RendererStats[] grownGroups = new RendererStats[groupCount * 2];
                        int[] grownCounts = new int[groupCount * 2];
                        System.arraycopy(groups, 0, grownGroups, 0, groupCount);
                        System.arraycopy(counts, 0, grownCounts, 0, groupCount);
                        groups = grownGroups;
                        counts = grownCounts;
                    }
                    groupIndex = groupCount++;
                    groups[groupIndex] = stats;
                }
                counts[groupIndex]++;

                if (policy.forceSkip()) {
                    continue;
                }
                if (policy.offScreenProtected()) {
                    return;
                }
                anyNonForceSkip = true;

                double maxExtent = BlockEntityGate.maxSkipExtent(blockEntity, renderer, policy);
                if (maxExtent < 0.0D) {
                    maxSkipLimit = Math.max(maxSkipLimit, policy.fullDistance());
                    continue;
                }
                if (!Double.isFinite(maxExtent)) {
                    return;
                }
                maxSkipLimit = Math.max(maxSkipLimit, policy.skipDistance() + maxExtent);
            }

            this.gateEpoch = BlockEntityGateCache.epoch();
            this.boundsEpoch = RenderBoundsCache.epoch();
            this.seenInvalidationVersion = RenderBoundsCache.invalidationVersion();
            this.chunkVersion = RenderBoundsCache.chunkVersion(this.chunkX, this.chunkZ);
            this.cullable = true;
            this.alwaysSkip = !anyNonForceSkip;
            this.statsGroups = groups;
            this.statsCounts = counts;
            this.statsCount = groupCount;
            if (!this.alwaysSkip) {
                double threshold = maxSkipLimit + 8.0D * Math.sqrt(3.0D);
                this.skipThresholdSquared = threshold * threshold;
            }
        }

        private void recordSkipped(double sectionDistanceSquared) {
            int bucket = GatePolicy.distanceBucketSquared(sectionDistanceSquared);
            for (int i = 0; i < this.statsCount; i++) {
                Atlas.onSectionSkipped(this.statsGroups[i], this.statsCounts[i], bucket);
            }
        }
    }

    private static int renderPassDepth;

    private BlockEntitySectionCuller() {
    }

    public static void beginRenderPass() {
        renderPassDepth++;
    }

    public static void endRenderPass() {
        if (renderPassDepth > 0) {
            renderPassDepth--;
        }
    }

    public static boolean isRenderPassActive() {
        return renderPassDepth > 0;
    }

    public static BlockEntity[] filter(
            Holder holder,
            BlockEntity[] entities,
            int centerX,
            int centerY,
            int centerZ,
            boolean global
    ) {
        if (entities == null || entities.length == 0
                || !ConfigManager.isGateEnabled()
                || !FrameContext.hasCamera()
                || Atlas.isRenderingBlockEntity()) {
            return entities;
        }

        int chunkX = centerX >> 4;
        int chunkZ = centerZ >> 4;
        SectionSummary summary = holder.clusterlodSectionSummary(global);
        if (summary == null || summary.chunkX != chunkX || summary.chunkZ != chunkZ) {
            summary = new SectionSummary(chunkX, chunkZ);
            summary.rebuild(entities);
            holder.clusterlodSetSectionSummary(global, summary);
        } else if (!summary.isValid(entities)) {
            summary.rebuild(entities);
        }

        if (!summary.cullable) {
            return entities;
        }

        double dx = FrameContext.cameraX() - centerX;
        double dy = FrameContext.cameraY() - centerY;
        double dz = FrameContext.cameraZ() - centerZ;
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        if (summary.alwaysSkip || distanceSquared > summary.skipThresholdSquared) {
            summary.recordSkipped(distanceSquared);
            return null;
        }
        return entities;
    }
}
