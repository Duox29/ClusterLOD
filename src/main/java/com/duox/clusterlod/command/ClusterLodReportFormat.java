package com.duox.clusterlod.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.duox.clusterlod.atlas.Atlas;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

final class ClusterLodReportFormat {
    private ClusterLodReportFormat() {
    }

    static Component header(String title) {
        return Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal(title).withStyle(ChatFormatting.AQUA));
    }

    static Component state(boolean enabled) {
        return Component.literal(enabled ? "enabled" : "disabled")
                .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    static String number(double value) {
        return value == Math.rint(value)
                ? String.valueOf((long) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    static List<Component> summary(Atlas.Report report) {
        List<Component> lines = new ArrayList<>();
        long frames = report.frames();
        double frameDenominator = Math.max(1L, frames);
        double bePerFrame = report.candidates() / frameDenominator;
        double skipPerFrame = report.skipped() / frameDenominator;
        double skipPercent = report.candidates() > 0
                ? report.skipped() * 100.0D / report.candidates()
                : 0.0D;
        double berMsPerFrame = report.renderNanos() / frameDenominator / 1_000_000.0D;
        long lightLookups = report.lightHits() + report.lightMisses();
        double lightHitPercent = lightLookups > 0
                ? report.lightHits() * 100.0D / lightLookups
                : 0.0D;
        lines.add(Component.literal("  Frames:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(frames)).withStyle(ChatFormatting.WHITE))
                .append(Component.literal("  BE/f: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f", bePerFrame))
                        .withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  skip/f: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f (%.1f%%)", skipPerFrame, skipPercent))
                        .withStyle(ChatFormatting.AQUA)));
        lines.add(Component.literal("  BER:      ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.format(Locale.ROOT, "%.3f ms/f", berMsPerFrame))
                        .withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  lightHit: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f%% (%d/%d)",
                        lightHitPercent, report.lightHits(), lightLookups)).withStyle(ChatFormatting.AQUA)));
        lines.addAll(distance(report.distanceHistogram()));
        return lines;
    }

    static List<Component> distance(long[] histogram) {
        return List.of(
                distanceLine("  Distance: ", histogram, 0, 4),
                distanceLine("            ", histogram, 4, 7)
        );
    }

    static List<Component> rows(Atlas.Report report) {
        List<Component> lines = new ArrayList<>();
        double frameDenominator = Math.max(1L, report.frames());
        for (int i = 0; i < report.rows().size(); i++) {
            Atlas.Row row = report.rows().get(i);
            double rowBePerFrame = row.seen() / frameDenominator;
            double rowMsPerFrame = row.totalNanos() / frameDenominator / 1_000_000.0D;
            double timeShare = report.renderNanos() > 0
                    ? row.totalNanos() * 100.0D / report.renderNanos()
                    : 0.0D;
            double rowSkipPercent = row.seen() > 0 ? row.skipped() * 100.0D / row.seen() : 0.0D;
            long rowLightLookups = row.lightHits() + row.lightMisses();
            double rowLightHitPercent = rowLightLookups > 0
                    ? row.lightHits() * 100.0D / rowLightLookups
                    : 0.0D;
            lines.add(Component.literal(String.format(Locale.ROOT, "  %2d. ", i + 1))
                    .withStyle(ChatFormatting.DARK_GRAY)
                    .append(Component.literal(row.displayName()).withStyle(ChatFormatting.YELLOW)));
            lines.add(Component.literal(String.format(
                    Locale.ROOT,
                    "      BE/f=%.1f  ms/f=%.3f  skip=%.1f%%  share=%.1f%%",
                    rowBePerFrame,
                    rowMsPerFrame,
                    rowSkipPercent,
                    timeShare)).withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal(String.format(
                    Locale.ROOT,
                    "      Lhit=%.1f%%  avg=%.1f us  p95=%.1f us",
                    rowLightHitPercent,
                    row.averageMicros(),
                    row.p95Micros())).withStyle(ChatFormatting.GRAY));
        }
        return lines;
    }

    private static Component distanceLine(String prefix, long[] histogram, int from, int to) {
        String[] labels = {"<16", "16-32", "32-64", "64-96", "96-128", "128-256", "256+"};
        MutableComponent line = Component.literal(prefix).withStyle(ChatFormatting.GRAY);
        for (int i = from; i < to; i++) {
            if (i > from) {
                line.append(Component.literal("  ").withStyle(ChatFormatting.DARK_GRAY));
            }
            line.append(Component.literal(labels[i] + "=").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(String.valueOf(histogram[i])).withStyle(ChatFormatting.WHITE));
        }
        return line;
    }
}
