package com.duox.clusterlod.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ClusterLodConfig {
    public boolean enabled = true;
    public boolean autoGenerateTypes = true;
    public boolean debugLogging = false;
    public int reportRows = 12;
    public List<String> whitelist = new ArrayList<>(List.of(
            "RotorBearingEntityRenderer",
            "MultiblockTileEntityRenderer",
            "RenderThermoelectricBoiler",
            "RenderSPS",
            "RenderThermalEvaporationPlant",
            "RenderDigitalMiner",
            "RenderFusionReactor",
            "RenderIndustrialTurbine",
            "RenderFissionReactor",
            "RenderTurbineRotor",
            "RenderUniversalCable",
            "RenderMechanicalPipe",
            "RenderPressurizedTube",
            "RenderThermodynamicConductor",
            "RenderLogisticalTransporter",
            "TrophyBlockEntityRenderer",
            "RenderTileEnergyCore",
            "RenderEnergyCoreStabilizer",
            "CentrifugeBlockEntityRenderer",
            "FeederBlockEntityRenderer",
            "JarBlockEntityRenderer",
            "BottlerBlockEntityRenderer",
            "DataCenterRenderer",
            "LogisticsNodeRenderer",
            "RenderBin",
            "RenderEnergyCube",
            "RenderFluidTank",
            "RenderDynamicTank",
            "RenderPersonalChest",
            "RenderTeleporter",
            "RenderSeismicVibrator",
            "RenderPigmentMixer",
            "RenderNutritionalLiquifier",
            "RenderDimensionalStabilizer",
            "RenderIndustrialAlarm",
            "MobJarRenderer",
            "EntangledBlockEntityRenderer",
            "net.p3pp3rf1y.sophisticatedstorage.client.render.StorageRenderer",
            "net.p3pp3rf1y.sophisticatedstorage.client.render.ChestRenderer",
            "net.p3pp3rf1y.sophisticatedstorage.client.render.BarrelRenderer",
            "net.p3pp3rf1y.sophisticatedstorage.client.render.LimitedBarrelRenderer",
            "FakeBlock"
    ));
    public List<String> blacklist = defaultBlacklist();
    public Gate gate = new Gate();
    public LightCache lightCache = new LightCache();
    public Mesh mesh = new Mesh();
    public Animation animation = new Animation();
    public Item item = new Item();
    public Map<String, TypeConfig> types = new LinkedHashMap<>();

    public static List<String> defaultBlacklist() {
        return new ArrayList<>(List.of(
            "net.minecraft.client.renderer.blockentity.BeaconRenderer",
            "net.minecraft.client.renderer.blockentity.BedRenderer",
            "net.minecraft.client.renderer.blockentity.BellRenderer",
            "net.minecraft.client.renderer.blockentity.BannerRenderer",
            "net.minecraft.client.renderer.blockentity.BrushableBlockRenderer",
            "net.minecraft.client.renderer.blockentity.CampfireRenderer",
            "net.minecraft.client.renderer.blockentity.ChestRenderer",
            "net.minecraft.client.renderer.blockentity.ConduitRenderer",
            "net.minecraft.client.renderer.blockentity.DecoratedPotRenderer",
            "net.minecraft.client.renderer.blockentity.EnchantTableRenderer",
            "net.minecraft.client.renderer.blockentity.HangingSignRenderer",
            "net.minecraft.client.renderer.blockentity.LecternRenderer",
            "net.minecraft.client.renderer.blockentity.PistonHeadRenderer",
            "net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer",
            "net.minecraft.client.renderer.blockentity.SignRenderer",
            "net.minecraft.client.renderer.blockentity.SkullBlockRenderer",
            "net.minecraft.client.renderer.blockentity.SpawnerRenderer",
            "net.minecraft.client.renderer.blockentity.StructureBlockRenderer",
            "net.minecraft.client.renderer.blockentity.TheEndGatewayRenderer",
            "net.minecraft.client.renderer.blockentity.TheEndPortalRenderer",
            "net.minecraft.client.renderer.blockentity.TrialSpawnerRenderer",
            "net.minecraft.client.renderer.blockentity.VaultRenderer"
        ));
    }

    public void sanitize() {
        this.reportRows = clamp(this.reportRows, 1, 50);
        if (this.whitelist == null) {
            this.whitelist = new ArrayList<>();
        }
        if (this.blacklist == null) {
            this.blacklist = new ArrayList<>();
        }
        if (this.gate == null) {
            this.gate = new Gate();
        }
        if (this.lightCache == null) {
            this.lightCache = new LightCache();
        }
        if (this.mesh == null) {
            this.mesh = new Mesh();
        }
        if (this.animation == null) {
            this.animation = new Animation();
        }
        if (this.item == null) {
            this.item = new Item();
        }
        if (this.types == null) {
            this.types = new LinkedHashMap<>();
        }

        this.gate.mode = normalizeMode(this.gate.mode);
        this.gate.fullDistance = Math.max(1.0D, this.gate.fullDistance);
        this.gate.skipDistance = Math.max(this.gate.fullDistance, this.gate.skipDistance);
        this.gate.minScreenPixels = Math.max(0.0D, this.gate.minScreenPixels);
        this.gate.defaultBudget = Math.max(0, this.gate.defaultBudget);

        this.lightCache.capacity = clampPowerOfTwo(this.lightCache.capacity, 256, 65536);
        this.lightCache.ttlTicks = clamp(this.lightCache.ttlTicks, 1, 24000);

        this.mesh.maxMemoryMb = clamp(this.mesh.maxMemoryMb, 1, 2048);
        this.mesh.maxEntries = clamp(this.mesh.maxEntries, 64, 1000000);

        this.animation.quantizeTicks = clamp(this.animation.quantizeTicks, 1, 20);
        this.animation.minDistance = Math.max(1.0D, this.animation.minDistance);
        this.item.minDistance = Math.max(1.0D, this.item.minDistance);

        this.types.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null);
        for (Map.Entry<String, TypeConfig> entry : this.types.entrySet()) {
            entry.getValue().sanitize();
        }
    }

    public static boolean matchesAny(List<String> patterns, String rendererClass, String simpleName, String blockEntityType) {
        if (patterns == null || patterns.isEmpty()) {
            return false;
        }
        for (String pattern : patterns) {
            if (pattern == null || pattern.isEmpty()) {
                continue;
            }
            if (rendererClass != null && rendererClass.contains(pattern)) {
                return true;
            }
            if (simpleName != null && simpleName.contains(pattern)) {
                return true;
            }
            if (blockEntityType != null && blockEntityType.contains(pattern)) {
                return true;
            }
        }
        return false;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampPowerOfTwo(int value, int min, int max) {
        int clamped = clamp(value, min, max);
        return Integer.highestOneBit(clamped - 1) << 1;
    }

    private static String normalizeMode(String mode) {
        if (mode == null) {
            return "WHITELIST";
        }
        String upper = mode.toUpperCase(Locale.ROOT);
        return "ALL".equals(upper) ? "ALL" : "WHITELIST";
    }

    public static final class Gate {
        public boolean enabled = true;
        public String mode = "WHITELIST";
        public double fullDistance = 24.0D;
        public double skipDistance = 96.0D;
        public double minScreenPixels = 0.0D;
        public int defaultBudget = 0;
        public boolean respectOffScreen = true;
        public boolean lodFallbackFull = true;
    }

    public static final class LightCache {
        public boolean enabled = true;
        public int capacity = 16384;
        public int ttlTicks = 100;
    }

    public static final class Mesh {
        public boolean enabled = false;
        public int maxMemoryMb = 64;
        public int maxEntries = 4096;
    }

    public static final class Animation {
        public boolean enabled = false;
        public int quantizeTicks = 4;
        public double minDistance = 24.0D;
    }

    public static final class Item {
        public boolean enabled = false;
        public double minDistance = 32.0D;
    }

    public static final class TypeConfig {
        public String rendererClass = "";
        public String blockEntityType = "";
        public boolean enabled = true;
        public String gateMode = "INHERIT";
        public double fullDistance = 0.0D;
        public double skipDistance = 0.0D;
        public int budget = -1;
        public boolean meshCache = false;
        public boolean lodSafe = false;

        public void sanitize() {
            if (this.rendererClass == null) {
                this.rendererClass = "";
            }
            if (this.blockEntityType == null) {
                this.blockEntityType = "";
            }
            this.gateMode = normalizeGateMode(this.gateMode);
            this.fullDistance = Math.max(0.0D, this.fullDistance);
            this.skipDistance = Math.max(0.0D, this.skipDistance);
            if (this.fullDistance > 0.0D && this.skipDistance > 0.0D && this.skipDistance < this.fullDistance) {
                this.skipDistance = this.fullDistance;
            }
            this.budget = Math.max(-1, this.budget);
        }

        private static String normalizeGateMode(String mode) {
            if (mode == null) {
                return "INHERIT";
            }
            String upper = mode.toUpperCase(Locale.ROOT);
            return switch (upper) {
                case "ALWAYS_FULL", "FORCE_SKIP", "GATE" -> upper;
                default -> "INHERIT";
            };
        }
    }
}
