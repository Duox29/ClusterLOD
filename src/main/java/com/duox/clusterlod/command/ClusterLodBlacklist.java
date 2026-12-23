package com.duox.clusterlod.command;

import java.util.Locale;

import com.duox.clusterlod.config.ClusterLodConfig;
import com.duox.clusterlod.config.ConfigManager;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class ClusterLodBlacklist {
    private static final int CONFIRM_TICKS = 20 * 30;
    private static final double MIN_RAYCAST_DISTANCE = 64.0D;
    private static final int MAX_LISTED_ENTRIES = 20;

    private record Pending(String entry, String displayName, String blockEntityType, BlockPos pos) {
    }

    private static Pending pending;
    private static int pendingTicksLeft;

    private ClusterLodBlacklist() {
    }

    public static void tick() {
        if (pending == null) {
            return;
        }
        if (--pendingTicksLeft <= 0) {
            pending = null;
        }
    }

    public static void clear() {
        pending = null;
        pendingTicksLeft = 0;
    }

    public static int help(CommandSourceStack source) {
        ClusterLodConfig config = ConfigManager.get();
        send(source, ClusterLodReportFormat.header("Blacklist"));
        send(source, Component.literal("  /clusterlod blacklist this").withStyle(ChatFormatting.AQUA)
                .append(Component.literal("  - select the block you are looking at (confirm y/n)")
                        .withStyle(ChatFormatting.GRAY)));
        send(source, Component.literal("  /clusterlod blacklist <name>").withStyle(ChatFormatting.AQUA)
                .append(Component.literal("  - blacklist by name from /clusterlod scan")
                        .withStyle(ChatFormatting.GRAY)));
        send(source, Component.literal("  /clusterlod blacklist y | n").withStyle(ChatFormatting.AQUA)
                .append(Component.literal("  - confirm or cancel pending selection")
                        .withStyle(ChatFormatting.GRAY)));
        if (pending != null) {
            send(source, Component.literal("  Pending: ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(pending.displayName()).withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" (" + pending.entry() + ") at " + formatPos(pending.pos()))
                            .withStyle(ChatFormatting.GRAY)));
        }
        if (config.blacklist.isEmpty()) {
            send(source, Component.literal("  Blacklist: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal("(empty)").withStyle(ChatFormatting.DARK_GRAY)));
        } else {
            send(source, Component.literal("  Blacklist: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(config.blacklist.size() + " entries").withStyle(ChatFormatting.WHITE)));
            int shown = Math.min(config.blacklist.size(), MAX_LISTED_ENTRIES);
            for (int i = 0; i < shown; i++) {
                String entry = config.blacklist.get(i);
                send(source, Component.literal("    - ").withStyle(ChatFormatting.DARK_GRAY)
                        .append(Component.literal(entry).withStyle(ChatFormatting.GRAY)));
            }
            if (config.blacklist.size() > shown) {
                int hidden = config.blacklist.size() - shown;
                send(source, Component.literal("    ... and " + hidden + " more").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        return 1;
    }

    public static int startThis(CommandSourceStack source) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            source.sendFailure(Component.literal("ClusterLOD blacklist requires a loaded client world."));
            return 0;
        }

        double distance = Math.max(MIN_RAYCAST_DISTANCE, ClusterLodScan.lastRange());
        HitResult hit = player.pick(distance, 0.0F, false);
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            source.sendFailure(Component.literal("No block in sight (raycast " + (int) distance + " blocks)."));
            return 0;
        }

        BlockPos pos = blockHit.getBlockPos();
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            source.sendFailure(Component.literal("Target block at " + formatPos(pos) + " is not a block entity."));
            return 0;
        }

        BlockEntityRenderer<?> renderer = minecraft.getBlockEntityRenderDispatcher().getRenderer(blockEntity);
        String rendererClass = renderer != null ? renderer.getClass().getName() : null;
        String simpleName = renderer != null ? simpleName(renderer.getClass()) : null;
        String blockEntityType = blockEntityTypeId(blockEntity);
        String entry = rendererClass != null && !rendererClass.isEmpty() ? rendererClass : blockEntityType;
        String displayName = simpleName != null && !simpleName.isEmpty() ? simpleName : blockEntityType;

        ClusterLodConfig config = ConfigManager.get();
        if (ClusterLodConfig.matchesAny(config.blacklist, rendererClass, simpleName, blockEntityType)) {
            source.sendFailure(Component.literal("Already blacklisted: " + displayName + " (" + blockEntityType + ")"));
            return 0;
        }

        pending = new Pending(entry, displayName, blockEntityType, pos.immutable());
        pendingTicksLeft = CONFIRM_TICKS;

        send(source, ClusterLodReportFormat.header("Confirm blacklist"));
        send(source, Component.literal("  Block: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(displayName).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(" (" + blockEntityType + ")").withStyle(ChatFormatting.GRAY)));
        send(source, Component.literal("  Class: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(entry).withStyle(ChatFormatting.WHITE)));
        send(source, Component.literal("  Pos:   ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(formatPos(pos)).withStyle(ChatFormatting.WHITE)));
        MutableComponent actions = Component.literal("  Confirm? ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("[Yes]")
                        .withStyle(style -> style
                                .withColor(ChatFormatting.GREEN)
                                .withClickEvent(new ClickEvent(
                                        ClickEvent.Action.RUN_COMMAND,
                                        "/clusterlod blacklist y"))
                                .withHoverEvent(new HoverEvent(
                                        HoverEvent.Action.SHOW_TEXT,
                                        Component.literal("Confirm blacklist")))))
                .append(Component.literal(" "))
                .append(Component.literal("[No]")
                        .withStyle(style -> style
                                .withColor(ChatFormatting.RED)
                                .withClickEvent(new ClickEvent(
                                        ClickEvent.Action.RUN_COMMAND,
                                        "/clusterlod blacklist n"))
                                .withHoverEvent(new HoverEvent(
                                        HoverEvent.Action.SHOW_TEXT,
                                        Component.literal("Cancel")))))
                .append(Component.literal("  or type y / n in chat").withStyle(ChatFormatting.DARK_GRAY));
        send(source, actions);
        return 1;
    }

    public static int confirm(CommandSourceStack source) {
        if (pending == null) {
            source.sendFailure(Component.literal(
                    "No pending blacklist confirmation. Use /clusterlod blacklist this first."));
            return 0;
        }
        Pending current = pending;
        pending = null;
        pendingTicksLeft = 0;
        boolean added = ConfigManager.addBlacklistEntry(current.entry());
        if (added) {
            send(source, success("Blacklisted " + current.displayName() + " (" + current.entry() + "). "
                    + "Total: " + ConfigManager.get().blacklist.size()));
        } else {
            source.sendFailure(Component.literal("Already blacklisted: " + current.entry()));
        }
        return 1;
    }

    public static int cancel(CommandSourceStack source) {
        if (pending == null) {
            source.sendFailure(Component.literal("No pending blacklist confirmation."));
            return 0;
        }
        Pending current = pending;
        pending = null;
        pendingTicksLeft = 0;
        send(source, Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal("Cancelled blacklist for " + current.displayName() + ".")
                        .withStyle(ChatFormatting.GRAY)));
        return 1;
    }

    public static int addByName(CommandSourceStack source, String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            source.sendFailure(Component.literal("Usage: /clusterlod blacklist <name>"));
            return 0;
        }
        String resolved = ClusterLodScan.resolveBlacklistName(name);
        if (resolved.isEmpty()) {
            source.sendFailure(Component.literal("Invalid blacklist name."));
            return 0;
        }
        ClusterLodConfig config = ConfigManager.get();
        for (String existing : config.blacklist) {
            if (existing != null && existing.equalsIgnoreCase(resolved)) {
                source.sendFailure(Component.literal("Already blacklisted: " + resolved));
                return 0;
            }
        }
        if (!ConfigManager.addBlacklistEntry(resolved)) {
            source.sendFailure(Component.literal("Already blacklisted: " + resolved));
            return 0;
        }
        String suffix = resolved.equalsIgnoreCase(name) ? "" : " (from scan name '" + name + "')";
        send(source, success("Blacklisted " + resolved + suffix + ". Total: "
                + ConfigManager.get().blacklist.size()));
        return 1;
    }

    public static boolean handleChatConfirmation(String message) {
        if (pending == null || message == null) {
            return false;
        }
        String trimmed = message.trim().toLowerCase(Locale.ROOT);
        boolean confirm;
        if ("y".equals(trimmed) || "yes".equals(trimmed)) {
            confirm = true;
        } else if ("n".equals(trimmed) || "no".equals(trimmed)) {
            confirm = false;
        } else {
            return false;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        Pending current = pending;
        pending = null;
        pendingTicksLeft = 0;
        if (player == null) {
            return false;
        }
        if (confirm) {
            boolean added = ConfigManager.addBlacklistEntry(current.entry());
            player.displayClientMessage(added
                    ? success("Blacklisted " + current.displayName() + " (" + current.entry() + "). "
                            + "Total: " + ConfigManager.get().blacklist.size())
                    : Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                            .append(Component.literal("Already blacklisted: " + current.entry())
                                    .withStyle(ChatFormatting.RED)), false);
        } else {
            player.displayClientMessage(Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                    .append(Component.literal("Cancelled blacklist for " + current.displayName() + ".")
                            .withStyle(ChatFormatting.GRAY)), false);
        }
        return true;
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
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

    private static Component success(String text) {
        return Component.literal("[ClusterLOD] ").withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal(text).withStyle(ChatFormatting.GREEN));
    }

    private static void send(CommandSourceStack source, Component component) {
        source.sendSuccess(() -> component, false);
    }
}
