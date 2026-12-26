package org.wbwdxh.wbw_sable_portals.wind.config;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.wbwdxh.wbw_sable_portals.WbwSablePortals;
import org.wbwdxh.wbw_sable_portals.wind.WindConfig;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * NeoForge {@link ModConfigSpec} bridge for the 25 wind.* configuration keys
 * of wind.md §6.
 *
 * <p><b>Design:</b> the spec stores the raw values with plain
 * {@code define(key, defaultValue)} (no {@code defineInRange}), so out-of-range
 * edits reach {@link WindConfig#fromMap(Map)} untouched and keep its validation
 * semantics — unparseable/NaN/below-lower-bound → field default,
 * above-upper-bound → clamped (wind.md §8.4 / task-8 裁决①). Ranges from the
 * §6 table are documented as comments on each key.</p>
 *
 * <p><b>Key naming:</b> every key is {@code "wind." + WindConfig record
 * component name} (e.g. {@code wind.pressureEpsilon}), defined inside a
 * {@code [wind]} section of the COMMON config file
 * ({@code wbw_sable_portals-common.toml}). COMMON is chosen because the
 * server consumes the force/region keys while the client consumes the
 * particle/sound keys — one file, both sides (the wind itself is
 * server-authoritative via the state packet, wind.md §4).</p>
 *
 * <p><b>Hook (one line for the lead in the {@code WbwSablePortals}
 * constructor):</b>
 * <pre>{@code
 * WindConfigLoader.register();
 * }</pre>
 * which registers the config on this mod's container and subscribes
 * {@link ModConfigEvent.Loading}/{@link ModConfigEvent.Reloading} on the mod
 * event bus itself ({@code ModContainer#getEventBus()}) — no other main-class
 * change is needed. The explicit form is equivalent:
 * <pre>{@code
 * WindConfigLoader.register(ModList.get()
 *         .getModContainerById(WbwSablePortals.MODID).orElseThrow());
 * }</pre>
 * Call order: during mod construction, before gameplay code reads
 * {@link #current()} (which is safe to call at any time — it starts at
 * {@link WindConfig#DEFAULTS}).</p>
 *
 * <p>Thread-safety: {@link #current()} is volatile; the key/value tables are
 * immutable after class initialisation.</p>
 */
public final class WindConfigLoader {

    /** Full key → spec value, in wind.md §6 table order (§6 order 1..25). */
    private static final Map<String, ModConfigSpec.ConfigValue<?>> VALUES = new LinkedHashMap<>();

    /** The NeoForge spec backing {@code wbw_sable_portals-common.toml}. */
    public static final ModConfigSpec SPEC;

    private static volatile WindConfig current = WindConfig.DEFAULTS;
    private static boolean registered;

    static {
        final WindConfig d = WindConfig.DEFAULTS;
        final ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment(
                "Bernoulli wind system (docs/design/wind.md, section 6).",
                "Documented ranges are validated by WindConfig.fromMap:",
                "unparseable/NaN/below lower bound -> field default, above upper bound -> clamped.")
                .push("wind");

        VALUES.put("wind.enabled", builder.define("enabled", d.enabled()));
        VALUES.put("wind.rho", builder.define("rho", d.rho()));
        VALUES.put("wind.k", builder.define("k", d.k()));
        VALUES.put("wind.pressureEpsilon", builder.define("pressureEpsilon", d.pressureEpsilon()));
        VALUES.put("wind.dragCoefficient", builder.define("dragCoefficient", d.dragCoefficient()));
        VALUES.put("wind.sampleOffset", builder.define("sampleOffset", d.sampleOffset()));
        VALUES.put("wind.regionMaxLength", builder.define("regionMaxLength", d.regionMaxLength()));
        VALUES.put("wind.regionTaper", builder.define("regionTaper", d.regionTaper()));
        VALUES.put("wind.velocityFalloff", builder.define("velocityFalloff", d.velocityFalloff()));
        VALUES.put("wind.maxWindSpeed", builder.define("maxWindSpeed", d.maxWindSpeed()));
        VALUES.put("wind.entityMass", builder.define("entityMass", d.entityMass()));
        VALUES.put("wind.maxAcceleration", builder.define("maxAcceleration", d.maxAcceleration()));
        VALUES.put("wind.structureForceScale", builder.define("structureForceScale", d.structureForceScale()));
        VALUES.put("wind.entityScanInterval", builder.define("entityScanInterval", d.entityScanInterval()));
        VALUES.put("wind.syncVelocityEpsilon", builder.define("syncVelocityEpsilon", d.syncVelocityEpsilon()));
        VALUES.put("wind.heartbeatInterval", builder.define("heartbeatInterval", d.heartbeatInterval()));
        VALUES.put("wind.particleRate", builder.define("particleRate", d.particleRate()));
        VALUES.put("wind.particleRefSpeed", builder.define("particleRefSpeed", d.particleRefSpeed()));
        VALUES.put("wind.particleRateCap", builder.define("particleRateCap", d.particleRateCap()));
        VALUES.put("wind.particleSpeedScale", builder.define("particleSpeedScale", d.particleSpeedScale()));
        VALUES.put("wind.particleLifetime", builder.define("particleLifetime", d.particleLifetime()));
        VALUES.put("wind.soundFullSpeed", builder.define("soundFullSpeed", d.soundFullSpeed()));
        VALUES.put("wind.soundMaxVolume", builder.define("soundMaxVolume", d.soundMaxVolume()));
        VALUES.put("wind.soundRange", builder.define("soundRange", d.soundRange()));
        VALUES.put("wind.debugLogging", builder.define("debugLogging", d.debugLogging()));

        builder.pop();
        SPEC = builder.build();
    }

    private WindConfigLoader() {
    }

    /**
     * One-line main-class hook: registers the COMMON config on this mod's
     * container and subscribes load/reload refresh on the mod event bus.
     * Idempotent (extra calls are ignored).
     */
    public static void register() {
        final ModContainer container = ModList.get()
                .getModContainerById(WbwSablePortals.MODID)
                .orElseThrow(() -> new IllegalStateException(
                        "mod container '" + WbwSablePortals.MODID + "' not found — call during mod construction"));
        register(container);
    }

    /**
     * Explicit-container variant of {@link #register()} (for callers that
     * already hold the {@link ModContainer}).
     */
    public static synchronized void register(final ModContainer container) {
        if (registered) {
            return;
        }
        registered = true;

        container.registerConfig(ModConfig.Type.COMMON, SPEC);

        final IEventBus modBus = container.getEventBus();
        modBus.addListener(ModConfigEvent.Loading.class, event -> refresh());
        modBus.addListener(ModConfigEvent.Reloading.class, event -> refresh());

        // The file may already be loaded (construction order varies); the
        // Loading/Reloading events cover every later case.
        refresh();
    }

    /**
     * The currently effective configuration. Starts at
     * {@link WindConfig#DEFAULTS} and is rebuilt on config load/reload
     * through {@link WindConfig#fromMap(Map)} (which applies the §8.4
     * validation semantics).
     */
    public static WindConfig current() {
        return current;
    }

    /**
     * Rebuilds {@link #current()} from the spec values. No-op while the spec
     * is not loaded yet (defaults stay in effect).
     */
    public static void refresh() {
        if (!SPEC.isLoaded()) {
            return;
        }
        final Map<String, String> raw = new LinkedHashMap<>(VALUES.size() * 2);
        VALUES.forEach((key, value) -> raw.put(key, String.valueOf(value.get())));
        current = WindConfig.fromMap(raw);
    }

    /** All 25 defined keys in wind.md §6 order (unmodifiable). */
    public static Set<String> definedKeys() {
        return Collections.unmodifiableSet(VALUES.keySet());
    }

    /**
     * The spec value registered under {@code key}, or {@code null} when the
     * key is unknown. Exposed for tests (key ↔ {@link WindConfig} component
     * correspondence) and diagnostics.
     */
    public static ModConfigSpec.ConfigValue<?> configValue(final String key) {
        return VALUES.get(key);
    }
}
