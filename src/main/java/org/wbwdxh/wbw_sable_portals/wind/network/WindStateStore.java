package org.wbwdxh.wbw_sable_portals.wind.network;

import org.wbwdxh.wbw_sable_portals.wind.WindState;
import org.wbwdxh.wbw_sable_portals.wind.WindSyncPolicy;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Client-side memory table {@code portalEntityId → (WindState, serverTick)}
 * backing the {@code wind_state_s2c} packet (wind.md §4.2/§4.3).
 *
 * <p><b>Stale-packet guard:</b> a payload is applied only when its
 * {@code serverTick} is strictly newer than the stored one for that portal —
 * the same rule as {@link WindSyncPolicy#acceptIncoming}, reused here; a
 * brand-new portal id always accepts its first packet.</p>
 *
 * <p>Inactive states are kept (not removed): the client needs them to stop
 * particles/sound for that portal. All methods are synchronised; consumers
 * should read {@link #snapshot()} on the client main thread. The shared
 * instance {@link #INSTANCE} is wired by
 * {@link WindStatePayload#handleClient}.</p>
 */
public final class WindStateStore {

    /** Shared instance used by the payload handler. */
    public static final WindStateStore INSTANCE = new WindStateStore();

    private record Entry(WindState state, long tick) {
    }

    private final Map<Integer, Entry> entries = new LinkedHashMap<>();

    /**
     * Applies one payload.
     *
     * @return {@code true} when stored, {@code false} when rejected as a
     *         stale/duplicate packet (or {@code null})
     */
    public synchronized boolean apply(final WindStatePayload payload) {
        if (payload == null) {
            return false;
        }
        final int id = payload.portalEntityId();
        final Entry existing = entries.get(id);
        if (existing != null
                && !WindSyncPolicy.acceptIncoming(existing.tick(), payload.serverTick())) {
            return false;
        }
        entries.put(id, new Entry(payload.toWindState(), payload.serverTick()));
        return true;
    }

    /**
     * Latest state for a portal, or {@code null} when unknown (never stale —
     * rejected packets do not overwrite).
     */
    public synchronized WindState get(final int portalEntityId) {
        final Entry entry = entries.get(portalEntityId);
        return entry == null ? null : entry.state();
    }

    /** Server tick of the stored packet for diagnostics/tests. */
    public synchronized Long lastTick(final int portalEntityId) {
        final Entry entry = entries.get(portalEntityId);
        return entry == null ? null : entry.tick();
    }

    public synchronized WindState getOrDefault(final int portalEntityId, final WindState fallback) {
        final WindState state = get(portalEntityId);
        return state != null ? state : fallback;
    }

    public synchronized boolean remove(final int portalEntityId) {
        return entries.remove(portalEntityId) != null;
    }

    public synchronized void clear() {
        entries.clear();
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized boolean contains(final int portalEntityId) {
        return entries.containsKey(portalEntityId);
    }

    /** Immutable copy of {@code id → state} for render-side iteration. */
    public synchronized Map<Integer, WindState> snapshot() {
        final Map<Integer, WindState> copy = new LinkedHashMap<>(entries.size() * 2);
        entries.forEach((id, entry) -> copy.put(id, entry.state()));
        return Collections.unmodifiableMap(copy);
    }

    /** Known portal ids (immutable copy; for diagnostics/tests). */
    public synchronized Set<Integer> ids() {
        return Set.copyOf(entries.keySet());
    }
}
