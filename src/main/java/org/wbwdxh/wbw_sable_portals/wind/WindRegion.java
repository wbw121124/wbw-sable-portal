package org.wbwdxh.wbw_sable_portals.wind;

/**
 * One side's cone-shaped wind scope of a portal pair (wind.md §3, formulas
 * 11–14).
 *
 * <p>The region is defined in a local orthonormal frame anchored at the door
 * mouth centre {@code C}:</p>
 *
 * <pre>
 * R = { C + n̂·t + û·x + v̂·y | 0 &lt; t &lt; L, |x| ≤ w(t)/2, |y| ≤ h(t)/2 }
 * w(t) = w·(1 + β·t/L),  h(t) = h·(1 + β·t/L)          (formula 12)
 * L    = clamp(min(regionMaxLength, max(w, h)), 1, 32)  (formula 13)
 * V(t) = V₀·(1 − t/L)^γ / (1 + β·t/L)²                 (formula 14)
 * </pre>
 *
 * <p><b>Boundary convention:</b> the membership test uses the open interval
 * {@code 0 &lt; t &lt; L} — the mouth plane (t = 0) and the far end
 * (t = L) are excluded, matching the wind.md §8.3 test contract (§7.13's
 * "(0, L]" wording is superseded; the physical difference is measure-zero
 * and V(L) = 0 anyway).</p>
 *
 * <p>The caller must supply an orthonormal right-handed triad
 * (n̂ ⊥ û ⊥ v̂) in <b>global</b> coordinates — for a door attached to a
 * Sable sub-level, project the mouth centre/axes out of the plot first
 * (wind.md §2.1, spike-s2 T3).</p>
 */
public final class WindRegion {

    /** Membership-local coordinates (t along normal, x along û, y along v̂). */
    public record Local(double t, double x, double y) {
    }

    /** Axis-aligned bounding box used as the conservative broad-phase query. */
    public record Aabb(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ) {

        /** Conservative test: {@code true} never excludes an interior point. */
        public boolean contains(final WindVec3 p) {
            if (p == null || !p.isFinite()) {
                return false;
            }
            return p.x() >= minX && p.x() <= maxX
                    && p.y() >= minY && p.y() <= maxY
                    && p.z() >= minZ && p.z() <= maxZ;
        }
    }

    private final WindVec3 center;
    private final WindVec3 normal;
    private final WindVec3 axisU;
    private final WindVec3 axisV;
    private final double width;
    private final double height;
    private final double length;
    private final double taper;
    private final double falloff;

    private WindRegion(
            final WindVec3 center, final WindVec3 normal, final WindVec3 axisU, final WindVec3 axisV,
            final double width, final double height, final double length,
            final double taper, final double falloff) {
        this.center = center;
        this.normal = normal;
        this.axisU = axisU;
        this.axisV = axisV;
        this.width = width;
        this.height = height;
        this.length = length;
        this.taper = taper;
        this.falloff = falloff;
    }

    /**
     * Builds the region for one side of a portal.
     *
     * @param center  mouth centre C in global coordinates (already projected)
     * @param normal  unit outward normal n̂ (points away from the portal)
     * @param axisU   unit width axis û
     * @param axisV   unit height axis v̂
     * @param width   door rectangle width w in world units (scaled, §7.4)
     * @param height  door rectangle height h in world units (scaled)
     * @param cfg     source of regionMaxLength / regionTaper / velocityFalloff
     * @throws IllegalArgumentException on non-finite or non-positive input
     */
    public static WindRegion create(
            final WindVec3 center, final WindVec3 normal, final WindVec3 axisU, final WindVec3 axisV,
            final double width, final double height, final WindConfig cfg) {
        if (center == null || normal == null || axisU == null || axisV == null
                || !center.isFinite() || !normal.isFinite() || !axisU.isFinite() || !axisV.isFinite()
                || !Double.isFinite(width) || !Double.isFinite(height)
                || width <= 0.0 || height <= 0.0) {
            throw new IllegalArgumentException("WindRegion: invalid frame or door size");
        }
        final WindVec3 n = normal.normalizedOrZero();
        final WindVec3 u = axisU.normalizedOrZero();
        final WindVec3 v = axisV.normalizedOrZero();
        if (n.isZero() || u.isZero() || v.isZero()) {
            throw new IllegalArgumentException("WindRegion: degenerate axis");
        }

        // formula 13: L = min(regionMaxLength, max(w, h)), clamped to [1, 32]
        final double longSide = Math.max(width, height);
        final double rawLength = Math.min(cfg.regionMaxLength(), longSide);
        final double length = Math.max(1.0, Math.min(32.0, rawLength));

        return new WindRegion(center, n, u, v, width, height, length,
                cfg.regionTaper(), cfg.velocityFalloff());
    }

    public WindVec3 center() {
        return center;
    }

    /** Unit outward normal — also the field direction convention of §1.2. */
    public WindVec3 normal() {
        return normal;
    }

    public WindVec3 axisU() {
        return axisU;
    }

    public WindVec3 axisV() {
        return axisV;
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    /** Region length L (formula 13). */
    public double length() {
        return length;
    }

    public double taper() {
        return taper;
    }

    public double falloff() {
        return falloff;
    }

    /** Section width at depth t (formula 12). */
    public double sectionWidthAt(final double t) {
        return width * (1.0 + taper * t / length);
    }

    /** Section height at depth t (formula 12). */
    public double sectionHeightAt(final double t) {
        return height * (1.0 + taper * t / length);
    }

    /** Projects a global point into the local frame (t, x, y). */
    public Local toLocal(final WindVec3 p) {
        final WindVec3 d = p.sub(center);
        return new Local(d.dot(normal), d.dot(axisU), d.dot(axisV));
    }

    /**
     * Precise membership test (formula 11 with the open-interval convention
     * documented in the class javadoc). Non-finite points are outside.
     */
    public boolean contains(final WindVec3 p) {
        if (p == null || !p.isFinite()) {
            return false;
        }
        final Local l = toLocal(p);
        if (!Double.isFinite(l.t()) || !(l.t() > 0.0) || !(l.t() < length)) {
            return false;
        }
        final double halfW = sectionWidthAt(l.t()) * 0.5;
        final double halfH = sectionHeightAt(l.t()) * 0.5;
        return Math.abs(l.x()) <= halfW && Math.abs(l.y()) <= halfH;
    }

    /**
     * Formula 14 — wind speed magnitude at depth t:
     * {@code V(t) = V₀·(1 − t/L)^γ / (1 + β·t/L)²}.
     *
     * @return speed in m/s; 0.0 outside {@code [0, L]} or for non-finite input
     */
    public double velocityAt(final double t, final double v0) {
        if (!Double.isFinite(t) || !Double.isFinite(v0) || t < 0.0 || t >= length || v0 <= 0.0) {
            return 0.0;
        }
        final double base = 1.0 - t / length;
        if (base <= 0.0) {
            return 0.0;
        }
        final double denom = 1.0 + taper * t / length;
        final double v = v0 * Math.pow(base, falloff) / (denom * denom);
        return Double.isFinite(v) ? v : 0.0;
    }

    /**
     * Conservative world AABB of the cone (the convex hull of its 8 frame
     * corners). Used as the broad-phase entity query (wind.md §3.3); the
     * precise {@link #contains(WindVec3)} test is applied afterwards.
     */
    public Aabb boundingBox() {
        final double halfW0 = width * 0.5;
        final double halfH0 = height * 0.5;
        final double halfWL = sectionWidthAt(length) * 0.5;
        final double halfHL = sectionHeightAt(length) * 0.5;

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;

        final double[] depths = {0.0, length};
        final double[] halfW = {halfW0, halfWL};
        final double[] halfH = {halfH0, halfHL};
        for (int i = 0; i < 2; i++) {
            for (final double sx : new double[]{-1.0, 1.0}) {
                for (final double sy : new double[]{-1.0, 1.0}) {
                    final WindVec3 corner = center
                            .add(normal.scale(depths[i]))
                            .add(axisU.scale(sx * halfW[i]))
                            .add(axisV.scale(sy * halfH[i]));
                    minX = Math.min(minX, corner.x());
                    minY = Math.min(minY, corner.y());
                    minZ = Math.min(minZ, corner.z());
                    maxX = Math.max(maxX, corner.x());
                    maxY = Math.max(maxY, corner.y());
                    maxZ = Math.max(maxZ, corner.z());
                }
            }
        }
        return new Aabb(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
