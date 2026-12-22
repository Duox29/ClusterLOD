package com.duox.clusterlod.runtime;

import com.duox.clusterlod.atlas.Atlas;

public final class RenderContext {
    private RenderContext() {
    }

    public static boolean isInBlockEntity() {
        return Atlas.isRenderingBlockEntity();
    }

    public static void clear() {
        Atlas.clearActiveRender();
    }
}
