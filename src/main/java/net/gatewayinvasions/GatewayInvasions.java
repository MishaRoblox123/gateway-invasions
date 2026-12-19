package net.gatewayinvasions;

import com.mojang.logging.LogUtils;
import net.gatewayinvasions.command.InvasionCommand;
import net.gatewayinvasions.config.Config;
import net.gatewayinvasions.core.DynamicGatewayDatapack;
import net.gatewayinvasions.core.GatewaySpawner;
import net.gatewayinvasions.core.InvasionScheduler;
import net.gatewayinvasions.core.PortalMarker;
import net.gatewayinvasions.core.StabilizerTracker;
import net.gatewayinvasions.core.WaveMobEnhancer;
import net.gatewayinvasions.event.GateEventHandler;
import net.gatewayinvasions.registry.ModRegistry;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

/**
 * Gateway Invasions - an addon for Gateways to Eternity (NeoForge 1.21.1).
 *
 * <p>Every {@code daysBetweenPortals} in-game days, a Gateway portal opens in a safe spot
 * 20-40 blocks from each player (players within {@code mergePortalRadius} share one portal).
 * Waves, rewards and FX are driven by the TOML config and by Gateways to Eternity's
 * public API ({@code GatewayRegistry}, {@code GatewayEntity}, {@code GateEvent}).
 */
@Mod(GatewayInvasions.MODID)
public class GatewayInvasions {

    public static final String MODID = "gatewayinvasions";
    public static final Logger LOGGER = LogUtils.getLogger();

    public GatewayInvasions(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, Config.CLIENT);
        container.registerConfig(ModConfig.Type.SERVER, Config.SERVER);

        // ModConfigEvent lives on the FML mod bus, not the NeoForge game bus.
        modBus.addListener(DynamicGatewayDatapack::onConfigReloaded);

        // Rift Stabilizer block, item and block entity.
        ModRegistry.BLOCKS.register(modBus);
        ModRegistry.ITEMS.register(modBus);
        ModRegistry.BLOCK_ENTITIES.register(modBus);

        // The stabilizer item appears in the functional blocks creative tab.
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(ModRegistry.RIFT_STABILIZER_ITEM);
            }
        });

        modBus.addListener(this::commonSetup);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        // Game-bus handlers: scheduling, FX reactions and markers.
        NeoForge.EVENT_BUS.register(new InvasionScheduler());
        NeoForge.EVENT_BUS.register(new GateEventHandler());
        NeoForge.EVENT_BUS.register(new PortalMarker());
        NeoForge.EVENT_BUS.register(new WaveMobEnhancer());
        NeoForge.EVENT_BUS.register(new DynamicGatewayDatapack());

        // /gatewayinvasions status|spawn
        NeoForge.EVENT_BUS.addListener(InvasionCommand::register);

        // Reset the stabilizer registry when a server stops so a reload starts clean.
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent stopEvent) -> StabilizerTracker.clearAll(stopEvent.getServer()));

        GatewaySpawner.warmup();
        GatewayInvasions.LOGGER.info("Gateway Invasions initialized (addon for Gateways to Eternity).");
    }
}
