package net.runelite.client.plugins.microbot.frostyrc;

import com.google.inject.Provides;
import lombok.Getter;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.ObjectComposition;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.GameTick;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerPlugin;
import net.runelite.client.ui.overlay.OverlayManager;

import javax.inject.Inject;
import java.awt.*;
import java.time.Instant;

@PluginDescriptor(
        name = PluginDescriptor.Frosty + "Frosty Rc",
        description = "A plugin to automate Rune crafting",
        tags = {"blood", "rc", "rune", "frosty", "wrath"},
        authors = {"Frosty"},
        version = RcPlugin.version,
        minClientVersion = "2.6.43",
        cardUrl = "https://chsami.github.io/Microbot-Hub/RcPlugin/assets/card.jpg",
        iconUrl = "https://chsami.github.io/Microbot-Hub/RcPlugin/assets/icon.jpg",
        enabledByDefault = PluginConstants.DEFAULT_ENABLED,
        isExternal = PluginConstants.IS_EXTERNAL
)
public class RcPlugin extends Plugin {
    public static final String version = "1.1.8";
    @Inject
    private RcConfig config;
    @Inject
    private Client client;
    @Provides
    RcConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(RcConfig.class);
    }
    @Inject
    private OverlayManager overlayManager;
    @Inject
    private RcOverlay rcOverlay;
    @Inject
    private RcScript rcScript;
    @Getter
    private GameObject pool;
    @Getter
    private GameObject pohPortal;
    @Getter
    public Instant startTime;
    @Getter
    private int totalXpGained = 0;
    @Getter
    private int startXp = 0;
    @Getter
    private WorldPoint myWorldPoint;

    @Subscribe
    public void onGameObjectSpawned(GameObjectSpawned event) {

        GameObject pohPortal = event.getGameObject();
        ObjectComposition portalComposition = client.getObjectDefinition(pohPortal.getId());

        if (portalComposition != null) {
            if (portalComposition.getImpostorIds() != null) {
                portalComposition = portalComposition.getImpostor();
            }
            String name = portalComposition == null ? "" : portalComposition.getName().toLowerCase();
            if (name.contains("portal") && new Rs2TileObjectModel(pohPortal).isReachable()) {
                this.pohPortal = pohPortal;
            }
        }

        GameObject pool= event.getGameObject();
        ObjectComposition poolComposition = client.getObjectDefinition(pool.getId());

        if (poolComposition != null) {
            if(poolComposition.getImpostorIds() != null) {
                poolComposition = poolComposition.getImpostor();
            }
            String name = poolComposition == null ? "" : poolComposition.getName().toLowerCase();
            if (name.contains("pool") && new Rs2TileObjectModel(pool).isReachable()) {
                this.pool = pool;
            }
        }
    }

    @Subscribe
    public void onGameTick(GameTick gameTick) {
        if (Microbot.isLoggedIn()) {
            myWorldPoint = Microbot.getClient().getLocalPlayer().getWorldLocation();
        }
    }

    @Override
    protected void startUp() throws AWTException {
        startTime = Instant.now();
        if (overlayManager != null) {
            overlayManager.add(rcOverlay);
        }
        startXp = client.getSkillExperience(Skill.RUNECRAFT);
        rcScript.run();
    }

    @Override
    protected void shutDown() throws Exception {
        overlayManager.remove(rcOverlay);
        rcScript.shutdown();
    }

    public void updateXpGained() {
        int currentXp = client.getSkillExperience(Skill.RUNECRAFT);
        totalXpGained = currentXp - startXp;
    }

    public boolean isBreakHandlerEnabled() {
        return Microbot.isPluginEnabled(BreakHandlerPlugin.class);
    }
}
