package com.duox.clusterlod.client;

import com.duox.clusterlod.command.ClusterLodCommands;
import com.duox.clusterlod.command.ClusterLodBench;
import com.duox.clusterlod.command.ClusterLodBlacklist;
import com.duox.clusterlod.command.ClusterLodScan;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.render.RenderBoundsCache;
import com.duox.clusterlod.runtime.RenderContext;

import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

public final class ClientEvents {
    private ClientEvents() {
    }

    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        ClusterLodCommands.register(event.getDispatcher());
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ConfigManager.tick();
        ClusterLodBench.tick();
        ClusterLodBlacklist.tick();
    }

    public static void onClientChat(ClientChatEvent event) {
        if (ClusterLodBlacklist.handleChatConfirmation(event.getMessage())) {
            event.setCanceled(true);
        }
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClusterLodBench.cancel();
        ClusterLodBlacklist.clear();
        ClusterLodScan.clear();
        ConfigManager.flushNow();
        LightCache.onDimensionChanged();
        RenderBoundsCache.clear();
        RenderContext.clear();
    }
}
