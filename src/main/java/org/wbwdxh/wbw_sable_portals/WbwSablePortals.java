package org.wbwdxh.wbw_sable_portals;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entry point of <em>wbw's sable portals</em> — the Sable-facing half of this
 * mod (integration layer, Bernoulli wind, commands/API).
 *
 * <p>The Immersive Portals base modules live under their own mod ids
 * ({@code wbw_sptl_core}, {@code wbw_sptl_misc}, {@code wbw_sptl_peripheral});
 * see {@code neoforge.mods.toml}.</p>
 */
@Mod(WbwSablePortals.MODID)
public class WbwSablePortals {

    public static final String MODID = "wbw_sable_portals";
    public static final String MOD_NAME = "wbw's sable portals";

    public static final Logger LOGGER = LoggerFactory.getLogger(MODID);

    public WbwSablePortals(final IEventBus modEventBus) {
        LOGGER.info("{} {} initializing (base: Immersive Portals for NeoForge 6.0.7)",
                MOD_NAME, getVersion());
    }

    private static String getVersion() {
        return WbwSablePortals.class.getPackage().getImplementationVersion() != null
                ? WbwSablePortals.class.getPackage().getImplementationVersion()
                : "0.1.0-dev";
    }
}
