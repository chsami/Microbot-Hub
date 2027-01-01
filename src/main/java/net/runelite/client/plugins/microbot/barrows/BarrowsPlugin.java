package net.runelite.client.plugins.microbot.barrows;

import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.enums.Activity;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.plugins.microbot.PluginConstants;

import javax.inject.Inject;
import java.awt.*;

@PluginDescriptor(
        name = PluginConstants.GAGE + "Barrows", // Field to define the plugin name (required)
        description = "Completes the Barrows Brothers mini-game", // A brief description of the plugin (optional, default is '')
        tags = {"combat", "mm", "barrows"}, // Tags to categorize the plugin (optional, default is '')
        authors = { "Gage" }, // Author(s) of the plugin (optional, default is "Unknown Author")
        version = BarrowsPlugin.version, // Version of the plugin (required)
        minClientVersion = "2.6.75", // Minimum client version required to run the plugin (required)
        iconUrl = "https://chsami.github.io/Microbot-Hub/BarrowsPlugin/assets/icon.png", // URL to plugin icon shown in client (optional)
        cardUrl = "https://chsami.github.io/Microbot-Hub/BarrowsPlugin/assets/card.png", // URL to plugin card image for website (optional)
        enabledByDefault = PluginConstants.DEFAULT_ENABLED, // Whether the plugin is enabled by default
        isExternal = PluginConstants.IS_EXTERNAL // Whether the plugin is external
)
@Slf4j
public class BarrowsPlugin extends Plugin  {
    public static final String version = "2.5.33";

    private static final String SHORTEST_PATH_GROUP = "shortestpath";
    private static final String BANK_TRIP_WHEN_CACHE_UNAVAILABLE = "bankTripWhenCacheUnavailable";
    private static final String WALK_WITH_BANKED_TRANSPORTS = "walkWithBankedTransports";

    @Inject
    private BarrowsConfig config;
    @Inject
    private ConfigManager configManager;
    @Provides
    BarrowsConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(BarrowsConfig.class);
    }

    @Inject
    private OverlayManager overlayManager;
    @Inject
    private BarrowsOverlay barrowsOverlay;

    @Inject
    BarrowsScript barrowsScript;

    private Boolean previousBankTripWhenCacheUnavailable;
    private Boolean previousWalkWithBankedTransports;


    @Override
    protected void startUp() throws AWTException {
        if (overlayManager != null) {
            overlayManager.add(barrowsOverlay);
        }
        // Tunnel chest walks must not run bank_vs_direct / bank-cache bootstrap
        // (logs: "running bank compare" → GRAND_EXCHANGE while inside barrows).
        previousBankTripWhenCacheUnavailable = configManager.getConfiguration(
                SHORTEST_PATH_GROUP, BANK_TRIP_WHEN_CACHE_UNAVAILABLE, Boolean.class);
        previousWalkWithBankedTransports = configManager.getConfiguration(
                SHORTEST_PATH_GROUP, WALK_WITH_BANKED_TRANSPORTS, Boolean.class);
        configManager.setConfiguration(SHORTEST_PATH_GROUP, BANK_TRIP_WHEN_CACHE_UNAVAILABLE, false);
        configManager.setConfiguration(SHORTEST_PATH_GROUP, WALK_WITH_BANKED_TRANSPORTS, false);

        Rs2Antiban.activateAntiban();
        Rs2Antiban.resetAntibanSettings();
        Rs2Antiban.antibanSetupTemplates.applyCombatSetup();
        Rs2Antiban.setActivity(Activity.BARROWS);
        barrowsScript.outOfPoweredStaffCharges = false;
        barrowsScript.firstRun = true;
        barrowsScript.run(config, this);
    }

    protected void shutDown() {
        boolean restoreBankTrip = previousBankTripWhenCacheUnavailable != null
                ? previousBankTripWhenCacheUnavailable
                : true;
        boolean restoreBankedWalks = previousWalkWithBankedTransports != null
                ? previousWalkWithBankedTransports
                : false;
        configManager.setConfiguration(SHORTEST_PATH_GROUP, BANK_TRIP_WHEN_CACHE_UNAVAILABLE, restoreBankTrip);
        configManager.setConfiguration(SHORTEST_PATH_GROUP, WALK_WITH_BANKED_TRANSPORTS, restoreBankedWalks);
        previousBankTripWhenCacheUnavailable = null;
        previousWalkWithBankedTransports = null;
        Rs2Antiban.resetAntibanSettings();
        Rs2Antiban.deactivateAntiban();
        barrowsScript.neededRune = "unknown";
        barrowsScript.shutdown();
        overlayManager.remove(barrowsOverlay);
    }

    @Subscribe
    public void onChatMessage(ChatMessage chatMessage) {
        ChatMessageType type = chatMessage.getType();
        if ((type == ChatMessageType.GAMEMESSAGE || type == ChatMessageType.ENGINE)
                && BarrowsTunnelRules.isAttackRejectedMessage(chatMessage.getMessage())) {
            BarrowsScript.onAttackRejected();
        }
        if (type != ChatMessageType.GAMEMESSAGE) {
            return;
        }

        String msg = chatMessage.getMessage();
        //need to add the chat message we get when we try to attack an NPC with an empty staff.

        if (msg.contains("out of charges")) {
            BarrowsScript.outOfPoweredStaffCharges = true;
        }

        if (msg.contains("no charges")) {
            BarrowsScript.outOfPoweredStaffCharges = true;
        }

    }

    int ticks = 10;
    @Subscribe
    public void onGameTick(GameTick tick)
    {
        //System.out.println(getName().chars().mapToObj(i -> (char)(i + 3)).map(String::valueOf).collect(Collectors.joining()));

        if (ticks > 0) {
            ticks--;
        } else {
            ticks = 10;
        }

    }

}
