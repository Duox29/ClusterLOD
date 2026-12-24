package com.duox.clusterlod.atlas;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.render.TypePolicy;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.world.level.block.entity.BlockEntity;

public final class Atlas {
    public record Row(
            String key,
            String displayName,
            String blockEntityType,
            long seen,
            long skipped,
            long rendered,
            long totalNanos,
            long lightHits,
            long lightMisses,
            long[] distanceHistogram,
            double averageMicros,
            double p95Micros
    ) {
    }

    public record Report(
            long frames,
            long candidates,
            long skipped,
            long rendered,
            long renderNanos,
            long lightHits,
            long lightMisses,
            long[] distanceHistogram,
            List<Row> rows
    ) {
    }

    private static final Map<String, RendererStats> RENDERERS = new LinkedHashMap<>();
    private static final List<RendererStats> RENDERER_LIST = new ArrayList<>();
    private static long frameId;
    private static long frames;
    private static long renderNanos;
    private static long lightHits;
    private static long lightMisses;
    private static RendererStats activeStats;
    private static BlockEntity activeBlockEntity;
    private static long activeStartNanos;

    private Atlas() {
    }

    public static void beginFrame(long newFrameId) {
        frameId = newFrameId;
        frames++;
        for (int i = 0; i < RENDERER_LIST.size(); i++) {
            RENDERER_LIST.get(i).frameRendered = 0L;
        }
    }

    public static RendererStats statsFor(String key, String displayName, String blockEntityType) {
        RendererStats stats = RENDERERS.get(key);
        if (stats == null) {
            stats = new RendererStats(key, displayName, blockEntityType);
            RENDERERS.put(key, stats);
            RENDERER_LIST.add(stats);
        }
        return stats;
    }

    public static int onCandidate(TypePolicy policy, double distance) {
        return recordCandidate(policy, GatePolicy.distanceBucket(distance));
    }

    public static int onCandidateSquared(TypePolicy policy, double distanceSquared) {
        return recordCandidate(policy, GatePolicy.distanceBucketSquared(distanceSquared));
    }

    private static int recordCandidate(TypePolicy policy, int bucket) {
        RendererStats stats = policy.stats();
        stats.distanceHistogram[bucket]++;
        return (int) stats.frameRendered;
    }

    public static void onCandidateSkipped(TypePolicy policy, double distanceSquared) {
        RendererStats stats = policy.stats();
        int bucket = GatePolicy.distanceBucketSquared(distanceSquared);
        stats.distanceHistogram[bucket]++;
        stats.skipped++;
    }

    public static void onSkip(TypePolicy policy) {
        RendererStats stats = policy.stats();
        stats.skipped++;
    }

    public static void onSectionSkipped(RendererStats stats, int count, int bucket) {
        if (stats == null || count <= 0) {
            return;
        }
        stats.distanceHistogram[bucket] += count;
        stats.skipped += count;
    }

    public static int frameRendered(TypePolicy policy) {
        return (int) policy.stats().frameRendered;
    }

    public static int frameRenderedCurrent(TypePolicy policy) {
        return (int) policy.stats().frameRendered;
    }

    public static void startRender(BlockEntity blockEntity, TypePolicy policy) {
        RendererStats stats = policy.stats();
        stats.frameRendered++;
        stats.rendered++;

        activeBlockEntity = blockEntity;
        activeStats = stats;
        activeStartNanos = System.nanoTime();
    }

    public static void endRender(BlockEntity blockEntity) {
        RendererStats stats = activeStats;
        if (stats == null || activeBlockEntity != blockEntity) {
            return;
        }
        long elapsed = Math.max(0L, System.nanoTime() - activeStartNanos);
        activeStats = null;
        activeBlockEntity = null;
        stats.totalNanos += elapsed;
        stats.recordSample(elapsed);
        renderNanos += elapsed;
    }

    public static void recordLightLookup(boolean hit) {
        RendererStats stats = activeStats;
        if (stats == null) {
            return;
        }
        if (hit) {
            stats.lightHits++;
            lightHits++;
        } else {
            stats.lightMisses++;
            lightMisses++;
        }
    }

    public static boolean isRenderingBlockEntity() {
        return activeStats != null;
    }

    public static void clearActiveRender() {
        activeStats = null;
        activeBlockEntity = null;
        activeStartNanos = 0L;
    }

    public static void reset() {
        for (RendererStats stats : RENDERERS.values()) {
            stats.reset();
        }
        frames = 0L;
        renderNanos = 0L;
        lightHits = 0L;
        lightMisses = 0L;
    }

    public static Report report(int limit) {
        List<Row> rows = new ArrayList<>(RENDERERS.size());
        long candidates = 0L;
        long skipped = 0L;
        long rendered = 0L;
        long[] distanceHistogram = new long[GatePolicy.DISTANCE_BUCKETS];
        for (RendererStats stats : RENDERERS.values()) {
            long seen = stats.rendered + stats.skipped;
            if (seen == 0L) {
                continue;
            }
            candidates += seen;
            skipped += stats.skipped;
            rendered += stats.rendered;
            for (int i = 0; i < distanceHistogram.length; i++) {
                distanceHistogram[i] += stats.distanceHistogram[i];
            }
            rows.add(new Row(
                    stats.key,
                    stats.displayName,
                    stats.blockEntityType,
                    seen,
                    stats.skipped,
                    stats.rendered,
                    stats.totalNanos,
                    stats.lightHits,
                    stats.lightMisses,
                    stats.distanceHistogram.clone(),
                    stats.averageNanos() / 1000.0D,
                    stats.p95Nanos() / 1000.0D
            ));
        }
        rows.sort(Comparator.comparingLong(Row::totalNanos)
                .reversed()
                .thenComparing(Comparator.comparingLong(Row::seen).reversed()));
        if (limit > 0 && rows.size() > limit) {
            rows = new ArrayList<>(rows.subList(0, limit));
        }
        return new Report(
                frames,
                candidates,
                skipped,
                rendered,
                renderNanos,
                lightHits,
                lightMisses,
                distanceHistogram,
                rows
        );
    }

    public static JsonObject toJson(Report report) {
        JsonObject root = new JsonObject();
        root.addProperty("frames", report.frames());
        root.addProperty("candidates", report.candidates());
        root.addProperty("skipped", report.skipped());
        root.addProperty("rendered", report.rendered());
        root.addProperty("renderNanos", report.renderNanos());
        root.addProperty("lightHits", report.lightHits());
        root.addProperty("lightMisses", report.lightMisses());
        root.add("distanceHistogram", histogramToJson(report.distanceHistogram()));

        JsonArray rows = new JsonArray();
        for (Row row : report.rows()) {
            JsonObject item = new JsonObject();
            item.addProperty("key", row.key());
            item.addProperty("displayName", row.displayName());
            item.addProperty("blockEntityType", row.blockEntityType());
            item.addProperty("seen", row.seen());
            item.addProperty("skipped", row.skipped());
            item.addProperty("rendered", row.rendered());
            item.addProperty("totalNanos", row.totalNanos());
            item.addProperty("lightHits", row.lightHits());
            item.addProperty("lightMisses", row.lightMisses());
            item.addProperty("averageMicros", row.averageMicros());
            item.addProperty("p95Micros", row.p95Micros());
            item.add("distanceHistogram", histogramToJson(row.distanceHistogram()));
            rows.add(item);
        }
        root.add("renderers", rows);
        return root;
    }

    public static String formatSummary(Report report) {
        long frameDenominator = Math.max(1L, report.frames());
        double skipPercent = percent(report.skipped(), report.candidates());
        double lightHitPercent = percent(report.lightHits(), report.lightHits() + report.lightMisses());
        return String.format(
                Locale.ROOT,
                "ClusterLOD | frames=%d | BE/f=%.1f | skip/f=%.1f (%.1f%%) | BER=%.3f ms/f | lightHit=%.1f%% (%d/%d)",
                report.frames(),
                (double) report.candidates() / (double) frameDenominator,
                (double) report.skipped() / (double) frameDenominator,
                skipPercent,
                (double) report.renderNanos() / (double) frameDenominator / 1_000_000.0D,
                lightHitPercent,
                report.lightHits(),
                report.lightHits() + report.lightMisses()
        );
    }

    public static String formatRow(Report report, Row row) {
        long frameDenominator = Math.max(1L, report.frames());
        double timeShare = percent(row.totalNanos(), report.renderNanos());
        double skipPercent = percent(row.skipped(), row.seen());
        double lightHitPercent = percent(row.lightHits(), row.lightHits() + row.lightMisses());
        return String.format(
                Locale.ROOT,
                "%s | BE/f %.1f | %.3f ms/f | share %.1f%% | skip %.1f%% | Lhit %.1f%% | avg %.1f us | p95 %.1f us",
                row.displayName(),
                (double) row.seen() / (double) frameDenominator,
                (double) row.totalNanos() / (double) frameDenominator / 1_000_000.0D,
                timeShare,
                skipPercent,
                lightHitPercent,
                row.averageMicros(),
                row.p95Micros()
        );
    }

    public static String formatHistogram(long[] histogram) {
        String[] labels = {"<16", "16-32", "32-64", "64-96", "96-128", "128-256", "256+"};
        StringBuilder builder = new StringBuilder("distance: ");
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) {
                builder.append(" | ");
            }
            builder.append(labels[i]).append('=').append(histogram[i]);
        }
        return builder.toString();
    }

    public static int rendererTypeCount() {
        int count = 0;
        for (RendererStats stats : RENDERERS.values()) {
            if (stats.rendered + stats.skipped > 0L) {
                count++;
            }
        }
        return count;
    }

    private static JsonObject histogramToJson(long[] histogram) {
        JsonObject object = new JsonObject();
        object.addProperty("lt16", histogram[0]);
        object.addProperty("16to32", histogram[1]);
        object.addProperty("32to64", histogram[2]);
        object.addProperty("64to96", histogram[3]);
        object.addProperty("96to128", histogram[4]);
        object.addProperty("128to256", histogram[5]);
        object.addProperty("gte256", histogram[6]);
        return object;
    }

    private static double percent(long value, long total) {
        return total <= 0L ? 0.0D : (double) value * 100.0D / (double) total;
    }
}
