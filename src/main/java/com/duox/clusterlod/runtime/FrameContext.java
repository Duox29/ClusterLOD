package com.duox.clusterlod.runtime;

import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.light.LightCache;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

public final class FrameContext {
    private static long frameId;
    private static long currentTick;
    private static double projectionScale = 1000.0D;
    private static boolean hasCamera;
    private static double cameraX;
    private static double cameraY;
    private static double cameraZ;

    private FrameContext() {
    }

    public static void beginFrame(ClientLevel level) {
        if (level == null) {
            return;
        }
        frameId++;
        currentTick = level.getGameTime();
        LightCache.setClock(currentTick);
        Atlas.beginFrame(frameId);

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            if (minecraft.gameRenderer != null) {
                Camera camera = minecraft.gameRenderer.getMainCamera();
                if (camera != null) {
                    Vec3 position = camera.getPosition();
                    cameraX = position.x;
                    cameraY = position.y;
                    cameraZ = position.z;
                    hasCamera = true;
                }
            }
            if (minecraft.getWindow() != null && minecraft.options != null) {
                int height = Math.max(1, minecraft.getWindow().getHeight());
                double fov = minecraft.options.fov().get();
                projectionScale = GatePolicy.projectionScale(height, fov);
            }
        }
    }

    public static long frameId() {
        return frameId;
    }

    public static long currentTick() {
        return currentTick;
    }

    public static double projectionScale() {
        return projectionScale;
    }

    public static boolean hasCamera() {
        return hasCamera;
    }

    public static double cameraX() {
        return cameraX;
    }

    public static double cameraY() {
        return cameraY;
    }

    public static double cameraZ() {
        return cameraZ;
    }
}
