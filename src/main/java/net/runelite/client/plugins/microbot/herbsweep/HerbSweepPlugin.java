package net.runelite.client.plugins.microbot.herbsweep;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.herbsweep.plan.SweepSettings;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(
	name = PluginConstants.SYD + "Herb Sweep",
	description = "Sweeps your bank through Herblore: grinds secondaries, cleans (or Degrimes) herbs, makes unf and the potions you pick per herb, then upgrades. Reagent pouch, goggles and chemistry amulet support. Set it up in its side panel.",
	tags = {"herblore", "herbs", "potions", "degrime", "reagent pouch", "skilling", "bank standing"},
	authors = {"Syd"},
	version = HerbSweepPlugin.version,
	minClientVersion = "2.6.73",
	iconUrl = "https://chsami.github.io/Microbot-Hub/HerbSweepPlugin/assets/icon.png",
	enabledByDefault = PluginConstants.DEFAULT_ENABLED,
	isExternal = PluginConstants.IS_EXTERNAL
)
public class HerbSweepPlugin extends Plugin
{
	static final String version = "1.1.1";

	private static final Logger log = LoggerFactory.getLogger(HerbSweepPlugin.class);

	@Inject
	private HerbSweepConfig config;

	@Inject
	private ConfigManager configManager;

	@Inject
	private Gson gson;

	@Inject
	private ItemManager itemManager;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private HerbSweepOverlay overlay;

	@Inject
	private HerbSweepScript script;

	@Inject
	private SweepStatus status;

	private HerbSweepPanel panel;
	private NavigationButton navButton;

	@Provides
	HerbSweepConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(HerbSweepConfig.class);
	}

	@Override
	protected void startUp()
	{
		SweepSettings settings = loadSettings();
		status.reset();
		status.running = false;
		status.message = "Set up your sweep, then press Start.";
		overlayManager.add(overlay);
		SwingUtilities.invokeLater(() ->
		{
			if (panel != null)
			{
				return;
			}
			panel = new HerbSweepPanel(this, itemManager, status, settings);
			BufferedImage icon = ImageUtil.loadImageResource(HerbSweepPlugin.class, "icon.png");
			navButton = NavigationButton.builder()
				.tooltip("Herb Sweep")
				.icon(icon)
				.priority(8)
				.panel(panel)
				.build();
			clientToolbar.addNavigation(navButton);
		});
		script.run(config);
	}

	@Override
	protected void shutDown()
	{
		script.shutdown();
		overlayManager.remove(overlay);
		SwingUtilities.invokeLater(() ->
		{
			if (navButton != null)
			{
				clientToolbar.removeNavigation(navButton);
				navButton = null;
			}
			if (panel != null)
			{
				panel.shutdown();
				panel = null;
			}
		});
	}

	void startSweep(SweepSettings settings)
	{
		saveSettings(settings);
		script.requestStart(settings);
		status.running = true;
		status.message = "Starting...";
	}

	void stopSweep()
	{
		script.requestStop();
	}

	void saveSettings(SweepSettings settings)
	{
		configManager.setConfiguration(HerbSweepConfig.GROUP, HerbSweepConfig.PLAN_KEY, gson.toJson(settings));
	}

	private SweepSettings loadSettings()
	{
		String json = config.plan();
		if (json == null || json.isEmpty())
		{
			return SweepSettings.defaults();
		}
		try
		{
			SweepSettings s = gson.fromJson(json, SweepSettings.class);
			return s == null ? SweepSettings.defaults() : s.normalised();
		}
		catch (JsonParseException e)
		{
			log.warn("[HerbSweep] saved setup unreadable, starting from defaults", e);
			return SweepSettings.defaults();
		}
	}
}
