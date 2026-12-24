package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.render.RenderBoundsCache;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin {
    @Inject(method = "onLightUpdate", at = @At("HEAD"))
    private void clusterlod$onLightUpdate(LightLayer layer, SectionPos sectionPos, CallbackInfo callbackInfo) {
        LightCache.onLightUpdate();
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void clusterlod$onChunkData(
            int x,
            int z,
            FriendlyByteBuf buffer,
            CompoundTag tag,
            Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer,
            CallbackInfoReturnable<LevelChunk> callbackInfo
    ) {
        LightCache.onLightUpdate();
        RenderBoundsCache.invalidateChunk(x, z);
    }

    @Inject(method = "drop", at = @At("HEAD"))
    private void clusterlod$onChunkDrop(ChunkPos pos, CallbackInfo callbackInfo) {
        LightCache.onLightUpdate();
        RenderBoundsCache.invalidateChunk(pos.x, pos.z);
    }
}
