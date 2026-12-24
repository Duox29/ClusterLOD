package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.render.RenderBoundsCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void clusterlod$onBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo callbackInfo) {
        LightCache.onBlockChanged(pos);
        RenderBoundsCache.invalidateAround(pos);
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void clusterlod$onBlocksDirty(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo callbackInfo) {
        LightCache.onBlockChanged(pos);
        RenderBoundsCache.invalidateAround(pos);
    }

    @Inject(method = "queueLightUpdate", at = @At("HEAD"))
    private void clusterlod$onLightUpdateQueued(Runnable task, CallbackInfo callbackInfo) {
        LightCache.onLightUpdate();
    }
}
