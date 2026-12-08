package net.runelite.client.plugins.microbot.edgevillejewelryalcher;

import com.google.inject.Provides;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.ui.overlay.OverlayManager;

import javax.inject.Inject;
import java.awt.AWTException;

@PluginDescriptor(
        name = PluginConstants.DEFAULT_PREFIX + "Edgeville Jewelry & Alch",
        description = "All-in-one Edgeville amulet crafting, stringing, Grand Exchange restocking, and High Alchemy plugin.",
        tags = {"microbot", "crafting", "magic", "money making", "f2p"},
        authors = {"blakito1248"},
        version = EdgevilleJewelryAlcherPlugin.version,
        minClientVersion = "2.6.64",
        enabledByDefault = PluginConstants.DEFAULT_ENABLED,
        isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class EdgevilleJewelryAlcherPlugin extends Plugin {

    public static final String version = "1.0.12";

    @Inject
    private EdgevilleJewelryAlcherConfig config;

    @Getter
    @Inject
    private EdgevilleJewelryAlcherScript script;

    @Inject
    private EdgevilleJewelryAlcherOverlay overlay;

    @Inject
    private OverlayManager overlayManager;

    @Provides
    EdgevilleJewelryAlcherConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(EdgevilleJewelryAlcherConfig.class);
    }

    @Override
    protected void startUp() throws AWTException {
        if (overlayManager != null) {
            overlayManager.add(overlay);
        }
        script.run(config);
        log.info("Edgeville Jewelry & Alch v{} started (scriptInstance={})", version, System.identityHashCode(script));
    }

    @Override
    protected void shutDown() {
        script.shutdown();
        if (overlayManager != null) {
            overlayManager.remove(overlay);
        }
        log.info("Edgeville Jewelry & Alch v{} stopped", version);
    }
}
