package com.b0btheskull.assistExcavation.client.config.HotKey;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.platform.InputConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
import com.b0btheskull.assistExcavation.client.autorepair.AutoRepairHandler;
import com.b0btheskull.assistExcavation.client.regionclear.RegionClearHandler;
import com.b0btheskull.assistExcavation.client.stripmine.StripMineHandler;
import com.b0btheskull.assistExcavation.client.config.GUI.AssistExcavationConfigScreen;

@Environment(EnvType.CLIENT)
public class AssistExcavationKeyBindings {
    public static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");

    // Shared key category so all of this mod's binds group together in the Controls screen
    // (instead of being scattered through MISC). Label comes from key.category.assist-excavation.main.
    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("assist-excavation", "main"));

    // Excavation on/off key. Defaults to J (Z collided with Xaero "enlarge map").
    public static KeyMapping toggleExcavationKey;

    // Open-config key. Defaults to unbound (V collided with drop-item and voice chat);
    // the config is also reachable through Mod Menu.
    public static KeyMapping openConfigKey;

    // Lava Guard on/off key. Defaults to unbound; shares the Common.lavaGuard flag with the GUI.
    public static KeyMapping toggleLavaGuardKey;

    // Auto-Clear (Baritone) toggle key. Defaults to unbound; delegates to AutoClearHandler.
    public static KeyMapping toggleAutoClearKey;

    // Auto-Repair arm/disarm key. Defaults to unbound; delegates to AutoRepairHandler.
    public static KeyMapping toggleAutoRepairKey;

    // Strip-mine run toggle key. Defaults to unbound; delegates to StripMineHandler.
    public static KeyMapping toggleStripMineKey;

    // Region Clear: two corner keys (Baritone's sel 1 / sel 2) and the run toggle. All unbound.
    public static KeyMapping markCorner1Key;
    public static KeyMapping markCorner2Key;
    public static KeyMapping toggleRegionClearKey;

    // Whether assist excavation is currently enabled.
    private static boolean excavationEnabled = false;

    // Tracks last tick's key state to detect the press edge.
    private static boolean wasToggleKeyPressed = false;

    public static void registerKeyBindings() {
        // Excavation toggle (default J)
        toggleExcavationKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.toggle",
                InputConstants.KEY_J,
                CATEGORY
        ));

        // Open-config (default ' apostrophe; rebindable in Controls)
        openConfigKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.open_config",
                InputConstants.KEY_APOSTROPHE,
                CATEGORY
        ));

        // Lava Guard toggle (default unbound)
        toggleLavaGuardKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.lavaguard",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));

        // Auto-Clear toggle (default unbound)
        toggleAutoClearKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.autoclear",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));

        // Auto-Repair toggle (default unbound)
        toggleAutoRepairKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.autorepair",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));

        // Strip mine toggle (default unbound)
        toggleStripMineKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.stripmine",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));

        // Region Clear corners and toggle (default unbound)
        markCorner1Key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.regionclear.corner1",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));
        markCorner2Key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.regionclear.corner2",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));
        toggleRegionClearKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.regionclear",
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));

        // Per-tick key handling
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Toggle key: flip once per press (edge-detected)
            boolean isToggleKeyPressed = toggleExcavationKey.isDown();
            if (isToggleKeyPressed && !wasToggleKeyPressed) {
                excavationEnabled = !excavationEnabled;
                if (client.player != null) {
                    client.player.sendOverlayMessage(
                        Component.translatable(
                            "message.assist-excavation.toggle",
                            Component.translatable(excavationEnabled ? "message.assist-excavation.enabled" : "message.assist-excavation.disabled")
                        )
                    );
                }
                LOGGER.info("Excavation toggled: {}", excavationEnabled ? "enabled" : "disabled");
            }
            wasToggleKeyPressed = isToggleKeyPressed;

            // Open-config key
            while (openConfigKey.consumeClick()) {
                if (client.player != null) {
                    client.setScreenAndShow(new AssistExcavationConfigScreen(null));
                    LOGGER.info("Config screen opened");
                }
            }

            // Lava Guard toggle key: flips once per press, shares Common.lavaGuard with the GUI.
            while (toggleLavaGuardKey.consumeClick()) {
                boolean now = !Common.isLavaGuard();
                Common.setLavaGuard(now);
                if (client.player != null) {
                    client.player.sendOverlayMessage(
                        Component.translatable(
                            "message.assist-excavation.lavaguard.toggle",
                            Component.translatable(now ? "message.assist-excavation.enabled" : "message.assist-excavation.disabled")
                        )
                    );
                }
                LOGGER.info("Lava Guard toggled: {}", now ? "enabled" : "disabled");
            }

            // Auto-Clear toggle key: engages/disengages the Baritone-driven clear.
            while (toggleAutoClearKey.consumeClick()) {
                AutoClearHandler.requestToggle();
            }

            // Auto-Repair arm/disarm key: arms the Mending top-up sessions.
            while (toggleAutoRepairKey.consumeClick()) {
                AutoRepairHandler.requestToggle();
            }

            // Strip-mine key: starts/stops an automated branch-mining run.
            while (toggleStripMineKey.consumeClick()) {
                StripMineHandler.requestToggle();
            }

            // Region Clear: corner keys set Baritone's selection; the toggle starts/stops a run.
            while (markCorner1Key.consumeClick()) {
                RegionClearHandler.markCorner(1);
            }
            while (markCorner2Key.consumeClick()) {
                RegionClearHandler.markCorner(2);
            }
            while (toggleRegionClearKey.consumeClick()) {
                RegionClearHandler.requestToggle();
            }
        });

        LOGGER.info("Key bindings registered: toggle (J), config (unbound), lava guard (unbound), auto-clear (unbound), auto-repair (unbound), region clear (unbound)");
    }

    /**
     * @return true if assist excavation is currently enabled.
     */
    public static boolean isExcavationEnabled() {
        return excavationEnabled;
    }

    /**
     * Set the excavation flag directly. Used by the strip miner, which turns the miner on for the
     * duration of a run and restores the previous setting when the run ends.
     */
    public static void setExcavationEnabled(boolean enabled) {
        excavationEnabled = enabled;
    }
}
