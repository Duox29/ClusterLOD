package com.duox.clusterlod.compat;

public final class ModCompat {
    private static final String RENDER_PULSE_LIGHT_CACHE =
            "com/renderpulse/client/LightColorCache.class";
    private static final boolean RENDER_PULSE_PRESENT = hasResource(RENDER_PULSE_LIGHT_CACHE);

    private ModCompat() {
    }

    public static boolean isRenderPulsePresent() {
        return RENDER_PULSE_PRESENT;
    }

    private static boolean hasResource(String name) {
        ClassLoader own = ModCompat.class.getClassLoader();
        if (own != null && own.getResource(name) != null) {
            return true;
        }
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context != null && context.getResource(name) != null;
    }
}
