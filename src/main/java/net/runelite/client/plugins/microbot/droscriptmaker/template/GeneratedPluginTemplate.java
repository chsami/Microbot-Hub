package net.runelite.client.plugins.microbot.droscriptmaker.template;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.inject.Inject;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.ui.overlay.OverlayManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Standalone Microbot plugin entry class relocated by ASM into every generated JAR.
 * Intentionally omits @PluginDescriptor in source so LivePluginArtifact never registers
 * this template inside DroScriptMakerPlugin.jar; AsmPluginJarBuilder synthesizes
 * @PluginDescriptor onto the relocated class in each output JAR.
 */
public class GeneratedPluginTemplate extends Plugin
{
    private static final Logger log = LoggerFactory.getLogger(GeneratedPluginTemplate.class);
    private static final String BLUEPRINT_RESOURCE = "script-blueprint.json";

    @Inject
    private Gson gson;

    @Inject
    private GeneratedConfigTemplate config;

    @Inject
    private OverlayManager overlayManager;

    @Inject
    private GeneratedOverlayTemplate overlay;

    @Inject
    private GeneratedTileOverlayTemplate tileOverlay;

    @Inject
    private GeneratedScriptTemplate script;

    @Provides
    GeneratedConfigTemplate provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(GeneratedConfigTemplate.class);
    }

    @Override
    protected void startUp()
    {
        GeneratedBlueprintModels.Blueprint blueprint = loadBlueprint();
        if (blueprint == null)
        {
            log.error("Could not load embedded {} resource.", BLUEPRINT_RESOURCE);
            return;
        }
        if (overlayManager != null)
        {
            overlayManager.add(overlay);
            overlayManager.add(tileOverlay);
        }
        script.run(blueprint, config);
    }

    @Override
    protected void shutDown()
    {
        if (script != null)
        {
            script.shutdown();
        }
        if (overlayManager != null)
        {
            overlayManager.remove(overlay);
            overlayManager.remove(tileOverlay);
        }
    }

    private GeneratedBlueprintModels.Blueprint loadBlueprint()
    {
        try (InputStream in = getClass().getResourceAsStream(BLUEPRINT_RESOURCE))
        {
            if (in == null)
            {
                return null;
            }
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
            {
                Gson activeGson = gson != null ? gson : new Gson();
                return activeGson.fromJson(reader, GeneratedBlueprintModels.Blueprint.class);
            }
        }
        catch (Exception ex)
        {
            log.error("Failed parsing embedded script blueprint: {}", ex.getMessage());
            return null;
        }
    }
}
