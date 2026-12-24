package com.duox.clusterlod.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.duox.clusterlod.config.ClusterLodConfig;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.core.PackedLightCache;
import com.duox.clusterlod.mesh.BoundedLruCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

public final class ClusterLodBenchmark {
    private static final int POSITION_COUNT = 1024;
    private static final int POSITION_MASK = POSITION_COUNT - 1;
    private static final int SECTION_COUNT = 4;
    private static final double GRID_SPACING = 18.5D;

    private static final class FakeBlockState {
        final int id;
        final boolean emissive;
        final int emission;

        FakeBlockState(int id, boolean emissive, int emission) {
            this.id = id;
            this.emissive = emissive;
            this.emission = emission;
        }
    }

    private static final class FakeSection {
        final FakeBlockState[] states = new FakeBlockState[4096];
    }

    private static final class FakeDataLayer {
        final byte[] data = new byte[2048];

        void set(int index, int value) {
            int byteIndex = index >> 1;
            int shift = (index & 1) << 2;
            this.data[byteIndex] = (byte) (this.data[byteIndex] & ~(15 << shift) | (value & 15) << shift);
        }

        int get(int index) {
            int packed = this.data[index >> 1] & 0xFF;
            return (index & 1) == 0 ? packed & 15 : packed >>> 4;
        }
    }

    private static final class FakeWorld {
        final Long2ObjectOpenHashMap<FakeSection> sections = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<FakeDataLayer> skyLights = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<FakeDataLayer> blockLights = new Long2ObjectOpenHashMap<>();
        final FakeBlockState air = new FakeBlockState(0, false, 0);
        final long samplePos;

        FakeWorld() {
            FakeBlockState[] palette = new FakeBlockState[256];
            for (int i = 0; i < palette.length; i++) {
                palette[i] = new FakeBlockState(i, (i & 0x80) != 0, (i >>> 4) & 15);
            }
            for (int sectionX = 0; sectionX < SECTION_COUNT; sectionX++) {
                FakeSection section = new FakeSection();
                FakeDataLayer skyLayer = new FakeDataLayer();
                FakeDataLayer blockLayer = new FakeDataLayer();
                long key = packSection(sectionX * 16, 0, 0);
                for (int i = 0; i < 4096; i++) {
                    int x = i & 15;
                    int y = (i >>> 4) & 15;
                    int z = (i >>> 8) & 15;
                    int globalX = sectionX * 16 + x;
                    section.states[i] = palette[(globalX * 31 + y * 17 + z * 7) & 255];
                    skyLayer.set(i, (globalX + y + z) & 15);
                    blockLayer.set(i, (globalX * 3 + y * 5 + z * 7) & 15);
                }
                this.sections.put(key, section);
                this.skyLights.put(key, skyLayer);
                this.blockLights.put(key, blockLayer);
            }
            this.samplePos = positionForIndex(7);
        }

        long positionForIndex(int index) {
            int x = index & 63;
            int y = (index >>> 6) & 15;
            return packPos(x, y, 0);
        }

        FakeBlockState getBlockState(long packedPos) {
            int x = unpackX(packedPos);
            int y = unpackY(packedPos);
            int z = unpackZ(packedPos);
            FakeSection section = this.sections.get(packSection(x >> 4, y >> 4, z >> 4));
            if (section == null) {
                return this.air;
            }
            return section.states[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)];
        }

        int getBrightness(boolean sky, long packedPos) {
            int x = unpackX(packedPos);
            int y = unpackY(packedPos);
            int z = unpackZ(packedPos);
            FakeDataLayer layer = (sky ? this.skyLights : this.blockLights)
                    .get(packSection(x >> 4, y >> 4, z >> 4));
            if (layer == null) {
                return 0;
            }
            int index = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
            return layer.get(index);
        }

        void setState(long packedPos, FakeBlockState state) {
            int x = unpackX(packedPos);
            int y = unpackY(packedPos);
            int z = unpackZ(packedPos);
            FakeSection section = this.sections.get(packSection(x >> 4, y >> 4, z >> 4));
            if (section != null) {
                section.states[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)] = state;
            }
        }

        int computeUncached(long packedPos) {
            FakeBlockState state = this.getBlockState(packedPos);
            if (state.emissive) {
                return 15728880;
            }
            int sky = this.getBrightness(true, packedPos);
            int block = this.getBrightness(false, packedPos);
            if (block < state.emission) {
                block = state.emission;
            }
            return sky << 20 | block << 4;
        }
    }

    private static final class LookupContext {
        FakeWorld world;
    }

    private static final PackedLightCache.Sampler<LookupContext> SAMPLER = new PackedLightCache.Sampler<>() {
        @Override
        public int compute(LookupContext context, long packedPos) {
            FakeBlockState state = context.world.getBlockState(packedPos);
            if (state.emissive) {
                return 15728880;
            }
            int sky = context.world.getBrightness(true, packedPos);
            int block = context.world.getBrightness(false, packedPos);
            if (block < state.emission) {
                block = state.emission;
            }
            return sky << 20 | block << 4;
        }
    };

    private record SimBe(String rendererClass, double distance) {
    }

    private ClusterLodBenchmark() {
    }

    public static void main(String[] args) throws IOException {
        int iterations = Integer.getInteger("clusterlod.bench.iterations", 20_000_000);
        verifyCorrectness();

        GateBenchmark gate = benchmarkGate(iterations);
        LightBenchmark light = benchmarkLightCache(2_000, 1_000);
        SyntheticBenchmark synthetic = benchmarkSyntheticWorkload();

        String summary = String.format(
                Locale.ROOT,
                "ClusterLOD benchmark | gate=%.2f ns/op (%.1f Mops/s) | light hit=%.2f%% | cached=%.2f ns/op | uncached=%.2f ns/op | speedup=%.2fx | synthetic skip=%.1f%%",
                gate.nanosPerOp(),
                gate.mops(),
                light.hitRatePercent(),
                light.cachedNanosPerOp(),
                light.uncachedNanosPerOp(),
                light.speedup(),
                synthetic.skipPercent()
        );
        System.out.println(summary);
        System.out.printf(
                Locale.ROOT,
                "Synthetic base (%d BEs): full=%d lod=%d skip=%d | gate=%.2f ns/BE%n",
                synthetic.total(),
                synthetic.full(),
                synthetic.lod(),
                synthetic.skip(),
                synthetic.nanosPerBe()
        );

        String json = toJson(gate, light, synthetic);
        if (args.length > 0) {
            Path outputDir = Path.of(args[0]);
            Files.createDirectories(outputDir);
            Path output = outputDir.resolve("clusterlod-benchmark.json");
            Files.writeString(output, json, StandardCharsets.UTF_8);
            System.out.println("Wrote " + output);
        }
    }

    private static void verifyCorrectness() {
        GatePolicy policy = new GatePolicy(24.0D, 96.0D, 0.0D);
        require(policy.evaluate(10.0D, 1.0D, 1000.0D) == GatePolicy.FULL, "distance below D1 must be FULL");
        require(policy.evaluate(50.0D, 1.0D, 1000.0D) == GatePolicy.LOD, "distance between D1 and D2 must be LOD");
        require(policy.evaluate(120.0D, 1.0D, 1000.0D) == GatePolicy.SKIP, "distance above D2 must be SKIP");
        require(policy.applyBudget(GatePolicy.LOD, 10, 10) == GatePolicy.SKIP, "budget must cap rendered BEs");
        require(policy.applyBudget(GatePolicy.FULL, 10, 10) == GatePolicy.SKIP, "budget must apply to FULL too");
        require(GatePolicy.distanceBucket(95.0D) == 3, "distance bucket mismatch");
        for (double distance = 0.0D; distance <= 300.0D; distance += 0.5D) {
            require(
                    GatePolicy.distanceBucket(distance) == GatePolicy.distanceBucketSquared(distance * distance),
                    "squared distance bucket mismatch"
            );
            require(
                    policy.evaluate(distance, 1.0D, 1000.0D)
                            == policy.evaluateSquared(distance * distance, 1.0D, 1000.0D),
                    "squared gate decision mismatch"
            );
        }
        GatePolicy screenPolicy = new GatePolicy(24.0D, 96.0D, 8.0D);
        for (double distance = 0.0D; distance <= 300.0D; distance += 0.5D) {
            require(
                    screenPolicy.evaluate(distance, 1.0D, 1000.0D)
                            == screenPolicy.evaluateSquared(distance * distance, 1.0D, 1000.0D),
                    "squared screen-size gate decision mismatch"
            );
        }

        FakeWorld world = new FakeWorld();
        PackedLightCache<LookupContext> cache = new PackedLightCache<>(1024);
        cache.setClock(1L, 10L);
        LookupContext context = new LookupContext();
        context.world = world;
        long samplePos = world.samplePos;
        int expected = world.computeUncached(samplePos);
        int first = cache.get(samplePos, context, SAMPLER);
        int second = cache.get(samplePos, context, SAMPLER);
        require(first == expected && second == expected, "cache value mismatch");
        require(cache.hits() == 1L && cache.misses() == 1L, "cache hit/miss counters mismatch");
        require(cache.invalidate(samplePos), "invalidation must remove cached entry");
        require(cache.get(samplePos, context, SAMPLER) == expected, "value mismatch after invalidation");
        require(cache.misses() == 2L, "invalidation must cause a miss");

        world.setState(samplePos, new FakeBlockState(511, true, 15));
        require(cache.get(samplePos, context, SAMPLER) == expected, "cache must keep value until invalidated");
        cache.invalidate(samplePos);
        require(cache.get(samplePos, context, SAMPLER) == 15728880, "explicit invalidation must refresh changed light");
        cache.setClock(100L, 10L);
        cache.get(samplePos, context, SAMPLER);
        cache.setClock(200L, 10L);
        long missesBefore = cache.misses();
        cache.get(samplePos, context, SAMPLER);
        require(cache.misses() == missesBefore + 1L, "TTL expiry must cause a miss");

        BoundedLruCache<Integer, byte[]> lru = new BoundedLruCache<>(2, 16L, value -> value.length);
        lru.put(1, new byte[8]);
        lru.put(2, new byte[8]);
        lru.put(3, new byte[8]);
        require(lru.size() == 2 && lru.weight() == 16L && lru.get(1) == null
                && lru.get(2) != null && lru.get(3) != null, "LRU eviction mismatch");
    }

    private static GateBenchmark benchmarkGate(int iterations) {
        GatePolicy policy = new GatePolicy(24.0D, 96.0D, 0.0D);
        long sink = 0L;
        for (int i = 0; i < 2_000_000; i++) {
            double distance = ((i * 2654435761L) & 0xFFFFL) / 65536.0D * 160.0D;
            int decision = policy.evaluate(distance, 1.5D, 1000.0D);
            if (decision == GatePolicy.SKIP) {
                sink += i;
            }
        }

        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            double distance = ((i * 2654435761L) & 0xFFFFL) / 65536.0D * 160.0D;
            int decision = policy.evaluate(distance, 1.5D, 1000.0D);
            if (decision == GatePolicy.SKIP) {
                sink += i;
            }
        }
        long elapsed = System.nanoTime() - start;
        if (sink == Long.MIN_VALUE) {
            System.out.println("unreachable");
        }
        double nanosPerOp = (double) elapsed / (double) iterations;
        return new GateBenchmark(nanosPerOp, 1000.0D / nanosPerOp, iterations);
    }

    private static LightBenchmark benchmarkLightCache(int measuredFrames, int lookupsPerFrame) {
        FakeWorld world = new FakeWorld();
        long[] basePositions = new long[lookupsPerFrame];
        for (int i = 0; i < basePositions.length; i++) {
            basePositions[i] = world.positionForIndex(i);
        }
        long initialNextPosition = lookupsPerFrame;

        LookupContext warmupContext = new LookupContext();
        warmupContext.world = world;
        PackedLightCache<LookupContext> warmupCache = new PackedLightCache<>(16384);
        runLightFrames(warmupCache, warmupContext, basePositions.clone(), 5_000, initialNextPosition, 0L);
        runUncachedFrames(world, basePositions.clone(), 5_000, initialNextPosition);
        try {
            Thread.sleep(50L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }

        int rounds = 7;
        double[] cachedSamples = new double[rounds];
        double[] uncachedSamples = new double[rounds];
        long lookupsPerRound = (long) measuredFrames * lookupsPerFrame;
        long totalLookups = lookupsPerRound * rounds;
        long hits = 0L;
        long misses = 0L;
        long sink = 0L;
        for (int round = 0; round < rounds; round++) {
            long[] cachedPositions = basePositions.clone();
            LookupContext context = new LookupContext();
            context.world = world;
            PackedLightCache<LookupContext> cache = new PackedLightCache<>(16384);
            runLightFrames(cache, context, cachedPositions, 120, initialNextPosition, 0L);
            cache.resetStats();
            long cacheStart = System.nanoTime();
            sink += runLightFrames(cache, context, cachedPositions, measuredFrames, initialNextPosition, 120L);
            long cacheElapsed = System.nanoTime() - cacheStart;
            cachedSamples[round] = (double) cacheElapsed / (double) lookupsPerRound;
            hits += cache.hits();
            misses += cache.misses();

            long[] uncachedPositions = basePositions.clone();
            long uncachedStart = System.nanoTime();
            sink += runUncachedFrames(world, uncachedPositions, measuredFrames, initialNextPosition);
            long uncachedElapsed = System.nanoTime() - uncachedStart;
            uncachedSamples[round] = (double) uncachedElapsed / (double) lookupsPerRound;
            if (sink == Long.MIN_VALUE) {
                System.out.println("unreachable");
            }
        }
        double cachedNanos = minimum(cachedSamples);
        double uncachedNanos = minimum(uncachedSamples);
        double hitRate = (double) hits / (double) Math.max(1L, hits + misses);
        return new LightBenchmark(
                cachedNanos,
                uncachedNanos,
                uncachedNanos / Math.max(cachedNanos, 1.0E-6D),
                hitRate * 100.0D,
                hits,
                misses,
                totalLookups
        );
    }

    private static long runLightFrames(
            PackedLightCache<LookupContext> cache,
            LookupContext context,
            long[] positions,
            int frames,
            long nextPosition,
            long startTick
    ) {
        long sink = 0L;
        long tick = startTick;
        for (int frame = 0; frame < frames; frame++) {
            cache.setClock(++tick, 100L);
            rotatePositions(positions, nextPosition);
            nextPosition += 100L;
            for (long pos : positions) {
                sink += cache.get(pos, context, SAMPLER);
            }
        }
        return sink;
    }

    private static long runUncachedFrames(FakeWorld world, long[] positions, int frames, long nextPosition) {
        long sink = 0L;
        for (int frame = 0; frame < frames; frame++) {
            rotatePositions(positions, nextPosition);
            nextPosition += 100L;
            for (long pos : positions) {
                sink += world.computeUncached(pos);
            }
        }
        return sink;
    }

    private static double minimum(double[] values) {
        double best = Double.POSITIVE_INFINITY;
        for (double value : values) {
            if (value < best) {
                best = value;
            }
        }
        return best;
    }

    private static void rotatePositions(long[] positions, long nextPosition) {
        int shift = Math.min(100, positions.length);
        System.arraycopy(positions, shift, positions, 0, positions.length - shift);
        for (int i = positions.length - shift; i < positions.length; i++) {
            positions[i] = nextPosition++ & POSITION_MASK;
        }
    }

    private static long packPos(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38
                | ((long) y & 0xFFFL) << 26
                | ((long) z & 0x3FFFFFFL);
    }

    private static long packSection(int sectionX, int sectionY, int sectionZ) {
        return packPos(sectionX, sectionY, sectionZ);
    }

    private static int unpackX(long packedPos) {
        return (int) (packedPos >>> 38);
    }

    private static int unpackY(long packedPos) {
        return (int) (packedPos >>> 26) & 0xFFF;
    }

    private static int unpackZ(long packedPos) {
        return (int) packedPos & 0x3FFFFFF;
    }

    private static SyntheticBenchmark benchmarkSyntheticWorkload() {
        ClusterLodConfig config = new ClusterLodConfig();
        GatePolicy policy = new GatePolicy(config.gate.fullDistance, config.gate.skipDistance, config.gate.minScreenPixels);
        List<SimBe> entities = new ArrayList<>(1123);

        for (int i = 0; i < 1000; i++) {
            double x = ((i % 10) - 4.5D) * GRID_SPACING;
            double y = (((i / 10) % 10) - 4.5D) * 12.0D;
            double z = ((i / 100) - 4.5D) * GRID_SPACING;
            entities.add(new SimBe(
                    "mekanism.client.render.tileentity.RenderEnergyCube",
                    Math.sqrt(x * x + y * y + z * z)
            ));
        }
        for (int i = 0; i < 100; i++) {
            double angle = i * 0.6180339887498949D;
            double radius = 32.0D + (i % 8) * 10.0D;
            entities.add(new SimBe(
                    "cy.jdkdigital.productivebees.client.render.block.CentrifugeBlockEntityRenderer",
                    Math.hypot(Math.cos(angle) * radius, Math.sin(angle) * radius * 0.6D)
            ));
        }
        for (int i = 0; i < 20; i++) {
            entities.add(new SimBe(
                    "cy.jdkdigital.trophymanager.client.render.block.TrophyBlockEntityRenderer",
                    20.0D + i * 10.0D
            ));
        }
        entities.add(new SimBe(
                "it.zerono.mods.extremereactors.gamecontent.multiblock.turbine.client.render.rotor.RotorBearingEntityRenderer",
                40.0D
        ));
        entities.add(new SimBe("mekanism.generators.client.render.RenderFusionReactor", 60.0D));
        entities.add(new SimBe("com.brandon3055.draconicevolution.client.render.tile.RenderTileEnergyCore", 80.0D));

        Map<String, GatePolicy> policies = new HashMap<>();
        for (SimBe entity : entities) {
            String simple = entity.rendererClass().substring(entity.rendererClass().lastIndexOf('.') + 1);
            boolean whitelisted = ClusterLodConfig.matchesAny(config.whitelist, entity.rendererClass(), simple, "");
            policies.put(entity.rendererClass(), whitelisted ? policy : null);
        }

        int full = 0;
        int lod = 0;
        int skip = 0;
        for (SimBe entity : entities) {
            GatePolicy active = policies.get(entity.rendererClass());
            int decision = active == null ? GatePolicy.FULL : active.evaluate(entity.distance(), 1.0D, 1000.0D);
            if (decision == GatePolicy.FULL) {
                full++;
            } else if (decision == GatePolicy.LOD) {
                lod++;
            } else {
                skip++;
            }
        }

        long sink = 0L;
        int frames = 20_000;
        long start = System.nanoTime();
        for (int frame = 0; frame < frames; frame++) {
            for (SimBe entity : entities) {
                GatePolicy active = policies.get(entity.rendererClass());
                int decision = active == null ? GatePolicy.FULL : active.evaluate(entity.distance(), 1.0D, 1000.0D);
                if (decision == GatePolicy.SKIP) {
                    sink += frame;
                }
            }
        }
        long elapsed = System.nanoTime() - start;
        if (sink == Long.MIN_VALUE) {
            System.out.println("unreachable");
        }
        double nanosPerBe = (double) elapsed / ((double) frames * (double) entities.size());
        return new SyntheticBenchmark(
                entities.size(),
                full,
                lod,
                skip,
                skip * 100.0D / entities.size(),
                nanosPerBe
        );
    }

    private static String toJson(
            GateBenchmark gate,
            LightBenchmark light,
            SyntheticBenchmark synthetic
    ) {
        return "{\n"
                + "  \"gate\": {\n"
                + "    \"iterations\": " + gate.iterations() + ",\n"
                + "    \"nanosPerOp\": " + gate.nanosPerOp() + ",\n"
                + "    \"mops\": " + gate.mops() + "\n"
                + "  },\n"
                + "  \"lightCache\": {\n"
                + "    \"lookups\": " + light.lookups() + ",\n"
                + "    \"hits\": " + light.hits() + ",\n"
                + "    \"misses\": " + light.misses() + ",\n"
                + "    \"hitRatePercent\": " + light.hitRatePercent() + ",\n"
                + "    \"cachedNanosPerOp\": " + light.cachedNanosPerOp() + ",\n"
                + "    \"uncachedNanosPerOp\": " + light.uncachedNanosPerOp() + ",\n"
                + "    \"speedup\": " + light.speedup() + "\n"
                + "  },\n"
                + "  \"syntheticBase\": {\n"
                + "    \"total\": " + synthetic.total() + ",\n"
                + "    \"full\": " + synthetic.full() + ",\n"
                + "    \"lod\": " + synthetic.lod() + ",\n"
                + "    \"skip\": " + synthetic.skip() + ",\n"
                + "    \"skipPercent\": " + synthetic.skipPercent() + ",\n"
                + "    \"nanosPerBe\": " + synthetic.nanosPerBe() + "\n"
                + "  }\n"
                + "}\n";
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private record GateBenchmark(double nanosPerOp, double mops, int iterations) {
    }

    private record LightBenchmark(
            double cachedNanosPerOp,
            double uncachedNanosPerOp,
            double speedup,
            double hitRatePercent,
            long hits,
            long misses,
            long lookups
    ) {
    }

    private record SyntheticBenchmark(
            int total,
            int full,
            int lod,
            int skip,
            double skipPercent,
            double nanosPerBe
    ) {
    }
}
