package com.duox.clusterlod.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.config.ClusterLodConfig;
import com.duox.clusterlod.config.ClusterLodProfiles;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.light.LightCache;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

public final class ClusterLodBench {
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private static final int DEFAULT_SECONDS = 10;
    private static final int MIN_SECONDS = 1;
    private static final int MAX_SECONDS = 300;
    private static final int WARMUP_TICKS = 20;

    private record Result(ClusterLodProfiles.Profile profile, long elapsedNanos, Atlas.Report report, JsonObject config) {
    }

    private static boolean running;
    private static CommandSourceStack activeSource;
    private static List<ClusterLodProfiles.Profile> activeProfiles;
    private static int activeIndex;
    private static int activeSeconds;
    private static boolean activeAdvanced;
    private static int warmupTicksLeft;
    private static long measureStartNanos;
    private static ClusterLodConfig snapshot;
    private static final List<Result> RESULTS = new ArrayList<>();

    private ClusterLodBench() {
    }

    public static boolean isRunning() {
        return running;
    }

    public static int start(CommandSourceStack source, String rawArgs) {
        if (running) {
            source.sendFailure(Component.literal("ClusterLOD bench is already running."));
            return 0;
        }
        List<ClusterLodProfiles.Profile> profiles = new ArrayList<>();
        int seconds = DEFAULT_SECONDS;
        boolean advanced = false;
        String trimmed = rawArgs == null ? "" : rawArgs.trim();
        if (!trimmed.isEmpty()) {
            String[] tokens = trimmed.split("\\s+");
            for (int i = 0; i < tokens.length; i++) {
                String token = tokens[i];
                String lower = token.toLowerCase(Locale.ROOT);
                if ("-t".equals(lower)) {
                    if (i + 1 >= tokens.length) {
                        return fail(source, "Missing seconds after -t.");
                    }
                    i++;
                    try {
                        seconds = Integer.parseInt(tokens[i]);
                    } catch (NumberFormatException exception) {
                        return fail(source, "Invalid seconds '" + tokens[i] + "' for -t.");
                    }
                    if (seconds < MIN_SECONDS || seconds > MAX_SECONDS) {
                        return fail(source, "Seconds must be between " + MIN_SECONDS + " and " + MAX_SECONDS + ".");
                    }
                } else if ("-simple".equals(lower) || "simple".equals(lower)) {
                    advanced = false;
                } else if ("-advanced".equals(lower) || "advanced".equals(lower)) {
                    advanced = true;
                } else {
                    ClusterLodProfiles.Profile profile = ClusterLodProfiles.Profile.parse(token);
                    if (profile == null) {
                        return fail(source, "Unknown ClusterLOD profile or option '" + token
                                + "'. Usage: /clusterlod bench [profile...] [-t seconds] [-simple|-advanced]");
                    }
                    if (!profiles.contains(profile)) {
                        profiles.add(profile);
                    }
                }
            }
        }
        if (profiles.isEmpty()) {
            for (String name : ClusterLodProfiles.names()) {
                ClusterLodProfiles.Profile profile = ClusterLodProfiles.Profile.parse(name);
                if (profile != null) {
                    profiles.add(profile);
                }
            }
        }

        running = true;
        activeSource = source;
        activeProfiles = profiles;
        activeIndex = 0;
        activeSeconds = seconds;
        activeAdvanced = advanced;
        RESULTS.clear();
        snapshot = ConfigManager.snapshotConfig();
        ConfigManager.setPersistenceSuppressed(true);
        send(ClusterLodReportFormat.header("Bench started"));
        send(Component.literal("  Profiles: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.join(", ", profiles.stream()
                        .map(ClusterLodProfiles.Profile::id)
                        .toList())).withStyle(ChatFormatting.WHITE)));
        send(Component.literal("  Duration: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(seconds + "s each").withStyle(ChatFormatting.WHITE)));
        send(Component.literal("  Mode:     ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(advanced ? "advanced" : "simple").withStyle(ChatFormatting.WHITE)));
        send(Component.literal("  Config will be restored afterwards.").withStyle(ChatFormatting.DARK_GRAY));
        beginProfile();
        return 1;
    }

    private static void beginProfile() {
        ClusterLodProfiles.Profile profile = activeProfiles.get(activeIndex);
        ConfigManager.applyTransientProfile(profile);
        ClusterLodConfig config = ConfigManager.get();
        LightCache.configure(config.lightCache.capacity);
        LightCache.onDimensionChanged();
        warmupTicksLeft = WARMUP_TICKS;
        measureStartNanos = 0L;
        send(Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal("Bench " + (activeIndex + 1) + "/" + activeProfiles.size()
                        + ": " + profile.id()).withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  warming up...").withStyle(ChatFormatting.GRAY)));
    }

    public static void tick() {
        if (!running) {
            return;
        }
        if (warmupTicksLeft > 0) {
            warmupTicksLeft--;
            if (warmupTicksLeft == 0) {
                Atlas.reset();
                LightCache.resetStats();
                measureStartNanos = System.nanoTime();
            }
            return;
        }
        if (measureStartNanos == 0L) {
            return;
        }
        long elapsedNanos = System.nanoTime() - measureStartNanos;
        if (elapsedNanos < activeSeconds * 1_000_000_000L) {
            return;
        }
        finishProfile(elapsedNanos);
    }

    private static void finishProfile(long elapsedNanos) {
        ClusterLodProfiles.Profile profile = activeProfiles.get(activeIndex);
        ClusterLodConfig benchConfig = ConfigManager.get();
        Atlas.Report fullReport = Atlas.report(Integer.MAX_VALUE);
        RESULTS.add(new Result(profile, elapsedNanos, fullReport, GSON.toJsonTree(benchConfig).getAsJsonObject()));

        sendResult(profile.id(), elapsedNanos, fullReport);
        if (activeAdvanced) {
            Atlas.Report chatReport = Atlas.report(benchConfig.reportRows);
            if (!chatReport.rows().isEmpty()) {
                send(Component.literal("  Top renderers:").withStyle(ChatFormatting.GRAY));
                for (Component line : ClusterLodReportFormat.rows(chatReport)) {
                    send(line);
                }
            }
            for (Component line : ClusterLodReportFormat.distance(fullReport.distanceHistogram())) {
                send(line);
            }
        }

        activeIndex++;
        if (activeIndex >= activeProfiles.size()) {
            finish();
        } else {
            beginProfile();
        }
    }

    private static void sendResult(String name, long elapsedNanos, Atlas.Report report) {
        long frames = report.frames();
        double elapsedMs = elapsedNanos / 1_000_000.0D;
        double avgFrameMs = frames > 0 ? elapsedMs / frames : 0.0D;
        double fps = elapsedMs > 0.0D ? frames * 1000.0D / elapsedMs : 0.0D;
        double skipPercent = report.candidates() > 0
                ? report.skipped() * 100.0D / report.candidates()
                : 0.0D;
        long lightLookups = report.lightHits() + report.lightMisses();
        double lightHitPercent = lightLookups > 0
                ? report.lightHits() * 100.0D / lightLookups
                : 0.0D;
        double bePerFrame = frames > 0 ? (double) report.candidates() / frames : 0.0D;
        double berMsPerFrame = frames > 0 ? (double) report.renderNanos() / frames / 1_000_000.0D : 0.0D;
        send(ClusterLodReportFormat.header("Bench result: " + name));
        send(Component.literal("  Frames:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(frames)).withStyle(ChatFormatting.WHITE))
                .append(Component.literal("  FPS: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f", fps))
                        .withStyle(ChatFormatting.AQUA))
                .append(Component.literal(String.format(Locale.ROOT, "  (%.2f ms/frame)", avgFrameMs))
                        .withStyle(ChatFormatting.GRAY)));
        send(Component.literal("  BE/f:     ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.format(Locale.ROOT, "%.1f", bePerFrame))
                        .withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  skip: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f%%", skipPercent))
                        .withStyle(ChatFormatting.AQUA)));
        send(Component.literal("  BER:      ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.format(Locale.ROOT, "%.3f ms/f", berMsPerFrame))
                        .withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  lightHit: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f%% (%d/%d)",
                        lightHitPercent, report.lightHits(), lightLookups)).withStyle(ChatFormatting.AQUA)));
    }

    private static void finish() {
        if (activeAdvanced) {
            writeReport();
        }
        restoreSnapshot();
        send(ClusterLodReportFormat.header("Bench done"));
        send(Component.literal("  Config restored.").withStyle(ChatFormatting.GRAY));
        running = false;
        activeSource = null;
        activeProfiles = null;
    }

    public static void cancel() {
        if (!running) {
            return;
        }
        restoreSnapshot();
        running = false;
        activeSource = null;
        activeProfiles = null;
        warmupTicksLeft = 0;
        measureStartNanos = 0L;
    }

    private static void restoreSnapshot() {
        if (snapshot != null) {
            ConfigManager.restoreConfig(snapshot);
            LightCache.configure(ConfigManager.get().lightCache.capacity);
            LightCache.onDimensionChanged();
            snapshot = null;
        }
        ConfigManager.setPersistenceSuppressed(false);
    }

    private static void writeReport() {
        JsonObject root = new JsonObject();
        root.addProperty("mod", "ClusterLOD");
        root.addProperty("generatedAt", Instant.now().toString());
        root.addProperty("seconds", activeSeconds);
        JsonArray profiles = new JsonArray();
        for (Result result : RESULTS) {
            JsonObject item = new JsonObject();
            item.addProperty("profile", result.profile().id());
            item.addProperty("elapsedMs", result.elapsedNanos() / 1_000_000.0D);
            long frames = result.report().frames();
            double elapsedMs = result.elapsedNanos() / 1_000_000.0D;
            item.addProperty("frames", frames);
            item.addProperty("fps", elapsedMs > 0.0D ? frames * 1000.0D / elapsedMs : 0.0D);
            item.addProperty("avgFrameMs", frames > 0 ? elapsedMs / frames : 0.0D);
            item.add("report", Atlas.toJson(result.report()));
            item.add("config", result.config());
            profiles.add(item);
        }
        root.add("profiles", profiles);
        Path path = ConfigManager.benchPath();
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
            send(ClusterLodReportFormat.header("Bench report written"));
            send(Component.literal("  Path: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(path.toString()).withStyle(ChatFormatting.WHITE)));
        } catch (IOException exception) {
            send(Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                    .append(Component.literal("Failed to write bench report: " + exception.getMessage())
                            .withStyle(ChatFormatting.RED)));
        }
    }

    public static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining();
        int lastSpace = remaining.lastIndexOf(' ');
        String prefix = (lastSpace >= 0 ? remaining.substring(lastSpace + 1) : remaining).toLowerCase(Locale.ROOT);
        String used = lastSpace >= 0 ? remaining.substring(0, lastSpace) : "";
        SuggestionsBuilder offset = builder.createOffset(builder.getStart() + (lastSpace >= 0 ? lastSpace + 1 : 0));
        for (String name : ClusterLodProfiles.names()) {
            if (name.startsWith(prefix) && !containsToken(used, name)) {
                offset.suggest(name);
            }
        }
        for (String option : List.of("-t", "-simple", "-advanced")) {
            if (option.startsWith(prefix) && !containsToken(used, option)) {
                offset.suggest(option);
            }
        }
        return offset.buildFuture();
    }

    private static boolean containsToken(String text, String token) {
        if (text.isEmpty()) {
            return false;
        }
        for (String part : text.split("\\s+")) {
            if (part.equalsIgnoreCase(token)) {
                return true;
            }
        }
        return false;
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }

    private static void send(Component component) {
        CommandSourceStack source = activeSource;
        if (source != null) {
            source.sendSuccess(() -> component, false);
        }
    }
}
