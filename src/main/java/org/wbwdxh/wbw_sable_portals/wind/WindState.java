package org.wbwdxh.wbw_sable_portals.wind;

/**
 * Authoritative wind state of one portal pair (wind.md §4.2/§4.3).
 *
 * <p>This is the logical content of the {@code wind_state_s2c} packet; the
 * packet codec (entity id / flags / server tick) is wired up in a later M3
 * milestone. Non-finite {@code v0}/{@code deltaPAtm} are sanitised to
 * {@code 0.0} so a bad sample can never poison the sync comparison.</p>
 *
 * @param active      whether the wind is currently blowing ({@code |ΔP| ≥ ε})
 * @param flowAtoB    flow direction bit: {@code true} = A side → B side (ΔP &gt; 0)
 * @param v0          wind speed magnitude at the portal mouth, m/s (≥ 0)
 * @param deltaPAtm   signed pressure difference P_A − P_B in atm
 */
public record WindState(boolean active, boolean flowAtoB, double v0, double deltaPAtm) {

    /** Convenience constant for "wind off". */
    public static final WindState INACTIVE = new WindState(false, false, 0.0, 0.0);

    public WindState {
        if (!Double.isFinite(v0) || v0 < 0.0) {
            v0 = 0.0;
        }
        if (!Double.isFinite(deltaPAtm)) {
            deltaPAtm = 0.0;
        }
    }
}
