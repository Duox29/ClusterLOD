package com.duox.clusterlod.mesh;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BoundedLruCache<K, V> {
    public interface Weigher<V> {
        long weigh(V value);
    }

    private final long maxWeight;
    private final int maxEntries;
    private final Weigher<V> weigher;
    private final LinkedHashMap<K, V> entries;
    private long weight;
    private long evictions;

    public BoundedLruCache(int maxEntries, long maxWeight, Weigher<V> weigher) {
        this.maxEntries = Math.max(1, maxEntries);
        this.maxWeight = Math.max(1L, maxWeight);
        this.weigher = weigher;
        this.entries = new LinkedHashMap<>(16, 0.75F, true);
    }

    public synchronized V get(K key) {
        return this.entries.get(key);
    }

    public synchronized void put(K key, V value) {
        long valueWeight = Math.max(0L, this.weigher.weigh(value));
        V previous = this.entries.put(key, value);
        if (previous != null) {
            this.weight -= Math.max(0L, this.weigher.weigh(previous));
        }
        this.weight += valueWeight;
        while ((this.weight > this.maxWeight || this.entries.size() > this.maxEntries) && !this.entries.isEmpty()) {
            Map.Entry<K, V> eldest = this.entries.entrySet().iterator().next();
            this.weight -= Math.max(0L, this.weigher.weigh(eldest.getValue()));
            this.entries.remove(eldest.getKey());
            this.evictions++;
        }
    }

    public synchronized void clear() {
        this.entries.clear();
        this.weight = 0L;
    }

    public synchronized int size() {
        return this.entries.size();
    }

    public synchronized long weight() {
        return this.weight;
    }

    public synchronized long evictions() {
        return this.evictions;
    }
}
