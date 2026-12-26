package org.wbwdxh.wbw_sable_portals.wind.config;

import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.Test;
import org.wbwdxh.wbw_sable_portals.wind.WindConfig;

import java.lang.reflect.RecordComponent;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * WindConfigLoader tests: the 25 spec keys must correspond one-to-one with
 * the {@link WindConfig} record components (wind.md §6), and the loader must
 * stay inert (defaults) until a real config load happens — the FML runtime
 * that would fire {@code ModConfigEvent} is not present in unit tests.
 */
class WindConfigLoaderTest {

    @Test
    void allTwentyFiveKeysMatchWindConfigComponents() throws ReflectiveOperationException {
        final Set<String> keys = WindConfigLoader.definedKeys();
        assertEquals(WindConfig.class.getRecordComponents().length, keys.size(),
                "spec must define exactly one key per WindConfig component");

        for (final RecordComponent component : WindConfig.class.getRecordComponents()) {
            final String key = "wind." + component.getName();
            final ModConfigSpec.ConfigValue<?> value = WindConfigLoader.configValue(key);
            assertNotNull(value, "missing spec key " + key);

            final Object expected = component.getAccessor().invoke(WindConfig.DEFAULTS);
            assertEquals(String.valueOf(expected), String.valueOf(value.getDefault()),
                    "spec default must equal WindConfig.DEFAULTS at " + key);
        }
    }

    @Test
    void keysAreExactlyTheWindPrefixedComponentNames() {
        final Set<String> keys = WindConfigLoader.definedKeys();
        assertEquals(25, keys.size());
        for (final String key : keys) {
            org.junit.jupiter.api.Assertions.assertTrue(key.startsWith("wind."),
                    "key must live under the wind. prefix: " + key);
        }
        // spot checks against the §6 table order
        final java.util.List<String> ordered = java.util.List.copyOf(keys);
        assertEquals("wind.enabled", ordered.get(0));
        assertEquals("wind.debugLogging", ordered.get(24));
    }

    @Test
    void unknownKeyReturnsNull() {
        assertNull(WindConfigLoader.configValue("wind.nope"));
        assertNull(WindConfigLoader.configValue("rho"));
    }

    @Test
    void currentIsDefaultsBeforeAnyConfigLoad() {
        assertSame(WindConfig.DEFAULTS, WindConfigLoader.current());
    }

    @Test
    void refreshWithoutLoadedSpecIsNoop() {
        // No FML runtime in unit tests → spec never loaded → refresh must be
        // a safe no-op that keeps the defaults (and must not throw).
        assertFalse(WindConfigLoader.SPEC.isLoaded());
        WindConfigLoader.refresh();
        assertSame(WindConfig.DEFAULTS, WindConfigLoader.current());
    }
}
