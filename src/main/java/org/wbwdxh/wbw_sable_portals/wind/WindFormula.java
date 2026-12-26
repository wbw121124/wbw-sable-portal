package org.wbwdxh.wbw_sable_portals.wind;

/**
 * Pure wind physics formulas of wind.md §1 (formulas 1–7), free of any
 * game/mod dependency.
 *
 * <p>Units: pressure in atm (converted with {@link #ATM_TO_PA}), density in
 * kg/m³, speeds in m/s, forces in N, impulses in N·s, time in s
 * (wind.md header unit convention, closed as T4 by spike-s2).</p>
 *
 * <p>NaN/Infinity safety: every entry point returns a benign value
 * (0.0 / {@link WindVec3#ZERO}) instead of propagating non-finite numbers
 * (wind.md §7.3).</p>
 */
public final class WindFormula {

    /** 1 atm = 101 325 Pa (wind.md header; unit basis: spike-s2 T4). */
    public static final double ATM_TO_PA = 101_325.0;

    /** One game tick = 1/20 s — the force discretisation step (§1.3). */
    public static final double TICK_SECONDS = 1.0 / 20.0;

    private WindFormula() {
    }

    /**
     * Formula 1 — Bernoulli wind speed through the portal.
     *
     * <p>{@code v = sgn(ΔP) · k · √(2·|ΔP|·101325 / ρ)}, silently zero when
     * {@code |ΔP| < ε} (strict, wind.md §2.3) and clamped to
     * {@code maxWindSpeed}.</p>
     *
     * @param deltaPAtm signed pressure difference P_A − P_B in atm
     * @return signed wind speed in m/s; 0.0 for silent/non-finite input
     */
    public static double windSpeed(final double deltaPAtm, final WindConfig cfg) {
        if (!Double.isFinite(deltaPAtm)) {
            return 0.0;
        }
        if (Math.abs(deltaPAtm) < cfg.pressureEpsilon()) {
            return 0.0;
        }
        double v = cfg.k() * Math.sqrt(2.0 * Math.abs(deltaPAtm) * ATM_TO_PA / cfg.rho());
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        v = Math.min(v, cfg.maxWindSpeed());
        return Math.copySign(v, deltaPAtm);
    }

    /**
     * Formula 2 — wind speed relative to an entity: {@code v_rel = û·V − v_e}.
     *
     * @param fieldDirUnit unit direction of the field at the sample point
     * @param speed        field speed V(t) in m/s (signed ok)
     * @param entityVelocity the entity's current velocity
     * @return relative velocity, or {@link WindVec3#ZERO} if any input is
     *         non-finite (caller skips this tick)
     */
    public static WindVec3 relativeWind(final WindVec3 fieldDirUnit, final double speed, final WindVec3 entityVelocity) {
        if (fieldDirUnit == null || entityVelocity == null
                || !fieldDirUnit.isFinite() || !entityVelocity.isFinite()
                || !Double.isFinite(speed)) {
            return WindVec3.ZERO;
        }
        final WindVec3 rel = fieldDirUnit.scale(speed).sub(entityVelocity);
        return rel.isFinite() ? rel : WindVec3.ZERO;
    }

    /**
     * Formula 3 — quadratic drag: {@code F = ½·ρ·Cd·A_proj·|v_rel|·v_rel}.
     *
     * @param vRel      relative wind velocity (formula 2)
     * @param areaProj  projected area A_proj in m² (formula 4)
     * @return drag force vector in N, or {@link WindVec3#ZERO} when skipped
     */
    public static WindVec3 dragForce(final WindVec3 vRel, final double areaProj, final WindConfig cfg) {
        if (vRel == null || !vRel.isFinite() || !Double.isFinite(areaProj) || areaProj < 0.0) {
            return WindVec3.ZERO;
        }
        final double speed = vRel.length();
        if (!Double.isFinite(speed) || speed == 0.0) {
            return WindVec3.ZERO;
        }
        final double magnitude = 0.5 * cfg.rho() * cfg.dragCoefficient() * areaProj * speed * speed;
        if (!Double.isFinite(magnitude)) {
            return WindVec3.ZERO;
        }
        final WindVec3 force = vRel.scale(magnitude / speed);
        return force.isFinite() ? force : WindVec3.ZERO;
    }

    /**
     * Formula 4 — area of the AABB (w×h×d) projected onto the plane ⊥ flow:
     * {@code A = |ûx|·(h·d) + |ûy|·(w·d) + |ûz|·(w·h)}.
     *
     * @param dirUnit unit flow direction
     * @param w entity bounding-box width (x extent)
     * @param h entity bounding-box height (y extent)
     * @param d entity bounding-box depth (z extent)
     * @return projected area in m², 0.0 for invalid input
     */
    public static double projectedArea(final WindVec3 dirUnit, final double w, final double h, final double d) {
        if (dirUnit == null || !dirUnit.isFinite()
                || !Double.isFinite(w) || !Double.isFinite(h) || !Double.isFinite(d)
                || w < 0.0 || h < 0.0 || d < 0.0) {
            return 0.0;
        }
        final WindVec3 u = dirUnit.normalizedOrZero();
        if (u.isZero()) {
            return 0.0;
        }
        return Math.abs(u.x()) * (h * d) + Math.abs(u.y()) * (w * d) + Math.abs(u.z()) * (w * h);
    }

    /**
     * Formula 5 — acceleration from force: {@code a = F / m}.
     *
     * @return acceleration in m/s², or {@link WindVec3#ZERO} for invalid input
     */
    public static WindVec3 acceleration(final WindVec3 force, final double mass) {
        if (force == null || !force.isFinite() || !Double.isFinite(mass) || mass <= 0.0) {
            return WindVec3.ZERO;
        }
        final WindVec3 a = force.scale(1.0 / mass);
        return a.isFinite() ? a : WindVec3.ZERO;
    }

    /**
     * Formula 5 + clamp — acceleration capped at {@code maxAcceleration}
     * (wind.md §1.3 / config #12).
     */
    public static WindVec3 clampedAcceleration(final WindVec3 force, final WindConfig cfg) {
        final WindVec3 a = acceleration(force, cfg.entityMass());
        final double magnitude = a.length();
        final double cap = cfg.maxAcceleration();
        if (magnitude > cap && magnitude > 0.0) {
            return a.scale(cap / magnitude);
        }
        return a;
    }

    /**
     * Formula 6 — per-tick velocity change: {@code Δv = clamp(a, maxAccel) · Δt}
     * with {@code Δt = 1/20 s}. Add the result to the entity's velocity once
     * per server tick (wind.md §1.3).
     */
    public static WindVec3 tickDeltaVelocity(final WindVec3 force, final WindConfig cfg) {
        final WindVec3 dv = clampedAcceleration(force, cfg).scale(TICK_SECONDS);
        return dv.isFinite() ? dv : WindVec3.ZERO;
    }

    /**
     * Formula 7 (scalar) — wind force on a portal-attached Sable structure:
     * {@code F_s = ½·ρ·Cd·(w·h)·V₀²·structureForceScale}, where w·h is the
     * door rectangle's world-unit area including scaling (wind.md §7.4).
     *
     * @return force magnitude in N, 0.0 for invalid input (no attachment,
     *         scaled door with non-positive size, non-finite values)
     */
    public static double structureForceMagnitude(
            final double doorWidth, final double doorHeight, final double v0, final WindConfig cfg) {
        if (!Double.isFinite(doorWidth) || !Double.isFinite(doorHeight) || !Double.isFinite(v0)
                || doorWidth <= 0.0 || doorHeight <= 0.0 || v0 < 0.0) {
            return 0.0;
        }
        final double area = doorWidth * doorHeight;
        final double magnitude =
                0.5 * cfg.rho() * cfg.dragCoefficient() * area * v0 * v0 * cfg.structureForceScale();
        return Double.isFinite(magnitude) ? magnitude : 0.0;
    }

    /**
     * Formula 7 (vector) — structure impulse {@code J = F_s · Δt} along the
     * flow direction; feed it to Sable's {@code applyAndRecordPointForce}
     * after the global → plot-local transform (wind.md §1.4 / spike-s2 T2).
     *
     * @param flowDirUnit unit flow direction at the door mouth (§1.2)
     * @param dt          impulse window in s (the event's timeStep)
     * @return impulse vector, or {@link WindVec3#ZERO} for invalid input
     */
    public static WindVec3 structureImpulse(
            final WindVec3 flowDirUnit, final double doorWidth, final double doorHeight,
            final double v0, final WindConfig cfg, final double dt) {
        final double magnitude = structureForceMagnitude(doorWidth, doorHeight, v0, cfg);
        if (magnitude == 0.0 || !Double.isFinite(dt) || flowDirUnit == null) {
            return WindVec3.ZERO;
        }
        final WindVec3 dir = flowDirUnit.normalizedOrZero();
        if (dir.isZero()) {
            return WindVec3.ZERO;
        }
        final WindVec3 impulse = dir.scale(magnitude * dt);
        return impulse.isFinite() ? impulse : WindVec3.ZERO;
    }
}
