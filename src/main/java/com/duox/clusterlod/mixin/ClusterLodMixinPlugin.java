package com.duox.clusterlod.mixin;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class ClusterLodMixinPlugin implements IMixinConfigPlugin {
    private static final String RENDER_PULSE_LIGHT_CACHE =
            "com/renderpulse/client/LightColorCache.class";
    private static final String SODIUM_WORLD_RENDERER =
            "net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer.class";
    private static final boolean RENDER_PULSE_PRESENT = hasResource(RENDER_PULSE_LIGHT_CACHE);
    private static final boolean SODIUM_PRESENT = hasResource(SODIUM_WORLD_RENDERER);

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".client.BlockEntityRenderDispatcherLightMixin")) {
            return !RENDER_PULSE_PRESENT;
        }
        if (mixinClassName.endsWith(".client.SodiumWorldRendererMixin")) {
            return SODIUM_PRESENT;
        }
        if (mixinClassName.endsWith(".client.SodiumRenderSectionMixin")) {
            return SODIUM_PRESENT;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    private static boolean hasResource(String name) {
        ClassLoader own = ClusterLodMixinPlugin.class.getClassLoader();
        if (own != null && own.getResource(name) != null) {
            return true;
        }
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context != null && context.getResource(name) != null;
    }
}
