package org.wbwdxh.wbw_sable_portals.wind;

import java.util.Map;

/**
 * The 25 configuration entries of wind.md §6, as a plain data record with
 * validation/clamping. NeoForge config wiring is intentionally out of scope
 * for the M3-core layer (task-8); this class only owns the values and the
 * parsing/validation rules so they are unit-testable without a game runtime.
 *
 * <p><b>Validation semantics</b> (per-field, wind.md §8.4 test contract):
 * <ul>
 *   <li>unparseable text / NaN / infinite → the field falls back to its
 *       documented default;</li>
 *   <li>a value <b>below the range lower bound</b> → falls back to default
 *       (e.g. {@code k=-1}, {@code rho=0}, {@code pressureEpsilon=-0.001});</li>
 *   <li>a value <b>above the range upper bound</b> → clamped to the upper
 *       bound (e.g. {@code particleRate=999 → 64});</li>
 *   <li>an in-range value is used as-is.</li>
 * </ul>
 * (wind.md §6's prose says "out of range → default"; §8.4 mandates the
 * clamp-on-overflow behaviour above, so §8.4 wins — see the task-8 note.)</p>
 */
public record WindConfig(
        boolean enabled,
        double rho,
        double k,
        double pressureEpsilon,
        double dragCoefficient,
        double sampleOffset,
        double regionMaxLength,
        double regionTaper,
        double velocityFalloff,
        double maxWindSpeed,
        double entityMass,
        double maxAcceleration,
        double structureForceScale,
        int entityScanInterval,
        double syncVelocityEpsilon,
        int heartbeatInterval,
        double particleRate,
        double particleRefSpeed,
        int particleRateCap,
        double particleSpeedScale,
        int particleLifetime,
        double soundFullSpeed,
        double soundMaxVolume,
        int soundRange,
        boolean debugLogging) {

    /** Defaults exactly as listed in the wind.md §6 table. */
    public static final WindConfig DEFAULTS = new WindConfig(
            true,       // enabled
            1.225,      // rho                [0.1, 5.0]
            0.35,       // k                  [0, 1]
            0.005,      // pressureEpsilon    [0, 0.1]
            1.0,        // dragCoefficient    [0, 3]
            0.5,        // sampleOffset       [0.1, 8]
            8.0,        // regionMaxLength    [1, 32]
            0.25,       // regionTaper        [0, 1]
            1.0,        // velocityFalloff    [0, 2]
            50.0,       // maxWindSpeed       [0, 200]
            60.0,       // entityMass         [1, 1000]
            20.0,       // maxAcceleration    [0, 100]
            1.0,        // structureForceScale[0, 10]
            1,          // entityScanInterval [1, 10]
            0.05,       // syncVelocityEpsilon[0, 1]
            20,         // heartbeatInterval  [1, 200]  (= 1 Hz)
            12.0,       // particleRate       [0, 64]
            5.0,        // particleRefSpeed   [0.1, 100]
            48,         // particleRateCap    [0, 256]
            1.0,        // particleSpeedScale [0, 2]
            40,         // particleLifetime   [1, 200]
            15.0,       // soundFullSpeed     [0.1, 200]
            0.6,        // soundMaxVolume     [0, 1]
            24,         // soundRange         [0, 64]
            false);     // debugLogging

    /** Compact constructor: applies the validation rule documented above. */
    public WindConfig {
        rho = check(rho, 0.1, 5.0, 1.225);
        k = check(k, 0.0, 1.0, 0.35);
        pressureEpsilon = check(pressureEpsilon, 0.0, 0.1, 0.005);
        dragCoefficient = check(dragCoefficient, 0.0, 3.0, 1.0);
        sampleOffset = check(sampleOffset, 0.1, 8.0, 0.5);
        regionMaxLength = check(regionMaxLength, 1.0, 32.0, 8.0);
        regionTaper = check(regionTaper, 0.0, 1.0, 0.25);
        velocityFalloff = check(velocityFalloff, 0.0, 2.0, 1.0);
        maxWindSpeed = check(maxWindSpeed, 0.0, 200.0, 50.0);
        entityMass = check(entityMass, 1.0, 1000.0, 60.0);
        maxAcceleration = check(maxAcceleration, 0.0, 100.0, 20.0);
        structureForceScale = check(structureForceScale, 0.0, 10.0, 1.0);
        entityScanInterval = check(entityScanInterval, 1, 10, 1);
        syncVelocityEpsilon = check(syncVelocityEpsilon, 0.0, 1.0, 0.05);
        heartbeatInterval = check(heartbeatInterval, 1, 200, 20);
        particleRate = check(particleRate, 0.0, 64.0, 12.0);
        particleRefSpeed = check(particleRefSpeed, 0.1, 100.0, 5.0);
        particleRateCap = check(particleRateCap, 0, 256, 48);
        particleSpeedScale = check(particleSpeedScale, 0.0, 2.0, 1.0);
        particleLifetime = check(particleLifetime, 1, 200, 40);
        soundFullSpeed = check(soundFullSpeed, 0.1, 200.0, 15.0);
        soundMaxVolume = check(soundMaxVolume, 0.0, 1.0, 0.6);
        soundRange = check(soundRange, 0, 64, 24);
        // enabled / debugLogging: booleans have nothing to clamp
    }

    /**
     * Builds a config from raw string values (e.g. a parsed TOML section).
     * Keys are the full §6 names such as {@code "wind.k"}; missing keys and
     * unparseable values fall back to {@link #DEFAULTS} for that field.
     * Never throws on bad input — NaN/Infinity strings are sanitised by the
     * compact constructor.
     */
    public static WindConfig fromMap(final Map<String, String> values) {
        final Map<String, String> v = (values == null) ? Map.of() : values;
        return new WindConfig(
                bool(v, "wind.enabled", DEFAULTS.enabled()),
                dbl(v, "wind.rho", DEFAULTS.rho()),
                dbl(v, "wind.k", DEFAULTS.k()),
                dbl(v, "wind.pressureEpsilon", DEFAULTS.pressureEpsilon()),
                dbl(v, "wind.dragCoefficient", DEFAULTS.dragCoefficient()),
                dbl(v, "wind.sampleOffset", DEFAULTS.sampleOffset()),
                dbl(v, "wind.regionMaxLength", DEFAULTS.regionMaxLength()),
                dbl(v, "wind.regionTaper", DEFAULTS.regionTaper()),
                dbl(v, "wind.velocityFalloff", DEFAULTS.velocityFalloff()),
                dbl(v, "wind.maxWindSpeed", DEFAULTS.maxWindSpeed()),
                dbl(v, "wind.entityMass", DEFAULTS.entityMass()),
                dbl(v, "wind.maxAcceleration", DEFAULTS.maxAcceleration()),
                dbl(v, "wind.structureForceScale", DEFAULTS.structureForceScale()),
                intg(v, "wind.entityScanInterval", DEFAULTS.entityScanInterval()),
                dbl(v, "wind.syncVelocityEpsilon", DEFAULTS.syncVelocityEpsilon()),
                intg(v, "wind.heartbeatInterval", DEFAULTS.heartbeatInterval()),
                dbl(v, "wind.particleRate", DEFAULTS.particleRate()),
                dbl(v, "wind.particleRefSpeed", DEFAULTS.particleRefSpeed()),
                intg(v, "wind.particleRateCap", DEFAULTS.particleRateCap()),
                dbl(v, "wind.particleSpeedScale", DEFAULTS.particleSpeedScale()),
                intg(v, "wind.particleLifetime", DEFAULTS.particleLifetime()),
                dbl(v, "wind.soundFullSpeed", DEFAULTS.soundFullSpeed()),
                dbl(v, "wind.soundMaxVolume", DEFAULTS.soundMaxVolume()),
                intg(v, "wind.soundRange", DEFAULTS.soundRange()),
                bool(v, "wind.debugLogging", DEFAULTS.debugLogging()));
    }

    private static double check(final double v, final double lo, final double hi, final double def) {
        if (!Double.isFinite(v) || v < lo) {
            return def;
        }
        return Math.min(v, hi);
    }

    private static int check(final int v, final int lo, final int hi, final int def) {
        if (v < lo) {
            return def;
        }
        return Math.min(v, hi);
    }

    private static double dbl(final Map<String, String> m, final String key, final double def) {
        final String raw = m.get(key);
        if (raw == null) {
            return def;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int intg(final Map<String, String> m, final String key, final int def) {
        final String raw = m.get(key);
        if (raw == null) {
            return def;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean bool(final Map<String, String> m, final String key, final boolean def) {
        final String raw = m.get(key);
        if (raw == null) {
            return def;
        }
        final String t = raw.trim();
        if ("true".equalsIgnoreCase(t)) {
            return true;
        }
        if ("false".equalsIgnoreCase(t)) {
            return false;
        }
        return def;
    }
}
