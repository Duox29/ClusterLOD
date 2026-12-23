package com.duox.clusterlod.client;

import com.duox.clusterlod.command.ClusterLodCommands;
import com.duox.clusterlod.command.ClusterLodBench;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.light.LightCache;
import com.duox.clusterlod.runtime.RenderContext;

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
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClusterLodBench.cancel();
        ConfigManager.flushNow();
        LightCache.onDimensionChanged();
        RenderContext.clear();
    }
}
