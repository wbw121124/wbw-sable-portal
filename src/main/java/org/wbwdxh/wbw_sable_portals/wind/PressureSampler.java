package org.wbwdxh.wbw_sable_portals.wind;

/**
 * Pure part of the ΔP sampling pipeline (wind.md §2, formulas 8–10).
 *
 * <p>Pressure values are <b>injected</b> through {@link PressureQuery} so
 * this layer keeps its zero-dependency guarantee; the integration wrapper
 * (later M3) implements the query as
 * {@code DimensionPhysicsData.getAirPressure(level,
 * SableCompanion.projectOutOfSubLevel(level, pos))} — spike-s2 T1.</p>
 *
 * <p><b>Call convention (T1/T3):</b> the caller must pass <b>global</b>
 * coordinates, i.e. every point projected out of its Sable sub-level plot
 * before invoking {@code sample} — never raw plot-local Y.</p>
 */
public final class PressureSampler {

    private PressureSampler() {
    }

    /**
     * Injected pressure lookup. Implementations must be side-effect free and
     * return a finite value in atm, or NaN to signal "unknown".
     *
     * @param dimensionId dimension key of the sampled side
     * @param globalPos   already-projected global sample position
     */
    @FunctionalInterface
    public interface PressureQuery {
        double pressureAtm(String dimensionId, WindVec3 globalPos);
    }

    /**
     * Result of a two-sided sample.
     *
     * @param pressureA    P_A in atm (NaN when skipped)
     * @param pressureB    P_B in atm (NaN when skipped)
     * @param deltaPAtm    P_A − P_B in atm (0.0 when skipped)
     * @param active       {@code true} iff {@code |ΔP| ≥ ε} (wind.md §2.3:
     *                    strict-less-than ⇒ silent)
     */
    public record SampledPressure(double pressureA, double pressureB, double deltaPAtm, boolean active) {

        /** Skipped sample (non-finite input) — treated as wind-off. */
        public static final SampledPressure SKIP =
                new SampledPressure(Double.NaN, Double.NaN, 0.0, false);
    }

    /**
     * Formula 8 — sample point on one side: {@code S = C + n̂ · offset}.
     *
     * @param center     mouth centre in global coordinates
     * @param normalUnit unit outward normal (will be normalised defensively)
     * @param offset     {@code cfg.sampleOffset()} distance along the normal
     * @return the sample point, or {@code null} when the input is degenerate
     *         (caller skips this side — wind.md §7.3/§7.7)
     */
    public static WindVec3 samplePoint(final WindVec3 center, final WindVec3 normalUnit, final double offset) {
        if (center == null || normalUnit == null || !center.isFinite()
                || !normalUnit.isFinite() || !Double.isFinite(offset)) {
            return null;
        }
        final WindVec3 n = normalUnit.normalizedOrZero();
        if (n.isZero()) {
            return null;
        }
        final WindVec3 point = center.add(n.scale(offset));
        return point.isFinite() ? point : null;
    }

    /**
     * Formulas 9–10 — sample both sides and apply the ε rule.
     *
     * @param query    injected pressure lookup (spike-s2 T1 wrapper)
     * @param dimA     dimension of the A side
     * @param globalA  projected global sample position of the A side
     * @param dimB     dimension of the B side
     * @param globalB  projected global sample position of the B side
     * @param cfg      config (pressureEpsilon)
     * @return the sampled pressures; {@link SampledPressure#SKIP} when any
     *         input or returned pressure is non-finite (wind.md §7.3)
     */
    public static SampledPressure sample(
            final PressureQuery query,
            final String dimA, final WindVec3 globalA,
            final String dimB, final WindVec3 globalB,
            final WindConfig cfg) {
        if (query == null || dimA == null || dimB == null
                || globalA == null || globalB == null
                || !globalA.isFinite() || !globalB.isFinite()) {
            return SampledPressure.SKIP;
        }
        final double pA = query.pressureAtm(dimA, globalA);
        final double pB = query.pressureAtm(dimB, globalB);
        if (!Double.isFinite(pA) || !Double.isFinite(pB)) {
            return SampledPressure.SKIP;
        }
        final double deltaP = pA - pB;
        if (!Double.isFinite(deltaP)) {
            return SampledPressure.SKIP;
        }
        final boolean active = Math.abs(deltaP) >= cfg.pressureEpsilon();
        return new SampledPressure(pA, pB, deltaP, active);
    }
}
