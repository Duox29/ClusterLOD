package com.duox.clusterlod;

import com.duox.clusterlod.client.ClientEvents;
import com.duox.clusterlod.compat.ModCompat;
import com.duox.clusterlod.config.ConfigManager;
import com.duox.clusterlod.light.LightCache;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = ClusterLOD.MODID, dist = Dist.CLIENT)
public class ClusterLOD {
    public static final String MODID = "clusterlod";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ClusterLOD(IEventBus modEventBus, ModContainer modContainer) {
        if (FMLEnvironment.dist.isClient()) {
            ConfigManager.load();
            LightCache.configure(ConfigManager.get().lightCache.capacity);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onRegisterClientCommands);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onClientChat);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onLoggingOut);
            LOGGER.info("ClusterLOD client modules initialized");
            if (ModCompat.isRenderPulsePresent()) {
                LOGGER.info("RenderPulse detected; ClusterLOD light cache yields to RenderPulse LightColorCache");
            }
        }
    }
}
