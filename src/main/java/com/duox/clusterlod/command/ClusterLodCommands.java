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
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.ChatFormatting;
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
                .then(Commands.literal("scan")
                        .executes(context -> ClusterLodScan.scan(
                                context.getSource(),
                                ClusterLodScan.DEFAULT_RANGE))
                        .then(Commands.literal("-r")
                                .then(Commands.argument("range", IntegerArgumentType.integer(
                                                ClusterLodScan.MIN_RANGE,
                                                ClusterLodScan.MAX_RANGE))
                                        .executes(context -> ClusterLodScan.scan(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "range")))))
                        .then(Commands.argument("range", IntegerArgumentType.integer(
                                        ClusterLodScan.MIN_RANGE,
                                        ClusterLodScan.MAX_RANGE))
                                .executes(context -> ClusterLodScan.scan(
                                        context.getSource(),
                                        IntegerArgumentType.getInteger(context, "range")))))
                .then(Commands.literal("blacklist")
                        .executes(context -> ClusterLodBlacklist.help(context.getSource()))
                        .then(Commands.literal("this")
                                .executes(context -> ClusterLodBlacklist.startThis(context.getSource())))
                        .then(Commands.literal("y")
                                .executes(context -> ClusterLodBlacklist.confirm(context.getSource())))
                        .then(Commands.literal("yes")
                                .executes(context -> ClusterLodBlacklist.confirm(context.getSource())))
                        .then(Commands.literal("confirm")
                                .executes(context -> ClusterLodBlacklist.confirm(context.getSource())))
                        .then(Commands.literal("n")
                                .executes(context -> ClusterLodBlacklist.cancel(context.getSource())))
                        .then(Commands.literal("no")
                                .executes(context -> ClusterLodBlacklist.cancel(context.getSource())))
                        .then(Commands.literal("cancel")
                                .executes(context -> ClusterLodBlacklist.cancel(context.getSource())))
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                .suggests(ClusterLodScan::suggestBlacklistNames)
                                .executes(context -> ClusterLodBlacklist.addByName(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "name")))))
                .then(Commands.literal("dump").executes(context -> dump(context.getSource()))));
    }

    private static int report(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        Atlas.Report report = Atlas.report(config.reportRows);
        send(source, ClusterLodReportFormat.header("Report"));
        for (Component line : ClusterLodReportFormat.summary(report)) {
            send(source, line);
        }
        if (report.rows().isEmpty()) {
            send(source, Component.literal("  No block-entity render samples yet.")
                    .withStyle(ChatFormatting.DARK_GRAY));
            return 1;
        }
        send(source, Component.literal("  Top renderers:").withStyle(ChatFormatting.GRAY));
        for (Component line : ClusterLodReportFormat.rows(report)) {
            send(source, line);
        }
        return 1;
    }

    private static int status(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        String lightState = LightCache.yieldsToRenderPulse()
                ? "yielded to RenderPulse"
                : (config.lightCache.enabled ? "enabled" : "disabled");
        ChatFormatting lightColor = LightCache.yieldsToRenderPulse()
                ? ChatFormatting.YELLOW
                : (config.lightCache.enabled ? ChatFormatting.GREEN : ChatFormatting.RED);
        send(source, ClusterLodReportFormat.header("Status"));
        send(source, Component.literal("  Mod:     ").withStyle(ChatFormatting.GRAY)
                .append(ClusterLodReportFormat.state(config.enabled)));
        send(source, Component.literal("  Gate:    ").withStyle(ChatFormatting.GRAY)
                .append(ClusterLodReportFormat.state(config.gate.enabled))
                .append(Component.literal("  " + config.gate.mode
                        + "  D1=" + ClusterLodReportFormat.number(config.gate.fullDistance)
                        + "  D2=" + ClusterLodReportFormat.number(config.gate.skipDistance))
                        .withStyle(ChatFormatting.GRAY)));
        send(source, Component.literal("  Light:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(lightState).withStyle(lightColor))
                .append(Component.literal("  " + LightCache.size() + "/" + LightCache.capacity())
                        .withStyle(ChatFormatting.GRAY)));
        send(source, Component.literal("  Modules: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("mesh=" + config.mesh.enabled
                        + "  anim=" + config.animation.enabled
                        + "  item=" + config.item.enabled).withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Atlas:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(Atlas.rendererTypeCount() + " types, "
                        + AdapterRegistry.count() + " adapters").withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Lists:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("whitelist=" + config.whitelist.size()
                        + "  blacklist=" + config.blacklist.size()
                        + "  autoTypes=" + config.autoGenerateTypes).withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Cache:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("hits=" + LightCache.hits()
                        + "  misses=" + LightCache.misses()
                        + "  invalidations=" + LightCache.invalidations()).withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("           frame=" + FrameContext.frameId())
                .withStyle(ChatFormatting.DARK_GRAY));
        return 1;
    }

    private static int reset(CommandSourceStack source) {
        Atlas.reset();
        LightCache.resetStats();
        send(source, ClusterLodReportFormat.header("Reset"));
        send(source, Component.literal("  Atlas and light-cache statistics cleared.")
                .withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        ConfigManager.reload();
        ClusterLodConfig config = ConfigManager.get();
        LightCache.configure(config.lightCache.capacity);
        LightCache.onDimensionChanged();
        send(source, ClusterLodReportFormat.header("Config reloaded"));
        send(source, Component.literal("  Mod:    ").withStyle(ChatFormatting.GRAY)
                .append(ClusterLodReportFormat.state(config.enabled)));
        send(source, Component.literal("  Gate:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("D1=" + ClusterLodReportFormat.number(config.gate.fullDistance)
                        + "  D2=" + ClusterLodReportFormat.number(config.gate.skipDistance))
                        .withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Light:  ").withStyle(ChatFormatting.GRAY)
                .append(ClusterLodReportFormat.state(config.lightCache.enabled)));
        return 1;
    }

    private static int profileStatus(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        send(source, ClusterLodReportFormat.header("Profiles"));
        send(source, Component.literal("  Available: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.join(", ", ClusterLodProfiles.names()))
                        .withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Usage:     ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("/clusterlod profile <mode>").withStyle(ChatFormatting.AQUA)));
        send(source, Component.literal("  Current:").withStyle(ChatFormatting.GRAY));
        send(source, Component.literal("    Mode:      ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(config.gate.mode).withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("    Distance:  ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("D1=" + ClusterLodReportFormat.number(config.gate.fullDistance)
                        + "  D2=" + ClusterLodReportFormat.number(config.gate.skipDistance))
                        .withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("    Min px:    ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(ClusterLodReportFormat.number(config.gate.minScreenPixels))
                        .withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("    Budget:    ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(config.gate.defaultBudget))
                        .withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("    Blacklist: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(config.blacklist.size() + " entries")
                        .withStyle(ChatFormatting.WHITE)));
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
        send(source, ClusterLodReportFormat.header("Profile applied: " + profile.id()));
        send(source, Component.literal("  Gate:      ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(config.gate.mode
                        + "  D1=" + ClusterLodReportFormat.number(config.gate.fullDistance)
                        + "  D2=" + ClusterLodReportFormat.number(config.gate.skipDistance)
                        + "  minPx=" + ClusterLodReportFormat.number(config.gate.minScreenPixels)
                        + "  budget=" + config.gate.defaultBudget).withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Blacklist: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(config.blacklist.size() + " entries")
                        .withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Light:     ").withStyle(ChatFormatting.GRAY)
                .append(ClusterLodReportFormat.state(config.lightCache.enabled))
                .append(Component.literal("  " + config.lightCache.capacity + " capacity  "
                        + config.lightCache.ttlTicks + "t TTL").withStyle(ChatFormatting.GRAY)));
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
            send(source, ClusterLodReportFormat.header("Report written"));
            send(source, Component.literal("  Path: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(path.toString()).withStyle(ChatFormatting.WHITE)));
        } catch (IOException exception) {
            source.sendFailure(Component.literal("Failed to write ClusterLOD report: " + exception.getMessage()));
        }
        return 1;
    }

    private static void send(CommandSourceStack source, Component component) {
        source.sendSuccess(() -> component, false);
    }
}
