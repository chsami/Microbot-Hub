package net.runelite.client.plugins.microbot.hellrathunter;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.ui.overlay.OverlayManager;

@PluginDescriptor(
    name = PluginConstants.ANM + "Hellrat Hunter",
    description = "Send your cat into a Hell-Rat Behemoth pen and bank the spice rewards.",
    authors = {"AnonnyMaus"},
    version = HellratHunterPlugin.version,
    minClientVersion = "2.6.81",
    tags = {"hell-rat", "behemoth", "spices"},
    enabledByDefault = PluginConstants.DEFAULT_ENABLED,
    isExternal = PluginConstants.IS_EXTERNAL
)
public class HellratHunterPlugin extends Plugin
{
    static final String version = "1.0.10";

    @Inject private HellratHunterConfig config;
    @Inject private OverlayManager overlayManager;
    @Inject private HellratHunterOverlay overlay;
    @Inject private HellratHunterScript script;

    @Provides
    HellratHunterConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(HellratHunterConfig.class);
    }

    @Override
    protected void startUp()
    {
        overlayManager.add(overlay);
        script.run(config);
    }

    @Override
    protected void shutDown()
    {
        script.shutdown();
        overlayManager.remove(overlay);
    }
}
