package net.runelite.client.plugins.microbot.smelting;

import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.Text;

import javax.inject.Inject;
import java.awt.*;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@PluginDescriptor(
        name = PluginDescriptor.Vince + "Auto Smelting",
        description = "Smelt ores/coal into bars",
        tags = {"smithing", "smelting", "microbot", "skilling"},
        version = AutoSmeltingPlugin.version,
        minClientVersion = "2.0.13",
        cardUrl = "",
        iconUrl = "",
        enabledByDefault = PluginConstants.DEFAULT_ENABLED,
        isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class AutoSmeltingPlugin extends Plugin {
    public static final String version = "1.0.8";
    private static final Set<ChatMessageType> GAME_MESSAGES = Set.of(ChatMessageType.GAMEMESSAGE, ChatMessageType.SPAM,
            ChatMessageType.ENGINE, ChatMessageType.MESBOX, ChatMessageType.DIALOG);
    private static final Pattern COAL_BAG_CONTENTS = Pattern.compile("The coal bag contains (\\d+)");

    @Inject
    private AutoSmeltingConfig config;
    @Provides
    AutoSmeltingConfig provideConfig(ConfigManager configManager) {
        return configManager.getConfig(AutoSmeltingConfig.class);
    }

    @Inject
    private OverlayManager overlayManager;
    @Inject
    private AutoSmeltingOverlay autoSmeltingOverlay;

    @Inject
	AutoSmeltingScript autoSmeltingScript;

    @Subscribe
    public void onChatMessage(ChatMessage chatMessage) {
        if (!GAME_MESSAGES.contains(chatMessage.getType())) {
            return;
        }
        String message = Text.removeTags(chatMessage.getMessage());
        Matcher contents = COAL_BAG_CONTENTS.matcher(message);
        if (contents.find()) {
            AutoSmeltingScript.coalInBag = Integer.parseInt(contents.group(1));
        } else if (message.contains("The coal bag is now empty.")) {
            AutoSmeltingScript.coalInBag = 0;
        }
    }

    @Override
    protected void startUp() throws AWTException {
        if (overlayManager != null) {
            overlayManager.add(autoSmeltingOverlay);
        }
        autoSmeltingScript.run(config);
    }

    protected void shutDown() {
        autoSmeltingScript.shutdown();
        overlayManager.remove(autoSmeltingOverlay);
    }
}
