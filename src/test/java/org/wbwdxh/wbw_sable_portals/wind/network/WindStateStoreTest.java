package org.wbwdxh.wbw_sable_portals.wind.network;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.wbwdxh.wbw_sable_portals.wind.WindState;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WindStateStore tests: ordering semantics (wind.md §4.3 / §8.6 reuse of
 * {@code WindSyncPolicy.acceptIncoming}), overwrite rules, inactive retention
 * and lifecycle operations.
 */
class WindStateStoreTest {

    private final WindStateStore store = new WindStateStore();

    private static final WindState ACTIVE = new WindState(true, true, 10.0, 0.02);
    private static final WindState INACTIVE = WindState.INACTIVE;

    /**
     * States travel as floats on the wire (wind.md §4.2), so a double round
     * trip loses precision (0.02 → 0.02f → 0.0200000003). Compare with
     * wire tolerance; flags are exact.
     */
    private static void assertStateEquals(final WindState expected, final WindState actual) {
        assertNotNull(actual);
        assertEquals(expected.active(), actual.active());
        assertEquals(expected.flowAtoB(), actual.flowAtoB());
        assertEquals(expected.v0(), actual.v0(), 1e-6);
        assertEquals(expected.deltaPAtm(), actual.deltaPAtm(), 1e-6);
    }

    @AfterEach
    void resetSharedInstance() {
        // handleClient writes to the shared instance — never leak between tests
        WindStateStore.INSTANCE.clear();
    }

    @Test
    void firstPacketAlwaysApplied() {
        final WindStatePayload payload = WindStatePayload.of(7, ACTIVE, 100L);
        assertTrue(store.apply(payload));
        assertStateEquals(ACTIVE, store.get(7));
        assertEquals(100L, store.lastTick(7));
        assertEquals(1, store.size());
        assertTrue(store.contains(7));
    }

    @Test
    void stalePacketRejected() {
        store.apply(WindStatePayload.of(7, ACTIVE, 100L));
        // older tick with different state → rejected, original kept
        final WindState older = new WindState(true, false, 1.0, 0.01);
        assertFalse(store.apply(WindStatePayload.of(7, older, 99L)));
        assertStateEquals(ACTIVE, store.get(7));
        assertEquals(100L, store.lastTick(7));
    }

    @Test
    void duplicateTickRejected() {
        store.apply(WindStatePayload.of(7, ACTIVE, 100L));
        assertFalse(store.apply(WindStatePayload.of(7, INACTIVE, 100L)));
        assertStateEquals(ACTIVE, store.get(7));
    }

    @Test
    void newerPacketReplaces() {
        store.apply(WindStatePayload.of(7, ACTIVE, 100L));
        final WindState flipped = new WindState(true, false, 14.23, 0.01);
        assertTrue(store.apply(WindStatePayload.of(7, flipped, 101L)));
        assertStateEquals(flipped, store.get(7));
        assertEquals(101L, store.lastTick(7));
    }

    @Test
    void portalsAreIndependent() {
        store.apply(WindStatePayload.of(1, ACTIVE, 100L));
        // stale for portal 1 does not affect portal 2
        assertFalse(store.apply(WindStatePayload.of(1, INACTIVE, 50L)));
        assertTrue(store.apply(WindStatePayload.of(2, ACTIVE, 60L)));
        assertEquals(2, store.size());
    }

    @Test
    void inactiveStateKeptForEffectShutdown() {
        // termination packet must be stored so the client stops effects (§4.3)
        assertTrue(store.apply(WindStatePayload.of(7, INACTIVE, 200L)));
        final WindState state = store.get(7);
        assertNotNull(state);
        assertFalse(state.active());
    }

    @Test
    void missingPortalReturnsNullOrFallback() {
        assertNull(store.get(42));
        assertNull(store.lastTick(42));
        assertFalse(store.contains(42));
        assertFalse(store.remove(42));
        assertEquals(ACTIVE, store.getOrDefault(42, ACTIVE));
    }

    @Test
    void lifecycleRemoveClearSnapshotIds() {
        store.apply(WindStatePayload.of(1, ACTIVE, 10L));
        store.apply(WindStatePayload.of(2, INACTIVE, 11L));

        final Map<Integer, WindState> snapshot = store.snapshot();
        assertEquals(2, snapshot.size());
        assertStateEquals(ACTIVE, snapshot.get(1));
        assertFalse(snapshot.get(2).active());
        assertEquals(java.util.Set.of(1, 2), store.ids());

        assertTrue(store.remove(1));
        assertEquals(1, store.size());
        store.clear();
        assertEquals(0, store.size());
        assertTrue(store.snapshot().isEmpty());
    }

    @Test
    void nullPayloadRejected() {
        assertFalse(store.apply(null));
        assertEquals(0, store.size());
    }

    @Test
    void handleClientAppliesToSharedInstance() {
        WindStatePayload.handleClient(WindStatePayload.of(9, ACTIVE, 500L), null);
        assertStateEquals(ACTIVE, WindStateStore.INSTANCE.get(9));
    }
}
