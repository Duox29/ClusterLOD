package com.duox.clusterlod.mixin.client;

import java.util.SortedSet;

import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.render.BlockEntityGate;
import com.duox.clusterlod.render.BlockEntityGateCache;
import com.duox.clusterlod.render.BlockEntitySectionCuller;
import com.duox.clusterlod.render.TypePolicy;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.block.entity.BlockEntity;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class SodiumWorldRendererMixin {
    @WrapMethod(
            method = "renderBlockEntities(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/RenderBuffers;Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;Lnet/minecraft/client/Camera;FLcom/llamalad7/mixinextras/sugar/ref/LocalBooleanRef;)V",
            remap = false,
            require = 0
    )
    private void clusterlod$wrapRenderBlockEntities(
            PoseStack poseStack,
            RenderBuffers renderBuffers,
            Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress,
            Camera camera,
            float partialTick,
            LocalBooleanRef glowing,
            Operation<Void> original
    ) {
        BlockEntitySectionCuller.beginRenderPass();
        try {
            original.call(poseStack, renderBuffers, destructionProgress, camera, partialTick, glowing);
        } finally {
            BlockEntitySectionCuller.endRenderPass();
        }
    }

    @Inject(method = "renderBlockEntity", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void clusterlod$gateSodiumBlockEntity(
            PoseStack poseStack,
            RenderBuffers renderBuffers,
            Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress,
            float partialTick,
            MultiBufferSource.BufferSource bufferSource,
            double cameraX,
            double cameraY,
            double cameraZ,
            BlockEntityRenderDispatcher dispatcher,
            BlockEntity blockEntity,
            LocalPlayer player,
            LocalBooleanRef glowing,
            CallbackInfo callbackInfo
    ) {
        if (blockEntity == null || !ConfigManager.isGateEnabled()) {
            return;
        }
        BlockEntityGateCache.Entry entry = BlockEntityGate.resolve(blockEntity, dispatcher);
        BlockEntityRenderer<?> renderer = entry.renderer();
        if (renderer == null) {
            return;
        }
        TypePolicy policy = entry.policy();
        if (!policy.gated()) {
            return;
        }
        int decision = BlockEntityGate.evaluateGated(blockEntity, renderer, policy);
        if (decision == GatePolicy.SKIP) {
            callbackInfo.cancel();
            return;
        }
        BlockEntityGate.rememberDecision(blockEntity, renderer, decision);
    }
}
