package com.duox.clusterlod.atlas;

import java.util.Arrays;

import com.duox.clusterlod.core.GatePolicy;

public final class RendererStats {
    static final int RING_SIZE = 256;

    final String key;
    final String displayName;
    final String blockEntityType;
    long skipped;
    long rendered;
    long totalNanos;
    long lightHits;
    long lightMisses;
    final long[] distanceHistogram = new long[GatePolicy.DISTANCE_BUCKETS];
    final long[] ring = new long[RING_SIZE];
    int ringIndex;
    int ringCount;
    long frameRendered;

    RendererStats(String key, String displayName, String blockEntityType) {
        this.key = key;
        this.displayName = displayName;
        this.blockEntityType = blockEntityType;
    }

    void recordSample(long nanos) {
        this.ring[this.ringIndex] = nanos;
        this.ringIndex = (this.ringIndex + 1) % RING_SIZE;
        if (this.ringCount < RING_SIZE) {
            this.ringCount++;
        }
    }

    void reset() {
        this.skipped = 0L;
        this.rendered = 0L;
        this.totalNanos = 0L;
        this.lightHits = 0L;
        this.lightMisses = 0L;
        Arrays.fill(this.distanceHistogram, 0L);
        Arrays.fill(this.ring, 0L);
        this.ringIndex = 0;
        this.ringCount = 0;
        this.frameRendered = 0L;
    }

    double averageNanos() {
        return this.rendered == 0L ? 0.0D : (double) this.totalNanos / (double) this.rendered;
    }

    double p95Nanos() {
        if (this.ringCount == 0) {
            return 0.0D;
        }
        long[] samples = Arrays.copyOf(this.ring, this.ringCount);
        Arrays.sort(samples);
        int index = Math.max(0, (int) Math.ceil(this.ringCount * 0.95D) - 1);
        return samples[Math.min(index, samples.length - 1)];
    }
}
