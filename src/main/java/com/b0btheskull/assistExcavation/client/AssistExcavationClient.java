package com.b0btheskull.assistExcavation.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
import com.b0btheskull.assistExcavation.client.autorepair.AutoRepairHandler;
import com.b0btheskull.assistExcavation.client.regionclear.RegionClearHandler;
import com.b0btheskull.assistExcavation.client.sustain.RunSustain;
import com.b0btheskull.assistExcavation.client.stripmine.StripMineHandler;
import com.b0btheskull.assistExcavation.client.bridge.BridgeHandler;
import com.b0btheskull.assistExcavation.client.bridge.BridgeKeyBindings;
import com.b0btheskull.assistExcavation.client.config.HotKey.AssistExcavationKeyBindings;
import com.b0btheskull.assistExcavation.client.config.ConfigManager;
import com.b0btheskull.assistExcavation.client.excavation.ExcavationHandler;
import com.b0btheskull.assistExcavation.client.excavation.PreviewOverlay;
import com.b0btheskull.assistExcavation.client.hud.StatsHud;

public class AssistExcavationClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");

    @Override
    public void onInitializeClient() {
        // Load persisted settings before anything reads Common.
        ConfigManager.load();

        // Register key bindings.
        AssistExcavationKeyBindings.registerKeyBindings();
        BridgeKeyBindings.registerKeyBindings();

        // Register client-tick handlers. The Auto-Clear watchdog runs FIRST so the excavator sees
        // an up-to-date engaged flag the same tick. Bridging runs after mining so the bridge's
        // temporary slot switch/restore doesn't interfere with mining's tool-switch.
        // Eating and run defence go first, so every driver below sees whether they're busy.
        ClientTickEvents.END_CLIENT_TICK.register(client -> RunSustain.tick());
        ClientTickEvents.END_CLIENT_TICK.register(client -> AutoClearHandler.tick());
        ClientTickEvents.END_CLIENT_TICK.register(client -> RegionClearHandler.tick());
        ClientTickEvents.END_CLIENT_TICK.register(client -> AutoRepairHandler.tick());
        ClientTickEvents.END_CLIENT_TICK.register(client -> StripMineHandler.tick());
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> BridgeHandler.handleBridge());

        // Register the mining preview overlay (world render).
        PreviewOverlay.register();

        // Register the top-right stats readout HUD.
        HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath("assist-excavation", "stats_hud"),
                new StatsHud());

        LOGGER.info("Assist Excavation mod initialized - Enhancing your mining experience while respecting server rules");
    }

    /**
     * Client tick event: drives the excavation logic.
     */
    private void onClientTick(Minecraft client) {
        ExcavationHandler.handleExcavation();
    }
}
