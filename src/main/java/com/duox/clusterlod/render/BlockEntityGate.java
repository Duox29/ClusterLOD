package com.duox.clusterlod.render;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.runtime.FrameContext;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BlockEntityGate {
    private static final double DEFAULT_BOUNDS_RADIUS = 0.5D * Math.sqrt(3.0D);
    private static BlockEntity pendingEntity;
    private static BlockEntityRenderer<?> pendingRenderer;
    private static int pendingDecision = -1;

    private BlockEntityGate() {
    }

    public static BlockEntityGateCache.Entry resolve(
            BlockEntity blockEntity,
            BlockEntityRenderDispatcher dispatcher
    ) {
        BlockEntityGateCache.Entry entry = BlockEntityGateCache.get(blockEntity);
        if (entry != null) {
            return entry;
        }
        BlockEntityRenderer<?> renderer = dispatcher.getRenderer(blockEntity);
        if (renderer == null) {
            return BlockEntityGateCache.put(blockEntity, null, null);
        }
        TypePolicy policy = ConfigManager.resolvePolicy(blockEntity.getType(), renderer);
        return BlockEntityGateCache.put(blockEntity, renderer, policy);
    }

    public static int evaluate(BlockEntity blockEntity, BlockEntityRenderer<?> renderer, Camera camera) {
        TypePolicy policy = ConfigManager.resolvePolicy(blockEntity.getType(), renderer);
        if (!policy.gated()) {
            return GatePolicy.FULL;
        }
        Vec3 cameraPos = camera != null ? camera.getPosition() : null;
        return cameraPos == null
                ? evaluateNoCamera(policy)
                : evaluateInternal(blockEntity, renderer, policy, cameraPos.x, cameraPos.y, cameraPos.z);
    }

    public static int evaluate(BlockEntity blockEntity, BlockEntityRenderer<?> renderer, Vec3 cameraPos) {
        TypePolicy policy = ConfigManager.resolvePolicy(blockEntity.getType(), renderer);
        if (!policy.gated()) {
            return GatePolicy.FULL;
        }
        return cameraPos == null
                ? evaluateNoCamera(policy)
                : evaluateInternal(blockEntity, renderer, policy, cameraPos.x, cameraPos.y, cameraPos.z);
    }

    public static int evaluate(BlockEntity blockEntity, BlockEntityRenderer<?> renderer, TypePolicy policy) {
        if (!policy.gated()) {
            return GatePolicy.FULL;
        }
        return evaluateGated(blockEntity, renderer, policy);
    }

    public static int evaluateGated(BlockEntity blockEntity, BlockEntityRenderer<?> renderer, TypePolicy policy) {
        if (!FrameContext.hasCamera()) {
            return evaluateNoCamera(policy);
        }
        return evaluateInternal(
                blockEntity,
                renderer,
                policy,
                FrameContext.cameraX(),
                FrameContext.cameraY(),
                FrameContext.cameraZ()
        );
    }

    public static void rememberDecision(
            BlockEntity blockEntity,
            BlockEntityRenderer<?> renderer,
            int decision
    ) {
        pendingEntity = blockEntity;
        pendingRenderer = renderer;
        pendingDecision = decision;
    }

    public static int consumeDecision(BlockEntity blockEntity, BlockEntityRenderer<?> renderer) {
        if (pendingEntity == blockEntity && pendingRenderer == renderer) {
            int decision = pendingDecision;
            clearPendingDecision();
            return decision;
        }
        if (pendingEntity != null) {
            clearPendingDecision();
        }
        return -1;
    }

    public static double maxSkipExtent(
            BlockEntity blockEntity,
            BlockEntityRenderer<?> renderer,
            TypePolicy policy
    ) {
        if (!policy.cacheRenderBounds()) {
            return DEFAULT_BOUNDS_RADIUS;
        }
        if (!(blockEntity instanceof RenderBoundsCache.Holder)) {
            return Double.POSITIVE_INFINITY;
        }
        RenderBoundsCache.Entry cachedBounds = RenderBoundsCache.get(blockEntity, renderer);
        if (cachedBounds != null) {
            return cachedBounds.maxExtent();
        }
        if (!blockEntity.hasLevel() || !blockEntity.getType().isValid(blockEntity.getBlockState())) {
            return -1.0D;
        }
        AABB box = renderBox(renderer, blockEntity);
        RenderBoundsCache.put(blockEntity, renderer, box);
        return RenderBoundsCache.computeMaxExtent(blockEntity.getBlockPos(), box);
    }

    public static void clearDecision(BlockEntity blockEntity) {
        if (pendingEntity == blockEntity) {
            clearPendingDecision();
        }
    }

    private static int evaluateNoCamera(TypePolicy policy) {
        Atlas.onCandidate(policy, 0.0D);
        return GatePolicy.FULL;
    }

    private static int evaluateInternal(
            BlockEntity blockEntity,
            BlockEntityRenderer<?> renderer,
            TypePolicy policy,
            double cameraX,
            double cameraY,
            double cameraZ
    ) {
        BlockPos blockPos = blockEntity.getBlockPos();
        double centerX = blockPos.getX() + 0.5D;
        double centerY = blockPos.getY() + 0.5D;
        double centerZ = blockPos.getZ() + 0.5D;
        double dx = cameraX - centerX;
        double dy = cameraY - centerY;
        double dz = cameraZ - centerZ;
        double centerDistanceSq = dx * dx + dy * dy + dz * dz;

        if (policy.forceSkip()) {
            Atlas.onCandidateSkipped(policy, centerDistanceSq);
            return GatePolicy.SKIP;
        }

        int budget = policy.budget();
        if (budget > 0
                && !policy.offScreenProtected()
                && Atlas.frameRenderedCurrent(policy) >= budget) {
            Atlas.onCandidateSkipped(policy, centerDistanceSq);
            return GatePolicy.SKIP;
        }
        if (centerDistanceSq <= policy.fullDistanceSquared()) {
            int renderedThisFrame = Atlas.onCandidateSquared(policy, centerDistanceSq);
            int decision = GatePolicy.FULL;
            if (budget > 0) {
                decision = policy.gatePolicy().applyBudget(decision, renderedThisFrame, budget);
            }
            if (decision == GatePolicy.SKIP) {
                Atlas.onSkip(policy);
            }
            return decision;
        }

        return evaluateBeyondFull(
                blockEntity,
                renderer,
                policy,
                cameraX,
                cameraY,
                cameraZ,
                blockPos,
                centerDistanceSq,
                budget
        );
    }

    private static int evaluateBeyondFull(
            BlockEntity blockEntity,
            BlockEntityRenderer<?> renderer,
            TypePolicy policy,
            double cameraX,
            double cameraY,
            double cameraZ,
            BlockPos blockPos,
            double centerDistanceSq,
            int budget
    ) {
        if (policy.offScreenProtected() && shouldRenderOffScreen(renderer, blockEntity)) {
            Atlas.onCandidateSquared(policy, centerDistanceSq);
            return GatePolicy.FULL;
        }

        boolean hasCustomBounds = policy.cacheRenderBounds();
        AABB box = null;
        double maxExtent = DEFAULT_BOUNDS_RADIUS;
        if (hasCustomBounds) {
            RenderBoundsCache.Entry cachedBounds = RenderBoundsCache.get(blockEntity, renderer);
            if (cachedBounds != null) {
                box = cachedBounds.bounds();
                maxExtent = cachedBounds.maxExtent();
            } else {
                if (!blockEntity.hasLevel() || !blockEntity.getType().isValid(blockEntity.getBlockState())) {
                    Atlas.onCandidateSkipped(policy, centerDistanceSq);
                    return GatePolicy.SKIP;
                }
                box = renderBox(renderer, blockEntity);
                RenderBoundsCache.put(blockEntity, renderer, box);
                maxExtent = RenderBoundsCache.computeMaxExtent(blockPos, box);
            }
        }

        double skipLimit = policy.skipDistance() + maxExtent;
        if (centerDistanceSq > skipLimit * skipLimit) {
            Atlas.onCandidateSkipped(policy, centerDistanceSq);
            return GatePolicy.SKIP;
        }

        return evaluateExact(
                policy,
                cameraX,
                cameraY,
                cameraZ,
                blockPos,
                centerDistanceSq,
                budget,
                hasCustomBounds,
                box
        );
    }

    private static int evaluateExact(
            TypePolicy policy,
            double cameraX,
            double cameraY,
            double cameraZ,
            BlockPos blockPos,
            double centerDistanceSq,
            int budget,
            boolean hasCustomBounds,
            AABB box
    ) {
        GatePolicy gate = policy.gatePolicy();
        double distanceSquared = centerDistanceSq;
        double radius = 0.5D;
        if (hasCustomBounds) {
            if (box != null && !box.isInfinite()) {
                double boxX = Math.max(Math.max(box.minX - cameraX, cameraX - box.maxX), 0.0D);
                double boxY = Math.max(Math.max(box.minY - cameraY, cameraY - box.maxY), 0.0D);
                double boxZ = Math.max(Math.max(box.minZ - cameraZ, cameraZ - box.maxZ), 0.0D);
                distanceSquared = boxX * boxX + boxY * boxY + boxZ * boxZ;
                if (gate.usesScreenSize()) {
                    double sizeX = box.getXsize();
                    double sizeY = box.getYsize();
                    double sizeZ = box.getZsize();
                    radius = Math.max(0.5D, 0.5D * Math.sqrt(sizeX * sizeX + sizeY * sizeY + sizeZ * sizeZ));
                }
            }
        } else {
            double minX = blockPos.getX();
            double minY = blockPos.getY();
            double minZ = blockPos.getZ();
            double boxX = Math.max(Math.max(minX - cameraX, cameraX - (minX + 1.0D)), 0.0D);
            double boxY = Math.max(Math.max(minY - cameraY, cameraY - (minY + 1.0D)), 0.0D);
            double boxZ = Math.max(Math.max(minZ - cameraZ, cameraZ - (minZ + 1.0D)), 0.0D);
            distanceSquared = boxX * boxX + boxY * boxY + boxZ * boxZ;
            if (gate.usesScreenSize()) {
                radius = DEFAULT_BOUNDS_RADIUS;
            }
        }

        int renderedThisFrame = Atlas.onCandidateSquared(policy, distanceSquared);
        double projectionScale = gate.usesScreenSize() ? FrameContext.projectionScale() : 0.0D;
        int decision = gate.evaluateSquared(distanceSquared, radius, projectionScale);
        if (budget > 0) {
            decision = gate.applyBudget(decision, renderedThisFrame, budget);
        }
        if (decision == GatePolicy.SKIP) {
            Atlas.onSkip(policy);
        }
        return decision;
    }

    private static void clearPendingDecision() {
        pendingEntity = null;
        pendingRenderer = null;
        pendingDecision = -1;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static AABB renderBox(BlockEntityRenderer renderer, BlockEntity blockEntity) {
        return renderer.getRenderBoundingBox(blockEntity);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean shouldRenderOffScreen(BlockEntityRenderer renderer, BlockEntity blockEntity) {
        return renderer.shouldRenderOffScreen(blockEntity);
    }
}
