package org.wbwdxh.wbw_sable_portals.wind;

/**
 * Pure send-decision logic for the {@code wind_state_s2c} packet
 * (wind.md §4.3): change-triggered sends plus a 1 Hz heartbeat.
 *
 * <p>No networking here — the caller (later M3 wiring) evaluates this
 * predicate each tick and encodes the packet when it returns {@code true}.</p>
 */
public final class WindSyncPolicy {

    private WindSyncPolicy() {
    }
    /**
     * Decides whether the current state must be sent now.
     *
     * <p>Rules (wind.md §4.3):</p>
     * <ul>
     *   <li>no previous state → send (initial snapshot);</li>
     *   <li>{@code active} flipped → send (activation, or the single
     *       active=0 termination packet);</li>
     *   <li>while active: direction flipped, {@code |Δv0| ≥ syncVelocityEpsilon},
     *       {@code |ΔΔP| ≥ pressureEpsilon}, or
     *       {@code tick − lastSentTick ≥ heartbeatInterval} → send.</li>
     * </ul>
     *
     * @param previous    last state the caller sent; {@code null} on first run
     * @param current     this tick's authoritative state
     * @param tick        current server game time
     * @param lastSentTick the tick the caller last sent a packet on
     * @param cfg         config (syncVelocityEpsilon / pressureEpsilon /
     *                    heartbeatInterval)
     * @return {@code true} when a packet must be sent this tick
     */
    public static boolean shouldSend(
            final WindState previous, final WindState current,
            final long tick, final long lastSentTick, final WindConfig cfg) {
        if (current == null) {
            return false;
        }
        if (previous == null) {
            return true;
        }
        if (previous.active() != current.active()) {
            return true;
        }
        if (!current.active()) {
            // inactive and unchanged → silent (the termination packet was
            // already sent by the active flip above)
            return false;
        }
        if (previous.flowAtoB() != current.flowAtoB()) {
            return true;
        }
        if (Math.abs(current.v0() - previous.v0()) >= cfg.syncVelocityEpsilon()) {
            return true;
        }
        if (Math.abs(current.deltaPAtm() - previous.deltaPAtm()) >= cfg.pressureEpsilon()) {
            return true;
        }
        return tick - lastSentTick >= cfg.heartbeatInterval();
    }

    /**
     * Client-side ordering guard: a packet is applied only when its
     * {@code serverTick} is strictly newer than the last applied one
     * (stale/out-of-order packets are dropped, wind.md §4.3).
     */
    public static boolean acceptIncoming(final long lastAppliedTick, final long packetTick) {
        return packetTick > lastAppliedTick;
    }
}
