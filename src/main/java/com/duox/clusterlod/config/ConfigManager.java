package com.duox.clusterlod.config;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;

import com.duox.clusterlod.ClusterLOD;
import com.duox.clusterlod.adapter.AdapterRegistry;
import com.duox.clusterlod.atlas.Atlas;
import com.duox.clusterlod.atlas.RendererStats;
import com.duox.clusterlod.compat.ModCompat;
import com.duox.clusterlod.core.GatePolicy;
import com.duox.clusterlod.render.BlockEntityGateCache;
import com.duox.clusterlod.render.TypePolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.client.extensions.IBlockEntityRendererExtension;
import net.neoforged.fml.loading.FMLPaths;

public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private static final Path CONFIG_PATH = FMLPaths.CONFIGDIR.get().resolve("clusterlod.json");
    private static final Path REPORT_PATH = FMLPaths.CONFIGDIR.get().resolve("clusterlod-report.json");
    private static final IdentityHashMap<BlockEntityType<?>, TypePolicy> TYPE_POLICY_CACHE = new IdentityHashMap<>();
    private static final HashMap<Class<?>, TypePolicy> UNREGISTERED_POLICY_CACHE = new HashMap<>();
    private static final int DIRECT_CACHE_SIZE = 256;
    private static final int DIRECT_CACHE_MASK = DIRECT_CACHE_SIZE - 1;
    private static final BlockEntityType<?>[] DIRECT_CACHE_KEYS = new BlockEntityType<?>[DIRECT_CACHE_SIZE];
    private static final TypePolicy[] DIRECT_CACHE_VALUES = new TypePolicy[DIRECT_CACHE_SIZE];

    private static ClusterLodConfig config = new ClusterLodConfig();
    private static boolean loaded;
    private static boolean enabled;
    private static boolean gateEnabled;
    private static boolean lightCacheEnabled;
    private static boolean lightCacheEffective;
    private static int lightCacheTtl = 100;
    private static boolean dirty;
    private static int ticksUntilSave;
    private static boolean persistenceSuppressed;

    private ConfigManager() {
    }

    public static void load() {
        boolean existed = Files.exists(CONFIG_PATH);
        try {
            if (existed) {
                try (BufferedReader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
                    JsonObject defaults = GSON.toJsonTree(new ClusterLodConfig()).getAsJsonObject();
                    JsonObject parsed = JsonParser.parseReader(reader).getAsJsonObject();
                    mergeDefaults(defaults, parsed);
                    config = GSON.fromJson(defaults, ClusterLodConfig.class);
                }
            } else {
                config = new ClusterLodConfig();
            }
            config.sanitize();
            loaded = true;
            applyDerivedConfig();
            clearPolicyCaches();
            if (!existed) {
                save();
            } else {
                dirty = false;
            }
            ClusterLOD.LOGGER.info(
                    "ClusterLOD config loaded: enabled={}, gateMode={}, D1={}, D2={}, lightCache={}, whitelist={}",
                    config.enabled,
                    config.gate.mode,
                    config.gate.fullDistance,
                    config.gate.skipDistance,
                    config.lightCache.enabled,
                    config.whitelist.size()
            );
        } catch (Exception exception) {
            ClusterLOD.LOGGER.warn("Failed to load ClusterLOD config; using defaults", exception);
            config = new ClusterLodConfig();
            config.sanitize();
            loaded = true;
            applyDerivedConfig();
            clearPolicyCaches();
        }
    }

    public static void reload() {
        load();
    }

    public static void applyProfile(ClusterLodProfiles.Profile profile) {
        ClusterLodConfig current = get();
        ClusterLodProfiles.apply(current, profile);
        current.sanitize();
        applyDerivedConfig();
        clearPolicyCaches();
        save();
    }

    public static boolean addBlacklistEntry(String entry) {
        if (entry == null) {
            return false;
        }
        String normalized = entry.trim();
        if (normalized.isEmpty()) {
            return false;
        }
        ClusterLodConfig current = get();
        for (String existing : current.blacklist) {
            if (existing != null && existing.equalsIgnoreCase(normalized)) {
                return false;
            }
        }
        current.blacklist.add(normalized);
        clearPolicyCaches();
        save();
        return true;
    }

    public static ClusterLodConfig snapshotConfig() {
        return GSON.fromJson(GSON.toJson(get()), ClusterLodConfig.class);
    }

    public static void applyTransientProfile(ClusterLodProfiles.Profile profile) {
        ClusterLodConfig current = get();
        ClusterLodProfiles.apply(current, profile);
        current.sanitize();
        applyDerivedConfig();
        clearPolicyCaches();
        dirty = false;
        ticksUntilSave = 0;
    }

    public static void restoreConfig(ClusterLodConfig snapshot) {
        config = snapshot;
        config.sanitize();
        loaded = true;
        applyDerivedConfig();
        clearPolicyCaches();
        dirty = false;
        ticksUntilSave = 0;
    }

    public static void setPersistenceSuppressed(boolean suppressed) {
        persistenceSuppressed = suppressed;
    }

    public static ClusterLodConfig get() {
        if (!loaded) {
            load();
        }
        return config;
    }

    public static boolean isEnabled() {
        if (!loaded) {
            load();
        }
        return enabled;
    }

    public static boolean isGateEnabled() {
        if (!loaded) {
            load();
        }
        return gateEnabled;
    }

    public static boolean isLightCacheEnabled() {
        if (!loaded) {
            load();
        }
        return lightCacheEnabled;
    }

    public static boolean isLightCacheEffective() {
        if (!loaded) {
            load();
        }
        return lightCacheEffective;
    }

    public static int lightCacheTtl() {
        if (!loaded) {
            load();
        }
        return lightCacheTtl;
    }

    public static void save() {
        if (persistenceSuppressed) {
            return;
        }
        try {
            Path parent = CONFIG_PATH.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = CONFIG_PATH.resolveSibling("clusterlod.json.tmp");
            Files.writeString(temporary, GSON.toJson(config), StandardCharsets.UTF_8);
            Files.move(temporary, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
            ticksUntilSave = 0;
        } catch (IOException exception) {
            ClusterLOD.LOGGER.warn("Failed to save ClusterLOD config", exception);
        }
    }

    public static void flushNow() {
        if (dirty) {
            save();
        }
    }

    public static void tick() {
        if (!dirty || persistenceSuppressed) {
            return;
        }
        if (--ticksUntilSave <= 0) {
            save();
        }
    }

    public static void ensureTypeEntry(TypePolicy policy) {
        ClusterLodConfig current = get();
        if (!current.autoGenerateTypes || current.types.containsKey(policy.key())) {
            return;
        }
        ClusterLodConfig.TypeConfig typeConfig = new ClusterLodConfig.TypeConfig();
        typeConfig.rendererClass = policy.rendererClass();
        typeConfig.blockEntityType = policy.blockEntityType();
        typeConfig.enabled = true;
        typeConfig.gateMode = "INHERIT";
        typeConfig.fullDistance = 0.0D;
        typeConfig.skipDistance = 0.0D;
        typeConfig.budget = -1;
        typeConfig.meshCache = policy.meshCacheSafe();
        typeConfig.lodSafe = policy.lodSafe();
        current.types.put(policy.key(), typeConfig);
        dirty = true;
        ticksUntilSave = 20;
    }

    public static TypePolicy resolvePolicy(BlockEntityType<?> blockEntityType, BlockEntityRenderer<?> renderer) {
        if (!loaded) {
            load();
        }
        Class<?> rendererClassRef = renderer.getClass();
        int directSlot = -1;
        if (blockEntityType != null) {
            directSlot = System.identityHashCode(blockEntityType) & DIRECT_CACHE_MASK;
            TypePolicy direct = DIRECT_CACHE_VALUES[directSlot];
            if (direct != null
                    && DIRECT_CACHE_KEYS[directSlot] == blockEntityType
                    && direct.rendererClassRef() == rendererClassRef) {
                return direct;
            }
            TypePolicy cached = TYPE_POLICY_CACHE.get(blockEntityType);
            if (cached != null && cached.rendererClassRef() == rendererClassRef) {
                DIRECT_CACHE_KEYS[directSlot] = blockEntityType;
                DIRECT_CACHE_VALUES[directSlot] = cached;
                return cached;
            }
        } else {
            TypePolicy cachedByRenderer = UNREGISTERED_POLICY_CACHE.get(rendererClassRef);
            if (cachedByRenderer != null) {
                return cachedByRenderer;
            }
        }

        ClusterLodConfig current = config;
        String rendererClass = rendererClassRef.getName();
        String simpleName = rendererClassRef.getSimpleName();
        if (simpleName == null || simpleName.isEmpty()) {
            int dot = rendererClass.lastIndexOf('.');
            simpleName = dot >= 0 ? rendererClass.substring(dot + 1) : rendererClass;
        }

        String blockEntityTypeId = "unregistered";
        if (blockEntityType != null) {
            ResourceLocation key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntityType);
            if (key != null) {
                blockEntityTypeId = key.toString();
            } else {
                blockEntityTypeId = "unregistered:" + blockEntityType.getClass().getName();
            }
        }

        ClusterLodConfig.TypeConfig typeConfig = current.types.get(blockEntityTypeId);
        if (typeConfig == null) {
            typeConfig = current.types.get(rendererClass);
        }
        if (typeConfig == null) {
            typeConfig = current.types.get(simpleName);
        }

        boolean blacklisted = ClusterLodConfig.matchesAny(current.blacklist, rendererClass, simpleName, blockEntityTypeId);
        boolean whitelisted = ClusterLodConfig.matchesAny(current.whitelist, rendererClass, simpleName, blockEntityTypeId);
        String explicitMode = typeConfig != null ? typeConfig.gateMode : "INHERIT";
        boolean enabled = current.enabled && current.gate.enabled && (typeConfig == null || typeConfig.enabled) && !blacklisted;

        boolean gated = false;
        boolean forceSkip = false;
        boolean offScreenProtected = false;
        if (enabled) {
            switch (explicitMode) {
                case "ALWAYS_FULL" -> gated = false;
                case "FORCE_SKIP" -> {
                    gated = true;
                    forceSkip = true;
                }
                case "GATE" -> gated = true;
                default -> {
                    if ("ALL".equals(current.gate.mode)) {
                        gated = true;
                        offScreenProtected = current.gate.respectOffScreen && !whitelisted;
                    } else {
                        gated = whitelisted;
                    }
                }
            }
        }

        double fullDistance = typeConfig != null && typeConfig.fullDistance > 0.0D
                ? typeConfig.fullDistance
                : current.gate.fullDistance;
        double skipDistance = typeConfig != null && typeConfig.skipDistance > 0.0D
                ? typeConfig.skipDistance
                : current.gate.skipDistance;
        int budget = typeConfig != null && typeConfig.budget >= 0
                ? typeConfig.budget
                : current.gate.defaultBudget;

        AdapterRegistry.Adapter adapter = AdapterRegistry.find(rendererClass, simpleName, blockEntityTypeId);
        GatePolicy gatePolicy = new GatePolicy(fullDistance, skipDistance, current.gate.minScreenPixels);
        RendererStats stats = gated ? Atlas.statsFor(rendererClass, simpleName, blockEntityTypeId) : null;
        TypePolicy policy = new TypePolicy(
                rendererClass,
                simpleName,
                rendererClass,
                blockEntityTypeId,
                rendererClassRef,
                gated,
                forceSkip,
                offScreenProtected,
                overridesRenderBounds(rendererClassRef),
                current.gate.lodFallbackFull,
                budget,
                adapter.id(),
                adapter.meshCacheSafe() || typeConfig != null && typeConfig.meshCache,
                adapter.lodSafe() || typeConfig != null && typeConfig.lodSafe,
                gatePolicy,
                stats
        );

        if (blockEntityType != null) {
            TYPE_POLICY_CACHE.put(blockEntityType, policy);
            DIRECT_CACHE_KEYS[directSlot] = blockEntityType;
            DIRECT_CACHE_VALUES[directSlot] = policy;
        } else {
            UNREGISTERED_POLICY_CACHE.put(rendererClassRef, policy);
        }
        if (gated) {
            ensureTypeEntry(policy);
        }
        return policy;
    }

    public static Path reportPath() {
        return REPORT_PATH;
    }

    public static Path benchPath() {
        return FMLPaths.CONFIGDIR.get().resolve("clusterlod-bench.json");
    }

    private static void applyDerivedConfig() {
        enabled = config.enabled;
        gateEnabled = enabled && config.gate.enabled;
        lightCacheEnabled = config.enabled && config.lightCache.enabled;
        lightCacheEffective = lightCacheEnabled && !ModCompat.isRenderPulsePresent();
        lightCacheTtl = config.lightCache.ttlTicks;
    }

    private static void clearPolicyCaches() {
        TYPE_POLICY_CACHE.clear();
        UNREGISTERED_POLICY_CACHE.clear();
        Arrays.fill(DIRECT_CACHE_KEYS, null);
        Arrays.fill(DIRECT_CACHE_VALUES, null);
        BlockEntityGateCache.clear();
    }

    private static boolean overridesRenderBounds(Class<?> rendererClass) {
        try {
            return rendererClass.getMethod("getRenderBoundingBox", BlockEntity.class).getDeclaringClass()
                    != IBlockEntityRendererExtension.class;
        } catch (NoSuchMethodException | SecurityException exception) {
            return true;
        }
    }

    private static void mergeDefaults(JsonObject defaults, JsonObject parsed) {
        for (String key : new ArrayList<>(parsed.keySet())) {
            JsonElement parsedValue = parsed.get(key);
            if (defaults.has(key) && !"types".equals(key)
                    && defaults.get(key).isJsonObject() && parsedValue.isJsonObject()) {
                mergeDefaults(defaults.getAsJsonObject(key), parsedValue.getAsJsonObject());
            } else {
                defaults.add(key, parsedValue);
            }
        }
    }
}
