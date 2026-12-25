package net.runelite.client.plugins.microbot.emirsarena;

import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.ui.overlay.OverlayManager;

import javax.inject.Inject;

@PluginDescriptor(
	name = "<html>[<font color=#a8713b><b>\u2692 Dwarf</b></font>] " + "Emir's Arena",
	description = "Fast imbues: ranked 1v1 duels at Emir's Arena for Arena Reward Points. Start at the Grand Exchange or Emir's Arena, set a points goal, it logs out when done.",
	tags = {"emir", "arena", "pvp", "duel", "imbue", "points"},
	authors = {"Dwarf"},
	version = EmirsArenaPlugin.version,
	minClientVersion = "2.6.74",
	enabledByDefault = PluginConstants.DEFAULT_ENABLED,
	isExternal = PluginConstants.IS_EXTERNAL
)
@Slf4j
public class EmirsArenaPlugin extends Plugin
{
	static final String version = "0.3.12";

	@Inject
	private EmirsArenaConfig config;

	@Inject
	private EmirsArenaScript script;

	@Inject
	private EmirsArenaOverlay overlay;

	@Inject
	private OverlayManager overlayManager;

	@Provides
	EmirsArenaConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(EmirsArenaConfig.class);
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
		overlayManager.remove(overlay);
		script.shutdown();
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if ("emirsarena".equals(event.getGroup()))
		{
			script.onSettingChanged(event.getKey(), event.getNewValue());
		}
	}

	// Runs on the client thread: only record what the game said, the script acts on it.
	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (event.getType() == ChatMessageType.GAMEMESSAGE || event.getType() == ChatMessageType.SPAM)
		{
			script.onGameMessage(event.getMessage());
		}
	}
}
