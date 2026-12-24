package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.render.BlockEntityGateCache;
import com.duox.clusterlod.render.RenderBoundsCache;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntity.class)
public abstract class BlockEntityMixin implements RenderBoundsCache.Holder, BlockEntityGateCache.Holder {
    @Unique
    private BlockEntityGateCache.Entry clusterlod$gateEntry;

    @Unique
    private RenderBoundsCache.Entry clusterlod$renderBounds;

    @Override
    public BlockEntityGateCache.Entry clusterlodGateEntry() {
        return this.clusterlod$gateEntry;
    }

    @Override
    public void clusterlodSetGateEntry(BlockEntityGateCache.Entry entry) {
        this.clusterlod$gateEntry = entry;
    }

    @Override
    public RenderBoundsCache.Entry clusterlodRenderBounds() {
        return this.clusterlod$renderBounds;
    }

    @Override
    public void clusterlodSetRenderBounds(RenderBoundsCache.Entry entry) {
        this.clusterlod$renderBounds = entry;
    }

    @Inject(method = "setChanged()V", at = @At("HEAD"))
    private void clusterlod$onSetChanged(CallbackInfo callbackInfo) {
        RenderBoundsCache.invalidate((BlockEntity) (Object) this);
    }

    @Inject(
            method = "loadWithComponents(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("HEAD")
    )
    private void clusterlod$onLoadWithComponents(
            CompoundTag tag,
            HolderLookup.Provider registries,
            CallbackInfo callbackInfo
    ) {
        RenderBoundsCache.invalidate((BlockEntity) (Object) this);
    }

    @Inject(method = "setRemoved()V", at = @At("HEAD"))
    private void clusterlod$onSetRemoved(CallbackInfo callbackInfo) {
        RenderBoundsCache.invalidate((BlockEntity) (Object) this);
    }
}
