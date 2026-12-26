package org.wbwdxh.wbw_sable_portals.wind.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.wbwdxh.wbw_sable_portals.WbwSablePortals;
import org.wbwdxh.wbw_sable_portals.wind.WindState;
import org.wbwdxh.wbw_sable_portals.wind.WindSyncPolicy;

/**
 * S2C {@code wind_state} packet — the wire form of wind.md §4.2.
 *
 * <p>Fields:</p>
 * <ul>
 *   <li>{@code portalEntityId} — varint; the source (A-side) portal entity id,
 *       the B side is derived client-side through the ImmPtl portal pair;</li>
 *   <li>{@code flags} — byte, bit0 = active, bit1 = flowAtoB (ΔP &gt; 0),
 *       other bits reserved zero (§4.2);</li>
 *   <li>{@code v0} — float, mouth wind speed magnitude in m/s;</li>
 *   <li>{@code deltaP} — float, signed P_A − P_B in atm (diagnostics);</li>
 *   <li>{@code serverTick} — varlong, for the client-side stale-packet guard
 *       ({@link WindSyncPolicy#acceptIncoming} semantics via
 *       {@link WindStateStore#apply}).</li>
 * </ul>
 *
 * <p>Encoding uses a vanilla {@link StreamCodec} over {@link FriendlyByteBuf}
 * (composite of {@link ByteBufCodecs} primitives). The NaN round-trip is
 * bit-exact at the codec layer; {@link #toWindState()} sanitises non-finite
 * values into {@link WindState}'s zeros (wind.md §7.3).</p>
 *
 * <p><b>Hook (one line for the lead in the {@code WbwSablePortals}
 * constructor, mod event bus):</b>
 * <pre>{@code
 * modEventBus.addListener(WindStatePayload::registerPayloadHandlers);
 * }</pre>
 * or the fully explicit form:
 * <pre>{@code
 * modEventBus.addListener(RegisterPayloadHandlersEvent.class,
 *         WindStatePayload::registerPayloadHandlers);
 * }</pre>
 * The handler applies incoming payloads to {@link WindStateStore#INSTANCE}
 * on the client (store methods are synchronised, so the network thread is
 * also safe; consumers should read on the client main thread).</p>
 */
public record WindStatePayload(
        int portalEntityId,
        byte flags,
        float v0,
        float deltaP,
        long serverTick) implements CustomPacketPayload {

    /** {@code flags} bit0: wind currently blowing. */
    public static final int FLAG_ACTIVE = 0b0000_0001;
    /** {@code flags} bit1: flow runs A side → B side (ΔP &gt; 0). */
    public static final int FLAG_FLOW_A_TO_B = 0b0000_0010;

    /** Payload id {@code wbw_sable_portals:wind_state}. */
    public static final CustomPacketPayload.Type<WindStatePayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(
                    WbwSablePortals.MODID, "wind_state"));

    /** S2C play-phase codec (wind.md §4.2 field order). */
    public static final StreamCodec<FriendlyByteBuf, WindStatePayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, WindStatePayload::portalEntityId,
                    ByteBufCodecs.BYTE, WindStatePayload::flags,
                    ByteBufCodecs.FLOAT, WindStatePayload::v0,
                    ByteBufCodecs.FLOAT, WindStatePayload::deltaP,
                    ByteBufCodecs.VAR_LONG, WindStatePayload::serverTick,
                    WindStatePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Packs two booleans into the {@code flags} byte (§4.2). */
    public static byte encodeFlags(final boolean active, final boolean flowAtoB) {
        int bits = 0;
        if (active) {
            bits |= FLAG_ACTIVE;
        }
        if (flowAtoB) {
            bits |= FLAG_FLOW_A_TO_B;
        }
        return (byte) bits;
    }

    /** Convenience factory from the logical state (wind.md §4.2 mapping). */
    public static WindStatePayload of(final int portalEntityId, final WindState state, final long serverTick) {
        return new WindStatePayload(
                portalEntityId,
                encodeFlags(state.active(), state.flowAtoB()),
                (float) state.v0(),
                (float) state.deltaPAtm(),
                serverTick);
    }

    public boolean active() {
        return (flags & FLAG_ACTIVE) != 0;
    }

    public boolean flowAtoB() {
        return (flags & FLAG_FLOW_A_TO_B) != 0;
    }

    /**
     * Decodes this payload into the logical {@link WindState}; non-finite
     * {@code v0}/{@code deltaP} are sanitised by {@link WindState}'s compact
     * constructor (wind.md §7.3).
     */
    public WindState toWindState() {
        return new WindState(active(), flowAtoB(), v0, deltaP);
    }

    /** Client-side handler: applies the payload to the shared store. */
    public static void handleClient(final WindStatePayload payload, final IPayloadContext context) {
        WindStateStore.INSTANCE.apply(payload);
    }

    /**
     * Payload registration entry (play phase, clientbound). Main-class hook:
     * {@code modEventBus.addListener(WindStatePayload::registerPayloadHandlers);}
     */
    public static void registerPayloadHandlers(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(TYPE, CODEC, WindStatePayload::handleClient);
    }
}
