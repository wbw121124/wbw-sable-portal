package org.wbwdxh.wbw_sable_portals.wind;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * wind.md §8.1 (Bernoulli formula sampling) and §8.2 (force
 * discretisation) test cases.
 */
class WindFormulaTest {

    private static final WindConfig CFG = WindConfig.DEFAULTS;

    // ---------------- §8.1 公式采样 ----------------

    @Test
    void zeroDeltaPIsSilent() {
        assertEquals(0.0, WindFormula.windSpeed(0.0, CFG));
    }

    @Test
    void belowEpsilonIsSilent() {
        // |0.0049| < ε(0.005) → silent
        assertEquals(0.0, WindFormula.windSpeed(0.0049, CFG));
    }

    @Test
    void exactlyAtEpsilonIsActive() {
        // strict-less-than semantics (§2.3): |ΔP| = ε must NOT be silent
        // expected: 0.35 · √(2·0.005·101325 / 1.225) = 10.0660…
        final double v = WindFormula.windSpeed(0.005, CFG);
        assertEquals(10.06, v, 0.01);
        assertTrue(v > 0.0);
    }

    @Test
    void normalValue() {
        // 0.35 · √(2·0.01·101325 / 1.225) = 14.2355…
        assertEquals(14.23, WindFormula.windSpeed(0.01, CFG), 0.01);
    }

    @Test
    void negativeDeltaPReversesSign() {
        final double v = WindFormula.windSpeed(-0.01, CFG);
        assertTrue(v < 0.0, "negative ΔP must blow towards the A side");
        assertEquals(-14.23, v, 0.01);
    }

    @Test
    void largeDeltaPClampedToMaxWindSpeed() {
        // raw value ≈ 142.36 m/s → clamped to maxWindSpeed = 50
        assertEquals(CFG.maxWindSpeed(), WindFormula.windSpeed(1.0, CFG));
    }

    @Test
    void kZeroGivesZero() {
        final WindConfig c = WindConfig.fromMap(Map.of("wind.k", "0"));
        assertEquals(0.0, WindFormula.windSpeed(0.5, c));
    }

    @Test
    void speedScalesWithSqrtOfDeltaP() {
        final double v1 = WindFormula.windSpeed(0.01, CFG);
        final double v2 = WindFormula.windSpeed(0.02, CFG);
        // doubling ΔP multiplies |v| by √2
        assertEquals(Math.sqrt(2.0), v2 / v1, 1e-9);
    }

    // ---------------- §8.2 力与离散化 ----------------

    @Test
    void basicDrag() {
        // F = ½·1.225·1·1·10² = 61.25 N
        final WindVec3 f = WindFormula.dragForce(new WindVec3(10, 0, 0), 1.0, CFG);
        assertEquals(61.25, f.x(), 1e-9);
        assertEquals(0.0, f.y());
        assertEquals(0.0, f.z());
    }

    @Test
    void forceDiscretisesToTickDeltaVelocity() {
        final WindVec3 f = new WindVec3(61.25, 0, 0);
        // a = F/m = 61.25/60 = 1.020833…
        final WindVec3 a = WindFormula.clampedAcceleration(f, CFG);
        assertEquals(61.25 / 60.0, a.x(), 1e-9);
        // Δv = a·Δt = a/20 = 0.0510416…
        final WindVec3 dv = WindFormula.tickDeltaVelocity(f, CFG);
        assertEquals(61.25 / 60.0 / 20.0, dv.x(), 1e-9);
    }

    @Test
    void entityMatchingWindFeelsNoForce() {
        // v_rel = û·10 − (10,0,0) = 0 → F = 0
        final WindVec3 rel = WindFormula.relativeWind(new WindVec3(1, 0, 0), 10.0, new WindVec3(10, 0, 0));
        assertTrue(rel.isZero());
        assertTrue(WindFormula.dragForce(rel, 1.0, CFG).isZero());
    }

    @Test
    void projectedAreaHorizontalBlow() {
        // 0.6×1.8×0.6 box, flow along x → h·d = 1.08
        assertEquals(1.08, WindFormula.projectedArea(new WindVec3(1, 0, 0), 0.6, 1.8, 0.6), 1e-12);
    }

    @Test
    void projectedAreaVerticalBlow() {
        // flow along y → w·d = 0.36
        assertEquals(0.36, WindFormula.projectedArea(new WindVec3(0, 1, 0), 0.6, 1.8, 0.6), 1e-12);
    }

    @Test
    void accelerationIsClamped() {
        // F = 3000 N on 60 kg → a = 50 m/s² → capped at 20 m/s²
        final WindVec3 f = new WindVec3(3000, 0, 0);
        final WindVec3 a = WindFormula.clampedAcceleration(f, CFG);
        assertEquals(CFG.maxAcceleration(), a.x(), 1e-12);
        // Δv = 20 · 1/20 = 1.0 m/s per tick
        final WindVec3 dv = WindFormula.tickDeltaVelocity(f, CFG);
        assertEquals(1.0, dv.x(), 1e-12);
    }

    @Test
    void nonFiniteInputsAreSkipped() {
        // NaN ΔP → silent
        assertEquals(0.0, WindFormula.windSpeed(Double.NaN, CFG));

        // NaN in the entity velocity → v_rel skipped (≡ empty/zero vector)
        final WindVec3 rel = WindFormula.relativeWind(new WindVec3(1, 0, 0), 10.0,
                new WindVec3(Double.NaN, 0, 0));
        assertTrue(rel.isZero());

        // non-finite drag / force inputs never produce NaN displacement
        final WindVec3 f = WindFormula.dragForce(new WindVec3(Double.NaN, 0, 0), 1.0, CFG);
        assertTrue(f.isZero());
        final WindVec3 dv = WindFormula.tickDeltaVelocity(
                new WindVec3(Double.POSITIVE_INFINITY, 0, 0), CFG);
        assertTrue(dv.isFinite());
        assertTrue(dv.isZero());
    }

    @Test
    void structureForceAndImpulse() {
        // F_s = ½·ρ·Cd·(w·h)·V₀² = 0.5·1.225·1·6·14.23² ≈ 744.16 N
        final double expectedF = 0.5 * 1.225 * 1.0 * (2.0 * 3.0) * 14.23 * 14.23;
        final double f = WindFormula.structureForceMagnitude(2, 3, 14.23, CFG);
        assertEquals(expectedF, f, 1e-9);

        // J = F_s · Δt, Δt = 1/20 → ≈ 37.21 N·s
        final WindVec3 j = WindFormula.structureImpulse(
                new WindVec3(1, 0, 0), 2, 3, 14.23, CFG, 1.0 / 20.0);
        assertEquals(expectedF / 20.0, j.length(), 1e-9);
        assertTrue(j.x() > 0.0, "impulse follows the flow direction");
    }

    @Test
    void structureForceRejectsDegenerateDoor() {
        // scaled door with non-positive size → no structural force (§7.4)
        assertEquals(0.0, WindFormula.structureForceMagnitude(0.0, 3, 10.0, CFG));
        assertEquals(0.0, WindFormula.structureForceMagnitude(2, -1, 10.0, CFG));
        assertEquals(0.0, WindFormula.structureForceMagnitude(2, 3, Double.NaN, CFG));
    }
}
