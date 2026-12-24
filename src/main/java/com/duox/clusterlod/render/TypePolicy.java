package com.duox.clusterlod.render;

import com.duox.clusterlod.atlas.RendererStats;
import com.duox.clusterlod.core.GatePolicy;

public final class TypePolicy {
    private final String key;
    private final String displayName;
    private final String rendererClass;
    private final String blockEntityType;
    private final Class<?> rendererClassRef;
    private final boolean gated;
    private final boolean forceSkip;
    private final boolean offScreenProtected;
    private final boolean cacheRenderBounds;
    private final boolean lodFallbackFull;
    private final int budget;
    private final String adapterId;
    private final boolean meshCacheSafe;
    private final boolean lodSafe;
    private final GatePolicy gatePolicy;
    private final double fullDistance;
    private final double fullDistanceSquared;
    private final double skipDistance;
    private final RendererStats stats;

    public TypePolicy(
            String key,
            String displayName,
            String rendererClass,
            String blockEntityType,
            Class<?> rendererClassRef,
            boolean gated,
            boolean forceSkip,
            boolean offScreenProtected,
            boolean cacheRenderBounds,
            boolean lodFallbackFull,
            int budget,
            String adapterId,
            boolean meshCacheSafe,
            boolean lodSafe,
            GatePolicy gatePolicy,
            RendererStats stats
    ) {
        this.key = key;
        this.displayName = displayName;
        this.rendererClass = rendererClass;
        this.blockEntityType = blockEntityType;
        this.rendererClassRef = rendererClassRef;
        this.gated = gated;
        this.forceSkip = forceSkip;
        this.offScreenProtected = offScreenProtected;
        this.cacheRenderBounds = cacheRenderBounds;
        this.lodFallbackFull = lodFallbackFull;
        this.budget = budget;
        this.adapterId = adapterId;
        this.meshCacheSafe = meshCacheSafe;
        this.lodSafe = lodSafe;
        this.gatePolicy = gatePolicy;
        this.fullDistance = gatePolicy.fullDistance();
        this.fullDistanceSquared = this.fullDistance * this.fullDistance;
        this.skipDistance = gatePolicy.skipDistance();
        this.stats = stats;
    }

    public String key() {
        return this.key;
    }

    public String displayName() {
        return this.displayName;
    }

    public String rendererClass() {
        return this.rendererClass;
    }

    public String blockEntityType() {
        return this.blockEntityType;
    }

    public Class<?> rendererClassRef() {
        return this.rendererClassRef;
    }

    public boolean gated() {
        return this.gated;
    }

    public boolean forceSkip() {
        return this.forceSkip;
    }

    public boolean offScreenProtected() {
        return this.offScreenProtected;
    }

    public boolean cacheRenderBounds() {
        return this.cacheRenderBounds;
    }

    public boolean lodFallbackFull() {
        return this.lodFallbackFull;
    }

    public int budget() {
        return this.budget;
    }

    public String adapterId() {
        return this.adapterId;
    }

    public boolean meshCacheSafe() {
        return this.meshCacheSafe;
    }

    public boolean lodSafe() {
        return this.lodSafe;
    }

    public GatePolicy gatePolicy() {
        return this.gatePolicy;
    }

    public double fullDistance() {
        return this.fullDistance;
    }

    public double fullDistanceSquared() {
        return this.fullDistanceSquared;
    }

    public double skipDistance() {
        return this.skipDistance;
    }

    public RendererStats stats() {
        return this.stats;
    }
}
