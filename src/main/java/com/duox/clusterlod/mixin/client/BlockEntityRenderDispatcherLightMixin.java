package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.compat.ModCompat;
import com.duox.clusterlod.light.LightCache;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherLightMixin {
    @WrapOperation(
            method = "setupAndRender",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I"
            )
    )
    private static int clusterlod$getLightColor(
            BlockAndTintGetter level,
            BlockPos pos,
            Operation<Integer> original
    ) {
        if (ModCompat.isRenderPulsePresent()) {
            return original.call(level, pos);
        }
        return LightCache.getPackedLight(level, pos);
    }
}
