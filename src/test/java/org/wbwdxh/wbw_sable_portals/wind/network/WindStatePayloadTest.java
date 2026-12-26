package org.wbwdxh.wbw_sable_portals.wind.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.wbwdxh.wbw_sable_portals.wind.WindState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WindStatePayload tests: StreamCodec round-trip (wind.md §4.2 field order),
 * boundary values, bit-exact NaN handling, and the flags/WindState mapping.
 */
class WindStatePayloadTest {

    private static WindStatePayload roundTrip(final WindStatePayload input) {
        final FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            WindStatePayload.CODEC.encode(buf, input);
            return WindStatePayload.CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    private static void assertFieldsEqual(final WindStatePayload expected, final WindStatePayload actual) {
        assertEquals(expected.portalEntityId(), actual.portalEntityId());
        assertEquals(expected.flags(), actual.flags());
        assertEquals(expected.v0(), actual.v0());
        assertEquals(expected.deltaP(), actual.deltaP());
        assertEquals(expected.serverTick(), actual.serverTick());
    }

    @Test
    void typeCarriesExpectedId() {
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("wbw_sable_portals", "wind_state"),
                WindStatePayload.TYPE.id());
        assertEquals(WindStatePayload.TYPE, new WindStatePayload(0, (byte) 0, 0f, 0f, 0L).type());
    }

    @Test
    void roundTripNormalValues() {
        final WindStatePayload in = new WindStatePayload(1234, (byte) 3, 14.2355f, -0.01f, 987_654_321L);
        assertFieldsEqual(in, roundTrip(in));
    }

    @Test
    void roundTripBoundaries() {
        // max entity id, all flag bits, extreme floats, max tick
        final WindStatePayload max = new WindStatePayload(
                Integer.MAX_VALUE, (byte) 0xFF, Float.MAX_VALUE, Float.MIN_VALUE, Long.MAX_VALUE);
        assertFieldsEqual(max, roundTrip(max));

        // negative id / zero flags / negative tick
        final WindStatePayload min = new WindStatePayload(
                Integer.MIN_VALUE, (byte) 0, -0f, -0f, Long.MIN_VALUE);
        assertFieldsEqual(min, roundTrip(min));
    }

    @Test
    void roundTripNaNDeltaPIsBitExact() {
        final WindStatePayload out = roundTrip(
                new WindStatePayload(7, (byte) 1, Float.NaN, Float.NaN, 42L));
        assertEquals(Float.floatToIntBits(Float.NaN), Float.floatToIntBits(out.v0()));
        assertEquals(Float.floatToIntBits(Float.NaN), Float.floatToIntBits(out.deltaP()));
        assertEquals(7, out.portalEntityId());
        assertEquals(42L, out.serverTick());
    }

    @Test
    void roundTripNegativeZeroPreserved() {
        final WindStatePayload out = roundTrip(new WindStatePayload(1, (byte) 0, 0f, -0f, 1L));
        assertEquals(Float.floatToIntBits(-0f), Float.floatToIntBits(out.deltaP()));
    }

    @Test
    void flagsEncoding() {
        assertEquals((byte) 0, WindStatePayload.encodeFlags(false, false));
        assertEquals((byte) 1, WindStatePayload.encodeFlags(true, false));
        assertEquals((byte) 2, WindStatePayload.encodeFlags(false, true));
        assertEquals((byte) 3, WindStatePayload.encodeFlags(true, true));
    }

    @Test
    void ofAndToWindStateRoundTrip() {
        final WindState state = new WindState(true, false, 10.066, -0.005);
        final WindStatePayload payload = WindStatePayload.of(55, state, 1000L);
        assertEquals(55, payload.portalEntityId());
        assertTrue(payload.active());
        assertFalse(payload.flowAtoB());
        // wire format is float (§4.2): compare with wire precision
        final WindState decoded = payload.toWindState();
        assertEquals(state.active(), decoded.active());
        assertEquals(state.flowAtoB(), decoded.flowAtoB());
        assertEquals(state.v0(), decoded.v0(), 1e-6);
        assertEquals(state.deltaPAtm(), decoded.deltaPAtm(), 1e-6);
        assertEquals(1000L, payload.serverTick());
    }

    @Test
    void toWindStateSanitisesNonFiniteValues() {
        // codec keeps NaN bit-exact, but the logical state must not (§7.3)
        final WindStatePayload payload = new WindStatePayload(1, (byte) 3, Float.NaN, Float.NaN, 5L);
        final WindState state = payload.toWindState();
        assertEquals(0.0, state.v0());
        assertEquals(0.0, state.deltaPAtm());
        assertTrue(state.active());
        assertTrue(state.flowAtoB());
    }
}
