package org.wbwdxh.wbw_sable_portals.wind;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * wind.md §8.6 (sync policy) test cases.
 */
class WindSyncPolicyTest {

    private static final WindConfig CFG = WindConfig.DEFAULTS;
    private static final WindState ACTIVE_A = new WindState(true, true, 10.0, 0.02);
    private static final WindState INACTIVE = WindState.INACTIVE;

    @Test
    void firstStateAlwaysSent() {
        assertTrue(WindSyncPolicy.shouldSend(null, INACTIVE, 100, 0, CFG));
        assertTrue(WindSyncPolicy.shouldSend(null, ACTIVE_A, 100, 0, CFG));
    }

    @Test
    void smallVelocityChangeDoesNotSend() {
        final WindState slower = new WindState(true, true, 10.04, 0.02);
        // Δv0 = 0.04 < syncVelocityEpsilon(0.05) → 不发
        assertFalse(WindSyncPolicy.shouldSend(ACTIVE_A, slower, 101, 100, CFG));
    }

    @Test
    void velocityChangeAtThresholdSends() {
        final WindState faster = new WindState(true, true, 10.06, 0.02);
        // Δv0 = 0.06 ≥ 0.05 → 即发
        assertTrue(WindSyncPolicy.shouldSend(ACTIVE_A, faster, 101, 100, CFG));
    }

    @Test
    void directionFlipSendsEvenWithSameSpeed() {
        final WindState flowB = new WindState(true, false, 10.0, 0.02);
        assertTrue(WindSyncPolicy.shouldSend(ACTIVE_A, flowB, 101, 100, CFG));
    }

    @Test
    void activationAndDeactivationSend() {
        final WindState nowActive = new WindState(true, true, 10.0, 0.02);
        // inactive → active：激活包
        assertTrue(WindSyncPolicy.shouldSend(INACTIVE, nowActive, 101, 100, CFG));
        // active → inactive：终止包（active 翻转即发，即使 V₀ 归零）
        assertTrue(WindSyncPolicy.shouldSend(ACTIVE_A, INACTIVE, 101, 100, CFG));
    }

    @Test
    void inactiveStaysSilentAfterTermination() {
        // 终止包发出后，持续 inactive 不再发
        assertFalse(WindSyncPolicy.shouldSend(INACTIVE, INACTIVE, 102, 101, CFG));
        // inactive 时 V₀/ΔP 变化也不发（不产生"幽灵状态"）
        final WindState weird = new WindState(false, false, 5.0, 0.5);
        assertFalse(WindSyncPolicy.shouldSend(INACTIVE, weird, 103, 101, CFG));
    }

    @Test
    void heartbeatEvery20Ticks() {
        // 距上次发送 19 tick < 20 → 不发
        assertFalse(WindSyncPolicy.shouldSend(ACTIVE_A, ACTIVE_A, 120, 101, CFG));
        // 恰好 20 tick → 心跳补发（1 Hz）
        assertTrue(WindSyncPolicy.shouldSend(ACTIVE_A, ACTIVE_A, 120, 100, CFG));
    }

    @Test
    void stalePacketsAreDropped() {
        assertFalse(WindSyncPolicy.acceptIncoming(100, 99));
        assertFalse(WindSyncPolicy.acceptIncoming(100, 100));
        assertTrue(WindSyncPolicy.acceptIncoming(100, 101));
    }
}
