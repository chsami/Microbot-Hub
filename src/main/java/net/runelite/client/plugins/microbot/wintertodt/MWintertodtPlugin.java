package net.runelite.client.plugins.microbot.wintertodt;

import com.google.inject.Provides;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.MessageNode;
import net.runelite.api.Skill;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.StatChanged;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.misc.TimeUtils;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.ui.overlay.OverlayManager;

import javax.inject.Inject;
import java.awt.*;
import java.time.Instant;

@PluginDescriptor(
        name = PluginDescriptor.Mocrosoft + "Wintertodt",
        description = "Wintertodt Minigame Bot",
        tags = {"Wintertodt", "microbot", "firemaking", "minigame"},
        authors = {"Mocrosoft"},
        version = MWintertodtPlugin.version,
        minClientVersion = "2.6.42",
        cardUrl = "https://chsami.github.io/Microbot-Hub/MWintertodtPlugin/assets/card.jpg",
        iconUrl = "https://chsami.github.io/Microbot-Hub/MWintertodtPlugin/assets/icon.jpg",
        enabledByDefault = PluginConstants.DEFAULT_ENABLED,
        isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class MWintertodtPlugin extends Plugin {
    public static final String version = "1.4.11";
    @Inject
    MWintertodtScript wintertodtScript;
    @Inject
    private MWintertodtConfig config;
    @Inject
    private OverlayManager overlayManager;
    @Inject
    private MWintertodtOverlay wintertodtOverlay;

    @Getter(AccessLevel.PACKAGE)
    private int won;

    @Getter(AccessLevel.PACKAGE)
    private int lost;

    @Getter(AccessLevel.PACKAGE)
    private int logsCut;

    @Getter(AccessLevel.PACKAGE)
    private int logsFletched;

    @Getter(AccessLevel.PACKAGE)
    private int braziersFixed;

    @Getter(AccessLevel.PACKAGE)
    private int braziersLit;

    @Getter
    @Setter
    private int foodConsumed;

    @Getter
    @Setter
    private int timesBanked;

    @Getter(AccessLevel.PACKAGE)
    private boolean scriptStarted;

    private Instant scriptStartTime;

    @Provides
    MWintertodtConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(MWintertodtConfig.class);
    }

    protected String getTimeRunning() {
        return scriptStartTime != null ? TimeUtils.getFormattedDurationBetween(scriptStartTime, Instant.now()) : "";
    }

    private void reset() {
        this.won = 0;
        this.lost = 0;
        this.logsCut = 0;
        this.logsFletched = 0;
        this.braziersFixed = 0;
        this.braziersLit = 0;
        this.foodConsumed = 0;
        this.timesBanked = 0;
        this.scriptStartTime = null;
        this.scriptStarted = false;
    }

    @Override
    protected void startUp() throws AWTException {
        reset();
        this.scriptStartTime = Instant.now();
        this.scriptStarted = true;
        if (overlayManager != null) {
            overlayManager.add(wintertodtOverlay);
        }
        wintertodtScript.run(config, this);
    }

    protected void shutDown() {
        wintertodtScript.shutdown();
        overlayManager.remove(wintertodtOverlay);
    }

    @Subscribe
    public void onChatMessage(ChatMessage chatMessage) {
        ChatMessageType chatMessageType = chatMessage.getType();
        MessageNode messageNode = chatMessage.getMessageNode();

        if (!scriptStarted
                || !isInWintertodtRegion()
                || chatMessageType != ChatMessageType.GAMEMESSAGE
                && chatMessageType != ChatMessageType.SPAM) {
            return;
        }


        if (messageNode.getValue().startsWith("You fix the brazier")) {
            braziersFixed++;
        }

        if (messageNode.getValue().startsWith("You light the brazier")) {
            braziersLit++;
        }

        if (messageNode.getValue().startsWith("You have helped enough to earn a supply crate")) {
            won++;
        }

        if (messageNode.getValue().startsWith("You did not earn enough points")) {
            lost++;
        }

        if (chatMessage.getType() != ChatMessageType.GAMEMESSAGE) return;

        if (chatMessage.getMessage().equalsIgnoreCase("oh dear, you are dead!")) {
            Rs2Walker.setTarget(null);
            shutDown();
        }
    }

    private boolean isInWintertodtRegion() {
        return Microbot.getClient().getLocalPlayer().getWorldLocation().getRegionID() == 6462;
    }

    private int getResourcesInInventory() {
        return Rs2Inventory.count(ItemID.WINT_BRUMA_ROOT) + Rs2Inventory.count(ItemID.WINT_BRUMA_KINDLING);
    }

    @Subscribe
    public void onHitsplatApplied(HitsplatApplied hitsplatApplied) {
        MWintertodtScript.onHitsplatApplied(hitsplatApplied);
    }

    @Subscribe
    public void onStatChanged(StatChanged event) {


        if (event.getSkill() == Skill.WOODCUTTING) {
            logsCut++;
        }

        if (event.getSkill() == Skill.FLETCHING) {
            logsFletched++;
        }
    }
}
