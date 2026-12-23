package com.duox.clusterlod.command;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.duox.clusterlod.config.ClusterLodConfig;
import com.duox.clusterlod.config.ConfigManager;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

public final class ClusterLodScan {
    public static final int DEFAULT_RANGE = 32;
    public static final int MIN_RANGE = 1;
    public static final int MAX_RANGE = 512;
    private static final int MAX_ROWS = 20;

    public record Entry(
            String rendererClass,
            String simpleName,
            String blockEntityType,
            int count,
            double nearestDistance,
            boolean blacklisted
    ) {
        public String displayName() {
            return this.simpleName != null && !this.simpleName.isEmpty()
                    ? this.simpleName
                    : this.blockEntityType;
        }

        public String target() {
            return this.rendererClass != null && !this.rendererClass.isEmpty()
                    ? this.rendererClass
                    : this.blockEntityType;
        }
    }

    private static final class Accumulator {
        final String rendererClass;
        final String simpleName;
        final String blockEntityType;
        int count;
        double nearestDistance = Double.MAX_VALUE;
        boolean blacklisted;

        Accumulator(String rendererClass, String simpleName, String blockEntityType, boolean blacklisted) {
            this.rendererClass = rendererClass;
            this.simpleName = simpleName;
            this.blockEntityType = blockEntityType;
            this.blacklisted = blacklisted;
        }
    }

    private static List<Entry> lastEntries = List.of();
    private static int lastRange;

    private ClusterLodScan() {
    }

    public static int lastRange() {
        return lastRange;
    }

    public static void clear() {
        lastEntries = List.of();
        lastRange = 0;
    }

    public static int scan(CommandSourceStack source, int range) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            source.sendFailure(Component.literal("ClusterLOD scan requires a loaded client world."));
            return 0;
        }

        int clampedRange = Math.max(MIN_RANGE, Math.min(MAX_RANGE, range));
        ClusterLodConfig config = ConfigManager.get();
        Map<String, Accumulator> found = new LinkedHashMap<>();
        int total = 0;
        int chunkRadius = (clampedRange + 15) / 16 + 1;
        int centerChunkX = player.blockPosition().getX() >> 4;
        int centerChunkZ = player.blockPosition().getZ() >> 4;
        double playerX = player.getX();
        double playerY = player.getY();
        double playerZ = player.getZ();
        double rangeSq = (double) clampedRange * (double) clampedRange;

        for (int chunkX = centerChunkX - chunkRadius; chunkX <= centerChunkX + chunkRadius; chunkX++) {
            for (int chunkZ = centerChunkZ - chunkRadius; chunkZ <= centerChunkZ + chunkRadius; chunkZ++) {
                LevelChunk chunk = level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                    BlockPos pos = blockEntity.getBlockPos();
                    double dx = playerX - (pos.getX() + 0.5D);
                    double dy = playerY - (pos.getY() + 0.5D);
                    double dz = playerZ - (pos.getZ() + 0.5D);
                    double distanceSq = dx * dx + dy * dy + dz * dz;
                    if (distanceSq > rangeSq) {
                        continue;
                    }

                    total++;
                    BlockEntityRenderer<?> renderer = minecraft.getBlockEntityRenderDispatcher().getRenderer(blockEntity);
                    String rendererClass = renderer != null ? renderer.getClass().getName() : null;
                    String simpleName = renderer != null ? simpleName(renderer.getClass()) : null;
                    String blockEntityType = blockEntityTypeId(blockEntity);
                    boolean blacklisted = ClusterLodConfig.matchesAny(
                            config.blacklist,
                            rendererClass,
                            simpleName,
                            blockEntityType
                    );
                    String key = (rendererClass != null ? rendererClass : "") + "|" + blockEntityType;
                    Accumulator accumulator = found.get(key);
                    if (accumulator == null) {
                        accumulator = new Accumulator(rendererClass, simpleName, blockEntityType, blacklisted);
                        found.put(key, accumulator);
                    }
                    accumulator.count++;
                    accumulator.nearestDistance = Math.min(accumulator.nearestDistance, Math.sqrt(distanceSq));
                }
            }
        }

        List<Entry> entries = new ArrayList<>(found.size());
        for (Accumulator accumulator : found.values()) {
            entries.add(new Entry(
                    accumulator.rendererClass,
                    accumulator.simpleName,
                    accumulator.blockEntityType,
                    accumulator.count,
                    accumulator.nearestDistance == Double.MAX_VALUE ? 0.0D : accumulator.nearestDistance,
                    accumulator.blacklisted
            ));
        }
        entries.sort(Comparator.comparingInt(Entry::count).reversed()
                .thenComparing(Entry::displayName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Entry::blockEntityType, String.CASE_INSENSITIVE_ORDER));
        lastEntries = List.copyOf(entries);
        lastRange = clampedRange;

        int foundTotal = total;
        int foundTypes = entries.size();
        source.sendSuccess(() -> ClusterLodReportFormat.header("Scan results"), false);
        source.sendSuccess(() -> label("Range", clampedRange + " blocks"), false);
        source.sendSuccess(() -> Component.literal("  Found: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(foundTotal)).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" block entities, ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.valueOf(foundTypes)).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" types").withStyle(ChatFormatting.GRAY)), false);
        if (entries.isEmpty()) {
            source.sendSuccess(() -> Component.literal("  No block entities found in range.")
                    .withStyle(ChatFormatting.DARK_GRAY), false);
            return 1;
        }

        int shown = Math.min(entries.size(), MAX_ROWS);
        for (int i = 0; i < shown; i++) {
            Entry entry = entries.get(i);
            MutableComponent row = Component.literal("  " + (i + 1) + ". ")
                    .withStyle(ChatFormatting.DARK_GRAY)
                    .append(Component.literal(entry.displayName()).withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal("  x" + entry.count()).withStyle(ChatFormatting.AQUA))
                    .append(Component.literal("  nearest ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(String.format(Locale.ROOT, "%.1fm", entry.nearestDistance()))
                            .withStyle(ChatFormatting.GRAY))
                    .append(Component.literal("  be=").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(entry.blockEntityType()).withStyle(ChatFormatting.GRAY));
            if (entry.blacklisted()) {
                row.append(Component.literal("  [blacklisted]").withStyle(ChatFormatting.RED));
            }
            source.sendSuccess(() -> row, false);
        }
        if (entries.size() > shown) {
            int hidden = entries.size() - shown;
            source.sendSuccess(() -> Component.literal("  ... and " + hidden + " more type(s).")
                    .withStyle(ChatFormatting.DARK_GRAY), false);
        }
        source.sendSuccess(() -> Component.literal("  Tip: ").withStyle(ChatFormatting.DARK_GRAY)
                .append(Component.literal("/clusterlod blacklist this").withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  or  ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal("/clusterlod blacklist <name>").withStyle(ChatFormatting.AQUA)),
                false);
        return 1;
    }

    public static String resolveBlacklistName(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            return "";
        }
        String matched = null;
        boolean ambiguous = false;
        for (Entry entry : lastEntries) {
            if (!matches(entry, name)) {
                continue;
            }
            String target = entry.target();
            if (matched == null) {
                matched = target;
            } else if (!matched.equalsIgnoreCase(target)) {
                ambiguous = true;
            }
        }
        return matched != null && !ambiguous ? matched : name;
    }

    public static CompletableFuture<Suggestions> suggestBlacklistNames(
            CommandContext<CommandSourceStack> context,
            SuggestionsBuilder builder
    ) {
        String prefix = builder.getRemaining().toLowerCase(Locale.ROOT);
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Entry entry : lastEntries) {
            if (entry.simpleName() != null && !entry.simpleName().isEmpty()) {
                names.add(entry.simpleName());
            }
            if (entry.rendererClass() != null && !entry.rendererClass().isEmpty()) {
                names.add(entry.rendererClass());
            }
            if (entry.blockEntityType() != null && !entry.blockEntityType().isEmpty()) {
                names.add(entry.blockEntityType());
            }
        }
        for (String name : names) {
            if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                builder.suggest(name);
            }
        }
        return builder.buildFuture();
    }

    private static boolean matches(Entry entry, String name) {
        if (entry.simpleName() != null && name.equalsIgnoreCase(entry.simpleName())) {
            return true;
        }
        if (entry.blockEntityType() != null && name.equalsIgnoreCase(entry.blockEntityType())) {
            return true;
        }
        return entry.rendererClass() != null && name.equalsIgnoreCase(entry.rendererClass());
    }

    private static String simpleName(Class<?> type) {
        String simple = type.getSimpleName();
        if (simple == null || simple.isEmpty()) {
            String name = type.getName();
            int dot = name.lastIndexOf('.');
            simple = dot >= 0 ? name.substring(dot + 1) : name;
        }
        return simple;
    }

    private static String blockEntityTypeId(BlockEntity blockEntity) {
        ResourceLocation key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType());
        return key != null ? key.toString() : "unregistered";
    }

    private static Component label(String name, String value) {
        return Component.literal("  " + name + ": ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(value).withStyle(ChatFormatting.WHITE));
    }
}
