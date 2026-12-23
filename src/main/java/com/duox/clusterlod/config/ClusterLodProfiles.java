package com.duox.clusterlod.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ClusterLodProfiles {
    public enum Profile {
        OFF("off"),
        LIGHT("light"),
        MEDIUM("medium"),
        HIGH("high"),
        ULTRA("ultra");

        private final String id;

        Profile(String id) {
            this.id = id;
        }

        public String id() {
            return this.id;
        }

        public static Profile parse(String value) {
            if (value == null) {
                return null;
            }
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            for (Profile profile : values()) {
                if (profile.id.equals(normalized)) {
                    return profile;
                }
            }
            return null;
        }
    }

    private static final List<String> NAMES = List.of("off", "light", "medium", "high", "ultra");

    private ClusterLodProfiles() {
    }

    public static List<String> names() {
        return NAMES;
    }

    public static void apply(ClusterLodConfig config, Profile profile) {
        if (profile == Profile.OFF) {
            config.enabled = false;
            config.gate.enabled = false;
            config.lightCache.enabled = false;
            resetTypeOverrides(config);
            return;
        }
        config.enabled = true;
        config.gate.enabled = true;
        config.lightCache.enabled = true;
        switch (profile) {
            case OFF -> {
            }
            case LIGHT -> applyLight(config);
            case MEDIUM -> applyMedium(config);
            case HIGH -> applyHigh(config);
            case ULTRA -> applyUltra(config);
        }
        resetTypeOverrides(config);
    }

    private static void applyLight(ClusterLodConfig config) {
        config.blacklist = ClusterLodConfig.defaultBlacklist();
        config.gate.mode = "WHITELIST";
        config.gate.fullDistance = 24.0D;
        config.gate.skipDistance = 96.0D;
        config.gate.minScreenPixels = 0.0D;
        config.gate.defaultBudget = 0;
        config.gate.respectOffScreen = true;
        config.gate.lodFallbackFull = true;
        config.lightCache.capacity = 16384;
        config.lightCache.ttlTicks = 100;
    }

    private static void applyMedium(ClusterLodConfig config) {
        config.blacklist = ClusterLodConfig.defaultBlacklist();
        config.gate.mode = "WHITELIST";
        config.gate.fullDistance = 16.0D;
        config.gate.skipDistance = 64.0D;
        config.gate.minScreenPixels = 2.0D;
        config.gate.defaultBudget = 0;
        config.gate.respectOffScreen = true;
        config.gate.lodFallbackFull = true;
        config.lightCache.capacity = 32768;
        config.lightCache.ttlTicks = 400;
    }

    private static void applyHigh(ClusterLodConfig config) {
        config.blacklist = ClusterLodConfig.defaultBlacklist();
        config.gate.mode = "ALL";
        config.gate.fullDistance = 8.0D;
        config.gate.skipDistance = 32.0D;
        config.gate.minScreenPixels = 8.0D;
        config.gate.defaultBudget = 2;
        config.gate.respectOffScreen = false;
        config.gate.lodFallbackFull = false;
        config.lightCache.capacity = 32768;
        config.lightCache.ttlTicks = 1200;
    }

    private static void applyUltra(ClusterLodConfig config) {
        config.blacklist = new ArrayList<>();
        config.gate.mode = "ALL";
        config.gate.fullDistance = 1.0D;
        config.gate.skipDistance = 1.0D;
        config.gate.minScreenPixels = 0.0D;
        config.gate.defaultBudget = 1;
        config.gate.respectOffScreen = false;
        config.gate.lodFallbackFull = false;
        config.lightCache.capacity = 65536;
        config.lightCache.ttlTicks = 24000;
    }

    private static void resetTypeOverrides(ClusterLodConfig config) {
        if (config.types == null) {
            return;
        }
        for (ClusterLodConfig.TypeConfig type : config.types.values()) {
            if (type == null) {
                continue;
            }
            type.enabled = true;
            type.gateMode = "INHERIT";
            type.fullDistance = 0.0D;
            type.skipDistance = 0.0D;
            type.budget = -1;
        }
    }
}
