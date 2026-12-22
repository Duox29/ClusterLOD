package com.duox.clusterlod.core;

import java.util.Arrays;

public final class PackedLightCache<C> {
    public interface Sampler<C> {
        int compute(C context, long packedPos);
    }

    private static final long NO_KEY = Long.MIN_VALUE;
    private static final int WAYS = 2;

    private final int setMask;
    private final int capacity;
    private final long[] keys;
    private final long[] stamps;
    private final int[] values;
    private int size;
    private long tick;
    private long ttlTicks = 100L;
    private long hits;
    private long misses;
    private long invalidations;

    public PackedLightCache(int capacity) {
        int normalized = Math.max(256, capacity);
        int tableSize = Integer.highestOneBit(normalized - 1) << 1;
        this.capacity = tableSize;
        this.setMask = tableSize / WAYS - 1;
        this.keys = new long[tableSize];
        this.stamps = new long[tableSize];
        this.values = new int[tableSize];
        Arrays.fill(this.keys, NO_KEY);
    }

    public void setClock(long tick, long ttlTicks) {
        this.tick = tick;
        this.ttlTicks = Math.max(1L, ttlTicks);
    }

    public int get(long packedPos, C context, Sampler<C> sampler) {
        return this.getEncoded(packedPos, context, sampler) & 0x7FFFFFFF;
    }

    public int getEncoded(long packedPos, C context, Sampler<C> sampler) {
        int base = this.baseIndex(packedPos);
        for (int way = 0; way < WAYS; way++) {
            int slot = base + way;
            if (this.keys[slot] == packedPos) {
                long age = this.tick - this.stamps[slot];
                if (age >= 0L && age <= this.ttlTicks) {
                    this.hits++;
                    return this.values[slot] | 0x80000000;
                }
                this.misses++;
                int value = sampler.compute(context, packedPos);
                this.stamps[slot] = this.tick;
                this.values[slot] = value;
                return value;
            }
        }
        this.misses++;
        int slot = base;
        if (this.keys[slot] != NO_KEY) {
            int other = base + 1;
            if (this.keys[other] == NO_KEY || this.stamps[other] < this.stamps[slot]) {
                slot = other;
            }
        }
        int value = sampler.compute(context, packedPos);
        if (this.keys[slot] == NO_KEY) {
            this.size++;
        }
        this.keys[slot] = packedPos;
        this.stamps[slot] = this.tick;
        this.values[slot] = value;
        return value;
    }

    public boolean invalidate(long packedPos) {
        int base = this.baseIndex(packedPos);
        for (int way = 0; way < WAYS; way++) {
            int slot = base + way;
            if (this.keys[slot] == packedPos) {
                this.keys[slot] = NO_KEY;
                this.size--;
                this.invalidations++;
                return true;
            }
        }
        return false;
    }

    public void clear() {
        Arrays.fill(this.keys, NO_KEY);
        this.size = 0;
        this.invalidations++;
    }

    public void resetStats() {
        this.hits = 0L;
        this.misses = 0L;
        this.invalidations = 0L;
    }

    private int baseIndex(long key) {
        long hash = key;
        hash ^= hash >>> 33;
        hash *= 0xFF51AFD7ED558CCDL;
        hash ^= hash >>> 33;
        hash *= 0xC4CEB9FE1A85EC53L;
        hash ^= hash >>> 33;
        return ((int) hash & this.setMask) * WAYS;
    }

    public int capacity() {
        return this.capacity;
    }

    public int size() {
        return this.size;
    }

    public long hits() {
        return this.hits;
    }

    public long misses() {
        return this.misses;
    }

    public long invalidations() {
        return this.invalidations;
    }
}
