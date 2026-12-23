package com.duox.clusterlod.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import com.duox.clusterlod.adapter.AdapterRegistry;
import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.config.ClusterLodConfig;
import com.duox.clusterlod.config.ClusterLodProfiles;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.runtime.FrameContext;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class ClusterLodCommands {
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private ClusterLodCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("clusterlod")
                .then(Commands.literal("report").executes(context -> report(context.getSource())))
                .then(Commands.literal("status").executes(context -> status(context.getSource())))
                .then(Commands.literal("reset").executes(context -> reset(context.getSource())))
                .then(Commands.literal("reload").executes(context -> reload(context.getSource())))
                .then(Commands.literal("profile")
                        .executes(context -> profileStatus(context.getSource()))
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    for (String name : ClusterLodProfiles.names()) {
                                        builder.suggest(name);
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(context -> profile(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "mode")))))
                .then(Commands.literal("bench")
                        .executes(context -> ClusterLodBench.start(context.getSource(), ""))
                        .then(Commands.argument("args", StringArgumentType.greedyString())
                                .suggests(ClusterLodBench::suggest)
                                .executes(context -> ClusterLodBench.start(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "args")))))
                .then(Commands.literal("dump").executes(context -> dump(context.getSource()))));
    }

    private static int report(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        Atlas.Report report = Atlas.report(config.reportRows);
        send(source, Atlas.formatSummary(report));
        if (report.rows().isEmpty()) {
            send(source, "No block-entity render samples yet.");
            return 1;
        }
        send(source, "Type | BE/f | ms/f | time share | skip | light hit | avg | p95");
        for (Atlas.Row row : report.rows()) {
            send(source, Atlas.formatRow(report, row));
        }
        send(source, Atlas.formatHistogram(report.distanceHistogram()));
        return 1;
    }

    private static int status(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        String lightState = LightCache.yieldsToRenderPulse()
                ? "yielded to RenderPulse"
                : (config.lightCache.enabled ? "enabled" : "disabled");
        send(source, "ClusterLOD status: " + (config.enabled ? "enabled" : "disabled")
                + " | gate=" + config.gate.enabled + " (" + config.gate.mode + ", D1=" + config.gate.fullDistance
                + ", D2=" + config.gate.skipDistance + ")"
                + " | light=" + lightState + " (" + LightCache.size() + "/" + LightCache.capacity() + ")"
                + " | mesh=" + config.mesh.enabled + " | anim=" + config.animation.enabled + " | item=" + config.item.enabled);
        send(source, "Atlas: types=" + Atlas.rendererTypeCount()
                + " | adapters=" + AdapterRegistry.count()
                + " | whitelist=" + config.whitelist.size()
                + " | blacklist=" + config.blacklist.size()
                + " | autoTypes=" + config.autoGenerateTypes);
        send(source, "Light cache: hits=" + LightCache.hits()
                + " misses=" + LightCache.misses()
                + " invalidations=" + LightCache.invalidations()
                + " frame=" + FrameContext.frameId());
        return 1;
    }

    private static int reset(CommandSourceStack source) {
        Atlas.reset();
        LightCache.resetStats();
        send(source, "ClusterLOD atlas and light-cache statistics reset.");
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        ConfigManager.reload();
        ClusterLodConfig config = ConfigManager.get();
        LightCache.configure(config.lightCache.capacity);
        LightCache.onDimensionChanged();
        send(source, "ClusterLOD config reloaded: enabled=" + config.enabled
                + ", D1=" + config.gate.fullDistance
                + ", D2=" + config.gate.skipDistance
                + ", lightCache=" + config.lightCache.enabled);
        return 1;
    }

    private static int profileStatus(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        send(source, "ClusterLOD profiles: off, light, medium, high, ultra");
        send(source, "Usage: /clusterlod profile <off|light|medium|high|ultra>");
        send(source, "Current: mode=" + config.gate.mode
                + ", D1=" + config.gate.fullDistance
                + ", D2=" + config.gate.skipDistance
                + ", minPx=" + config.gate.minScreenPixels
                + ", budget=" + config.gate.defaultBudget
                + ", blacklist=" + config.blacklist.size());
        return 1;
    }

    private static int profile(CommandSourceStack source, String name) {
        ClusterLodProfiles.Profile profile = ClusterLodProfiles.Profile.parse(name);
        if (profile == null) {
            source.sendFailure(Component.literal("Unknown ClusterLOD profile '" + name
                    + "'. Use off, light, medium, high, ultra."));
            return 0;
        }
        ConfigManager.applyProfile(profile);
        ClusterLodConfig config = ConfigManager.get();
        LightCache.configure(config.lightCache.capacity);
        LightCache.onDimensionChanged();
        send(source, "ClusterLOD profile applied: " + profile.id()
                + " | mode=" + config.gate.mode
                + ", D1=" + config.gate.fullDistance
                + ", D2=" + config.gate.skipDistance
                + ", minPx=" + config.gate.minScreenPixels
                + ", budget=" + config.gate.defaultBudget
                + ", blacklist=" + config.blacklist.size()
                + ", lightCache=" + config.lightCache.enabled
                + " (" + config.lightCache.capacity + "/" + config.lightCache.ttlTicks + "t)");
        return 1;
    }

    private static int dump(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        Atlas.Report report = Atlas.report(Integer.MAX_VALUE);
        JsonObject root = new JsonObject();
        root.addProperty("mod", "ClusterLOD");
        root.addProperty("generatedAt", Instant.now().toString());
        root.add("config", GSON.toJsonTree(config));
        root.add("atlas", Atlas.toJson(report));

        JsonObject lightCache = new JsonObject();
        lightCache.addProperty("hits", LightCache.hits());
        lightCache.addProperty("misses", LightCache.misses());
        lightCache.addProperty("invalidations", LightCache.invalidations());
        lightCache.addProperty("size", LightCache.size());
        lightCache.addProperty("capacity", LightCache.capacity());
        root.add("lightCache", lightCache);

        Path path = ConfigManager.reportPath();
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
            ConfigManager.flushNow();
            send(source, "ClusterLOD report written to " + path);
        } catch (IOException exception) {
            source.sendFailure(Component.literal("Failed to write ClusterLOD report: " + exception.getMessage()));
        }
        return 1;
    }

    private static void send(CommandSourceStack source, String line) {
        source.sendSuccess(() -> Component.literal(line), false);
    }
}
