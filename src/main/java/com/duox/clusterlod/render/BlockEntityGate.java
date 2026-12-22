package com.duox.clusterlod.render;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.runtime.FrameContext;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BlockEntityGate {
    private BlockEntityGate() {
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
            Atlas.onCandidateSquared(policy, centerDistanceSq);
            Atlas.onSkip(policy);
            return GatePolicy.SKIP;
        }

        GatePolicy gate = policy.gatePolicy();
        int budget = policy.budget();
        if (centerDistanceSq <= policy.fullDistanceSquared()) {
            Atlas.onCandidateSquared(policy, centerDistanceSq);
            int decision = GatePolicy.FULL;
            if (budget > 0) {
                decision = gate.applyBudget(decision, Atlas.frameRendered(policy), budget);
            }
            if (decision == GatePolicy.SKIP) {
                Atlas.onSkip(policy);
            }
            return decision;
        }

        if (policy.offScreenProtected() && shouldRenderOffScreen(renderer, blockEntity)) {
            Atlas.onCandidateSquared(policy, centerDistanceSq);
            return GatePolicy.FULL;
        }

        double distance = Math.sqrt(centerDistanceSq);
        double radius = 0.5D;
        AABB box = renderBox(renderer, blockEntity);
        if (box != null && !box.isInfinite()) {
            double boxX = Math.max(Math.max(box.minX - cameraX, cameraX - box.maxX), 0.0D);
            double boxY = Math.max(Math.max(box.minY - cameraY, cameraY - box.maxY), 0.0D);
            double boxZ = Math.max(Math.max(box.minZ - cameraZ, cameraZ - box.maxZ), 0.0D);
            distance = Math.sqrt(boxX * boxX + boxY * boxY + boxZ * boxZ);
            double sizeX = box.getXsize();
            double sizeY = box.getYsize();
            double sizeZ = box.getZsize();
            radius = Math.max(0.5D, 0.5D * Math.sqrt(sizeX * sizeX + sizeY * sizeY + sizeZ * sizeZ));
        }

        Atlas.onCandidate(policy, distance);
        double projectionScale = gate.usesScreenSize() ? FrameContext.projectionScale() : 0.0D;
        int decision = gate.evaluate(distance, radius, projectionScale);
        if (budget > 0) {
            decision = gate.applyBudget(decision, Atlas.frameRendered(policy), budget);
        }
        if (decision == GatePolicy.SKIP) {
            Atlas.onSkip(policy);
        }
        return decision;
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
