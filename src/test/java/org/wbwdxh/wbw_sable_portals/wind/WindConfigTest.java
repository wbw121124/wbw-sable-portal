package org.wbwdxh.wbw_sable_portals.wind;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * wind.md §8.4 (config parsing/validation) test cases.
 *
 * <p>Rule under test (task-8 裁决①): unparseable / NaN / below lower bound
 * → fall back to the field default; above upper bound → clamp to the upper
 * bound.</p>
 */
class WindConfigTest {

    @Test
    void missingFileYieldsAllDefaults() {
        final WindConfig c = WindConfig.fromMap(Map.of());
        assertEquals(WindConfig.DEFAULTS, c);
        // spot checks against the §6 table
        assertEquals(1.225, c.rho());
        assertEquals(0.35, c.k());
        assertEquals(0.005, c.pressureEpsilon());
        assertEquals(12.0, c.particleRate());
        assertEquals(20, c.heartbeatInterval());
        assertTrue(c.enabled());
        assertFalse(c.debugLogging());
        // null map behaves like a missing file
        assertEquals(WindConfig.DEFAULTS, WindConfig.fromMap(null));
    }

    @Test
    void belowLowerBoundFallsBackToDefault() {
        assertEquals(0.35, WindConfig.fromMap(Map.of("wind.k", "-1")).k());
        assertEquals(1.225, WindConfig.fromMap(Map.of("wind.rho", "0")).rho());
        assertEquals(0.005, WindConfig.fromMap(Map.of("wind.pressureEpsilon", "-0.001")).pressureEpsilon());
        // int below its lower bound → default as well
        assertEquals(20, WindConfig.fromMap(Map.of("wind.heartbeatInterval", "0")).heartbeatInterval());
    }

    @Test
    void unparseableValueFallsBackToDefault() {
        assertEquals(0.35, WindConfig.fromMap(Map.of("wind.k", "abc")).k());
        assertEquals(1.225, WindConfig.fromMap(Map.of("wind.rho", "twelve")).rho());
        // wrong-type boolean → default
        assertTrue(WindConfig.fromMap(Map.of("wind.enabled", "maybe")).enabled());
    }

    @Test
    void aboveUpperBoundClampsToBound() {
        // §8.4: particleRate = 999 → 夹到 64（范围上界）
        assertEquals(64.0, WindConfig.fromMap(Map.of("wind.particleRate", "999")).particleRate());
    }

    @Test
    void nonFiniteValueFallsBackToDefault() {
        assertEquals(0.35, WindConfig.fromMap(Map.of("wind.k", "NaN")).k());
        assertEquals(1.225, WindConfig.fromMap(Map.of("wind.rho", "Infinity")).rho());
    }

    @Test
    void validValuesAreAccepted() {
        final WindConfig c = WindConfig.fromMap(Map.of(
                "wind.k", "0.5",
                "wind.heartbeatInterval", "10",
                "wind.enabled", "false",
                "wind.debugLogging", "true"));
        assertEquals(0.5, c.k());
        assertEquals(10, c.heartbeatInterval());
        assertFalse(c.enabled());
        assertTrue(c.debugLogging());
    }

    @Test
    void constructorValidatesDirectConstructionToo() {
        // direct record construction goes through the same compact-constructor
        // validation as fromMap (防御纵深)
        final WindConfig c = new WindConfig(
                true, -1.0, 0.35, 0.005, 1.0, 0.5, 8.0, 0.25, 1.0, 50.0,
                60.0, 20.0, 1.0, 1, 0.05, 20, 12.0, 5.0, 48, 1.0,
                40, 15.0, 0.6, 24, false);
        assertEquals(1.225, c.rho(), "rho=-1 (below bound) → default");
    }
}
