package org.wbwdxh.wbw_sable_portals.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PressureSampler 纯逻辑测试（wind.md §2 的 ε 判定与公式 8 采样点）。
 *
 * <p><b>关于 wind.md §8.5（气压回退）：</b>本测试类<b>不覆盖</b> §8.5 ——
 * 回退逻辑（无配置维度 → {@code DimensionPhysicsData.getDefault} 惰性
 * {@code createDefault} 曲线）位于 Sable 的 {@code dev.ryanhcode.*} 类中，
 * 按 task-8 硬约束本测试层零外部依赖（不 import {@code dev.ryanhcode/}
 * {@code net.minecraft/} {@code qouteall/}），无法引用；该语义已由
 * spike-s2 §2.2 源码核实，运行时行为留待 M3 接线后的 runClient 冒烟
 * 验证（wind.md §9.2 U3）。本类注入假 PressureQuery，只测本层职责：
 * 投影后采样约定、ε 阈值、NaN 防护。</p>
 */
class PressureSamplerTest {

    private static final WindConfig CFG = WindConfig.DEFAULTS;

    private static WindVec3 pos(final double x, final double y, final double z) {
        return new WindVec3(x, y, z);
    }

    @Test
    void equalPressuresAreInactive() {
        final PressureSampler.SampledPressure r = PressureSampler.sample(
                (dim, p) -> 1.0,
                "minecraft:overworld", pos(0, 63, 0),
                "minecraft:the_nether", pos(0, 63, 0),
                CFG);
        assertFalse(r.active());
        assertEquals(0.0, r.deltaPAtm());
        assertEquals(1.0, r.pressureA());
        assertEquals(1.0, r.pressureB());
    }

    @Test
    void exactlyAtEpsilonIsActive() {
        // |ΔP| = ε 恰好激活（§2.3 严格小于才静默）
        final PressureSampler.SampledPressure r = PressureSampler.sample(
                (dim, p) -> "dim:a".equals(dim) ? 0.005 : 0.0,
                "dim:a", pos(0, 63, 0), "dim:b", pos(0, 63, 0), CFG);
        assertTrue(r.active());
        assertEquals(0.005, r.deltaPAtm());
    }

    @Test
    void belowEpsilonIsInactive() {
        final PressureSampler.SampledPressure r = PressureSampler.sample(
                (dim, p) -> "dim:a".equals(dim) ? 0.0049 : 0.0,
                "dim:a", pos(0, 63, 0), "dim:b", pos(0, 63, 0), CFG);
        assertFalse(r.active());
    }

    @Test
    void nonFiniteInputsAreSkipped() {
        // 采样点含 NaN → 跳过，查询器根本不被调用（§7.3/§7.7）
        final boolean[] called = {false};
        final PressureSampler.SampledPressure skipped = PressureSampler.sample(
                (dim, p) -> {
                    called[0] = true;
                    return 1.0;
                },
                "dim:a", pos(Double.NaN, 63, 0), "dim:b", pos(0, 63, 0), CFG);
        assertFalse(called[0]);
        assertFalse(skipped.active());

        // 查询器返回 NaN → 跳过（deltaP 归 0，pressure 记 NaN 供诊断）
        final PressureSampler.SampledPressure nan = PressureSampler.sample(
                (dim, p) -> Double.NaN,
                "dim:a", pos(0, 63, 0), "dim:b", pos(0, 63, 0), CFG);
        assertFalse(nan.active());
        assertEquals(0.0, nan.deltaPAtm());
        assertTrue(Double.isNaN(nan.pressureA()));
    }

    @Test
    void queryReceivesDimensionIdsAndGlobalPositions() {
        final String[] seenDim = new String[2];
        final WindVec3[] seenPos = new WindVec3[2];
        final WindVec3 globalA = pos(1, 70, 2);
        final WindVec3 globalB = pos(1, 71, 2);
        PressureSampler.sample(
                (dim, p) -> {
                    if (seenDim[0] == null) {
                        seenDim[0] = dim;
                        seenPos[0] = p;
                    } else {
                        seenDim[1] = dim;
                        seenPos[1] = p;
                    }
                    return 1.0;
                },
                "dim:a", globalA, "dim:b", globalB, CFG);
        assertEquals("dim:a", seenDim[0]);
        assertEquals("dim:b", seenDim[1]);
        // 投影后的全局坐标必须原样透传（调用约定：先 projectOutOfSubLevel）
        assertEquals(globalA, seenPos[0]);
        assertEquals(globalB, seenPos[1]);
    }

    @Test
    void samplePointOffsetsAlongNormal() {
        // 公式 8：S = C + n̂·d —— 采样点 Y 被法线偏移改变
        final WindVec3 s = PressureSampler.samplePoint(
                pos(1, 63, 2), new WindVec3(0, 1, 0), 0.5);
        assertEquals(pos(1, 63.5, 2), s);
        // 倾斜法线同样按向量偏移（不能只加 Y）：中心 (0,63,0) + n̂·1 → y=63.6, z=0.8
        final WindVec3 tilted = PressureSampler.samplePoint(
                pos(0, 63, 0), new WindVec3(0, 0.6, 0.8), 1.0);
        assertEquals(63.6, tilted.y(), 1e-12);
        assertEquals(0.8, tilted.z(), 1e-12);
    }

    @Test
    void degenerateSamplePointReturnsNull() {
        assertNull(PressureSampler.samplePoint(pos(Double.NaN, 0, 0), new WindVec3(0, 1, 0), 0.5));
        assertNull(PressureSampler.samplePoint(pos(0, 0, 0), new WindVec3(0, 0, 0), 0.5));
        assertNull(PressureSampler.samplePoint(pos(0, 0, 0), new WindVec3(0, 1, 0), Double.NaN));
    }
}
