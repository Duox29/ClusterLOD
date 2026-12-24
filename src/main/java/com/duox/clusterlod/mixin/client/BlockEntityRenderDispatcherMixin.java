package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.render.BlockEntityGate;
import com.duox.clusterlod.render.BlockEntityGateCache;
import com.duox.clusterlod.render.RenderBoundsCache;
import com.duox.clusterlod.render.TypePolicy;
import com.duox.clusterlod.runtime.RenderContext;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

@Mixin(value = BlockEntityRenderDispatcher.class, priority = 2000)
public abstract class BlockEntityRenderDispatcherMixin {
    @WrapMethod(method = "render")
    private <T extends BlockEntity> void clusterlod$wrapRender(
            T blockEntity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            Operation<Void> original
    ) {
        if (blockEntity == null || !ConfigManager.isGateEnabled()) {
            original.call(blockEntity, partialTick, poseStack, bufferSource);
            return;
        }
        BlockEntityGateCache.Entry entry = BlockEntityGate.resolve(
                blockEntity,
                (BlockEntityRenderDispatcher) (Object) this
        );
        @SuppressWarnings("unchecked")
        BlockEntityRenderer<T> renderer = (BlockEntityRenderer<T>) entry.renderer();
        if (renderer == null) {
            return;
        }
        TypePolicy policy = entry.policy();
        if (!policy.gated()) {
            original.call(blockEntity, partialTick, poseStack, bufferSource);
            return;
        }
        int decision = BlockEntityGate.consumeDecision(blockEntity, renderer);
        if (decision < 0) {
            decision = BlockEntityGate.evaluateGated(blockEntity, renderer, policy);
        }
        if (decision == GatePolicy.SKIP) {
            BlockEntityGate.clearDecision(blockEntity);
            return;
        }
        BlockEntityGate.rememberDecision(blockEntity, renderer, decision);
        try {
            original.call(blockEntity, partialTick, poseStack, bufferSource);
        } finally {
            BlockEntityGate.clearDecision(blockEntity);
        }
    }

    @WrapMethod(method = "setupAndRender")
    private static <T extends BlockEntity> void clusterlod$wrapSetupAndRender(
            BlockEntityRenderer<T> renderer,
            T blockEntity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            Operation<Void> original
    ) {
        if (blockEntity == null || renderer == null || !ConfigManager.isGateEnabled()) {
            original.call(renderer, blockEntity, partialTick, poseStack, bufferSource);
            return;
        }
        TypePolicy policy = ConfigManager.resolvePolicy(blockEntity.getType(), renderer);
        if (!policy.gated()) {
            original.call(renderer, blockEntity, partialTick, poseStack, bufferSource);
            return;
        }
        int decision = BlockEntityGate.consumeDecision(blockEntity, renderer);
        if (decision < 0) {
            decision = BlockEntityGate.evaluateGated(blockEntity, renderer, policy);
        }
        if (decision == GatePolicy.SKIP) {
            return;
        }
        Atlas.startRender(blockEntity, policy);
        try {
            original.call(renderer, blockEntity, partialTick, poseStack, bufferSource);
        } finally {
            Atlas.endRender(blockEntity);
        }
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void clusterlod$onSetLevel(Level level, CallbackInfo callbackInfo) {
        LightCache.onDimensionChanged();
        BlockEntityGateCache.clear();
        RenderBoundsCache.clear();
        RenderContext.clear();
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void clusterlod$onResourceManagerReload(ResourceManager resourceManager, CallbackInfo callbackInfo) {
        BlockEntityGateCache.clear();
        RenderBoundsCache.clear();
    }
}
