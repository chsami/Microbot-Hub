package net.runelite.client.plugins.microbot.graardor;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;
import net.runelite.client.input.KeyManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.graardor.input.FightInput;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.HotkeyListener;

/**
 * General Graardor with the door-altar method (any 4-tick ranged or magic weapon).
 * Modes: Record, Shadow (you play, it predicts), Practice (KC mobs), Live (it runs the cycle).
 *
 * Event handlers only note facts (client thread). Each GameTick builds one {@link Snap} and hands
 * it to the {@link Driver}'s thread, which logs it and clicks within the same tick.
 */
@PluginDescriptor(
	name = PluginConstants.SYD + "GraarDoor-Altar",
	description = "GraarDoor-Altar: General Graardor with the door-altar method (4-tick ranged/magic), minions, loot and kill count",
	tags = {"bandos", "graardor", "gwd", "god wars", "door altar", "boss", "pvm", "bowfa"},
	authors = {"Syd"},
	version = GraardorPlugin.version,
	minClientVersion = "2.6.43",
	enabledByDefault = PluginConstants.DEFAULT_ENABLED,
	isExternal = PluginConstants.IS_EXTERNAL
)
public class GraardorPlugin extends Plugin
{
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GraardorPlugin.class);

	static final String version = "1.0.0";

	@Inject
	private GraardorConfig config;
	@Inject
	private GraardorScript script;
	@Inject
	private GraardorOverlay overlay;
	@Inject
	private GraardorPanel panel;
	@Inject
	private OverlayManager overlayManager;
	@Inject
	private KeyManager keyManager;
	@Inject
	private Client client;
	@Inject
	private ItemManager itemManager;

	private TickLog tlog;
	private Capture capture;
	private Driver driver;

	@Provides
	GraardorConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(GraardorConfig.class);
	}

	private final HotkeyListener takeoverListener = new HotkeyListener(() -> config.pauseKey())
	{
		@Override
		public void hotkeyPressed()
		{
			Driver d = driver;
			if (d != null)
			{
				d.requestToggleControl();
			}
		}
	};

	@Override
	protected void startUp()
	{
		tlog = new TickLog();
		tlog.open();
		tlog.line("SESSION", "plugin " + version + ", mode " + config.runMode() + ", first lane " + config.firstLane()
			+ ", later lane " + config.laterLane() + ", mouse " + config.mouse());
		capture = new Capture(client, itemManager);
		driver = new Driver(config, client, capture, new FightInput(client), tlog);
		overlay.setDriver(driver);
		panel.bind(driver, tlog);
		overlayManager.add(overlay);
		overlayManager.add(panel);
		keyManager.registerKeyListener(takeoverListener);
		script.run(driver, tlog);
	}

	@Override
	protected void shutDown()
	{
		script.shutdown();
		keyManager.unregisterKeyListener(takeoverListener);
		overlayManager.remove(overlay);
		overlayManager.remove(panel);
		if (driver != null)
		{
			driver.shutdown();
		}
		overlay.setDriver(null);
		panel.bind(null, null);
		if (tlog != null)
		{
			tlog.line("SESSION", "stopped");
			tlog.close();
		}
		driver = null;
		capture = null;
	}

	@Subscribe
	public void onGameTick(GameTick e)
	{
		Capture c = capture;
		Driver d = driver;
		if (c == null || d == null || !Microbot.isLoggedIn())
		{
			return;
		}
		d.submit(c.build());
	}

	@Subscribe
	public void onAnimationChanged(AnimationChanged e)
	{
		Capture c = capture;
		if (c != null && e.getActor() != null)
		{
			c.onAnimation(e.getActor());
		}
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied e)
	{
		Capture c = capture;
		if (c != null && e.getActor() != null && e.getHitsplat() != null)
		{
			c.onHitsplat(e.getActor(), e.getHitsplat().getAmount());
		}
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked e)
	{
		Capture c = capture;
		if (c != null)
		{
			c.onMenuClick(e.getMenuOption(), e.getMenuTarget());
		}
	}
}
