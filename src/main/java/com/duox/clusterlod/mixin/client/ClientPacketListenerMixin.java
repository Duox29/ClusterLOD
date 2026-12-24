package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.render.RenderBoundsCache;
import com.duox.clusterlod.runtime.RenderContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleLogin", at = @At("HEAD"))
    private void clusterlod$onLogin(ClientboundLoginPacket packet, CallbackInfo callbackInfo) {
        LightCache.onDimensionChanged();
        RenderBoundsCache.clear();
        RenderContext.clear();
    }

    @Inject(method = "handleRespawn", at = @At("HEAD"))
    private void clusterlod$onRespawn(ClientboundRespawnPacket packet, CallbackInfo callbackInfo) {
        LightCache.onDimensionChanged();
        RenderBoundsCache.clear();
        RenderContext.clear();
    }
}
