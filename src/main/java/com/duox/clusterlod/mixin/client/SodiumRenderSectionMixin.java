package com.duox.clusterlod.mixin.client;

import com.duox.clusterlod.render.BlockEntitySectionCuller;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSection", remap = false)
public abstract class SodiumRenderSectionMixin implements BlockEntitySectionCuller.Holder {
    @Unique
    private BlockEntitySectionCuller.SectionSummary clusterlod$culledSummary;

    @Unique
    private BlockEntitySectionCuller.SectionSummary clusterlod$globalSummary;

    @Shadow(remap = false)
    public abstract int getCenterX();

    @Shadow(remap = false)
    public abstract int getCenterY();

    @Shadow(remap = false)
    public abstract int getCenterZ();

    @WrapMethod(method = "getCulledBlockEntities", remap = false, require = 0)
    private BlockEntity[] clusterlod$wrapCulledBlockEntities(Operation<BlockEntity[]> original) {
        BlockEntity[] entities = original.call();
        if (!BlockEntitySectionCuller.isRenderPassActive()) {
            return entities;
        }
        return BlockEntitySectionCuller.filter(
                this,
                entities,
                this.getCenterX(),
                this.getCenterY(),
                this.getCenterZ(),
                false
        );
    }

    @WrapMethod(method = "getGlobalBlockEntities", remap = false, require = 0)
    private BlockEntity[] clusterlod$wrapGlobalBlockEntities(Operation<BlockEntity[]> original) {
        BlockEntity[] entities = original.call();
        if (!BlockEntitySectionCuller.isRenderPassActive()) {
            return entities;
        }
        return BlockEntitySectionCuller.filter(
                this,
                entities,
                this.getCenterX(),
                this.getCenterY(),
                this.getCenterZ(),
                true
        );
    }

    @Override
    public BlockEntitySectionCuller.SectionSummary clusterlodSectionSummary(boolean global) {
        return global ? this.clusterlod$globalSummary : this.clusterlod$culledSummary;
    }

    @Override
    public void clusterlodSetSectionSummary(boolean global, BlockEntitySectionCuller.SectionSummary summary) {
        if (global) {
            this.clusterlod$globalSummary = summary;
        } else {
            this.clusterlod$culledSummary = summary;
        }
    }
}
