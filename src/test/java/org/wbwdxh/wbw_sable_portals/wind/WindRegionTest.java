package org.wbwdxh.wbw_sable_portals.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * wind.md §8.3 (cone region geometry) test cases.
 */
class WindRegionTest {

    private static final WindConfig CFG = WindConfig.DEFAULTS;

    /** Axis-aligned door at the origin: n̂=(0,0,1), û=(1,0,0), v̂=(0,1,0). */
    private static WindRegion region(final double w, final double h) {
        return WindRegion.create(
                new WindVec3(0, 0, 0),
                new WindVec3(0, 0, 1),
                new WindVec3(1, 0, 0),
                new WindVec3(0, 1, 0),
                w, h, CFG);
    }

    @Test
    void lengthIsMinOfMaxSideAndCap() {
        // L = min(8, max(2,3)) = 3
        assertEquals(3.0, region(2, 3).length());
        // L = min(8, max(16,4)) = 8 (cap生效)
        assertEquals(8.0, region(16, 4).length());
    }

    @Test
    void mouthSectionEqualsDoorRectAndTapersOutward() {
        final WindRegion r = region(2, 3);
        // t=0:截面恰为门矩形 (公式12)
        assertEquals(2.0, r.sectionWidthAt(0), 1e-12);
        assertEquals(3.0, r.sectionHeightAt(0), 1e-12);
        // t=L/2=1.5, β=0.25: w(t)=2·(1+0.25·0.5)=2.25, h(t)=3·1.125=3.375
        assertEquals(2.25, r.sectionWidthAt(1.5), 1e-12);
        assertEquals(3.375, r.sectionHeightAt(1.5), 1e-12);
    }

    @Test
    void pointMembership() {
        final WindRegion r = region(2, 3); // L=3, mouth 2×3

        // 中心线 t=0.5 在区域内
        assertTrue(r.contains(new WindVec3(0, 0, 0.5)));
        // t=L 边界不含（§8.3 裁决：开区间 (0, L)）
        assertFalse(r.contains(new WindVec3(0, 0, 3)));
        // t>L 排除
        assertFalse(r.contains(new WindVec3(0, 0, 4)));
        // 门平面另一侧 (t<0) 排除
        assertFalse(r.contains(new WindVec3(0, 0, -1)));

        // t=1.5 处半宽 = 1.125：|x|=1.1 在内，|x|=1.2 排除，边界 |x|=1.125 在内
        assertTrue(r.contains(new WindVec3(1.1, 0, 1.5)));
        assertFalse(r.contains(new WindVec3(1.2, 0, 1.5)));
        assertTrue(r.contains(new WindVec3(1.125, 0, 1.5)));

        // t=0.1 处半高 = 1.5·(1+0.25·0.1/3) ≈ 1.5125：y=1.51 在内，y=1.6 排除
        assertTrue(r.contains(new WindVec3(0, 1.51, 0.1)));
        assertFalse(r.contains(new WindVec3(0, 1.6, 0.1)));
    }

    @Test
    void velocityProfileDecaysAlongAxis() {
        final WindRegion r = region(2, 3);
        // t=0 → V₀
        assertEquals(10.0, r.velocityAt(0, 10), 1e-12);
        // t=L → 0（出口）
        assertEquals(0.0, r.velocityAt(3, 10), 1e-12);
        // t>L → 0
        assertEquals(0.0, r.velocityAt(4, 10), 1e-12);
        // t=L/2: V₀·(1−0.5)^γ / (1+β·0.5)² = 10·0.5/1.125² ≈ 3.9506
        assertEquals(10 * 0.5 / (1.125 * 1.125), r.velocityAt(1.5, 10), 1e-12);
    }

    @Test
    void aabbIsConservativeForRotatedRegion() {
        final double s = Math.sqrt(0.5);
        final WindVec3 center = new WindVec3(5, 1, -2);
        final WindVec3 n = new WindVec3(0, 0, 1);
        final WindVec3 u = new WindVec3(s, s, 0);      // û 绕 n̂ 旋转 45°
        final WindVec3 v = new WindVec3(-s, s, 0);
        final WindRegion r = WindRegion.create(center, n, u, v, 2, 3, CFG);

        // 粗筛不得排除任何精确判定为内部的点
        int interiorCount = 0;
        for (final double t : new double[]{0.1, 1.5, 2.9}) {
            for (final double x : new double[]{-1.0, 0.0, 1.0}) {
                for (final double y : new double[]{-1.4, 0.0, 1.4}) {
                    final WindVec3 p = center.add(n.scale(t)).add(u.scale(x)).add(v.scale(y));
                    if (r.contains(p)) {
                        interiorCount++;
                        assertTrue(r.boundingBox().contains(p),
                                "AABB must not exclude interior point " + p);
                    }
                }
            }
        }
        assertEquals(27, interiorCount, "all sampled points must fall inside the cone");

        // AABB 是保守粗筛而非精确解：t=1.5 处 |x|=1.2 > w(t)/2=1.125 的点
        // 在区域外、但在 AABB 内
        final WindVec3 outOfSection = center.add(n.scale(1.5)).add(u.scale(1.2));
        assertFalse(r.contains(outOfSection));
        assertTrue(r.boundingBox().contains(outOfSection));
    }

    @Test
    void rejectsDegenerateInput() {
        // 非正门尺寸 → 不建区域（§7.4：缩放后 w≤0 的门禁用风）
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> region(0, 3));
        // 非有限中心 → 不建区域
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> WindRegion.create(
                        new WindVec3(Double.NaN, 0, 0),
                        new WindVec3(0, 0, 1), new WindVec3(1, 0, 0), new WindVec3(0, 1, 0),
                        2, 3, CFG));
    }
}
