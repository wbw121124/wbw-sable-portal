package org.wbwdxh.wbw_sable_portals.wind;

/**
 * Immutable 3D vector used by the zero-dependency wind math core.
 *
 * <p>Deliberately not JOML: the {@code wind} layer must stay free of any
 * game/mod dependency (see task-8 hard constraint). Integration code
 * converts to/from {@code org.joml.Vector3d} at the Sable/ImmPtl boundary.</p>
 */
public record WindVec3(double x, double y, double z) {

    public static final WindVec3 ZERO = new WindVec3(0.0, 0.0, 0.0);

    public static WindVec3 of(final double x, final double y, final double z) {
        return new WindVec3(x, y, z);
    }

    public WindVec3 add(final WindVec3 other) {
        return new WindVec3(x + other.x, y + other.y, z + other.z);
    }

    public WindVec3 sub(final WindVec3 other) {
        return new WindVec3(x - other.x, y - other.y, z - other.z);
    }

    public WindVec3 scale(final double s) {
        return new WindVec3(x * s, y * s, z * s);
    }

    public double dot(final WindVec3 other) {
        return x * other.x + y * other.y + z * other.z;
    }

    /** Right-handed cross product. */
    public WindVec3 cross(final WindVec3 other) {
        return new WindVec3(
                y * other.z - z * other.y,
                z * other.x - x * other.z,
                x * other.y - y * other.x);
    }

    public double lengthSquared() {
        return x * x + y * y + z * z;
    }

    public double length() {
        return Math.sqrt(lengthSquared());
    }

    /** {@code true} when every component is finite (no NaN, no ±Infinity). */
    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }

    public boolean isZero() {
        return x == 0.0 && y == 0.0 && z == 0.0;
    }

    /**
     * Unit vector in the same direction, or {@link #ZERO} when the length is
     * zero or non-finite (degenerate input never produces NaN).
     */
    public WindVec3 normalizedOrZero() {
        final double len = length();
        if (!Double.isFinite(len) || len == 0.0) {
            return ZERO;
        }
        return scale(1.0 / len);
    }

    @Override
    public String toString() {
        return String.format("(%.4f, %.4f, %.4f)", x, y, z);
    }
}
