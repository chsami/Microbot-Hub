package net.runelite.client.plugins.microbot.automixology;

import com.google.inject.Provides;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GraphicsObjectCreated;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.SpotanimID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.microbot.PluginConstants;
import net.runelite.client.plugins.microbot.automixology.data.Mix;
import net.runelite.client.plugins.microbot.automixology.data.Modifier;
import net.runelite.client.plugins.microbot.automixology.data.Order;
import net.runelite.client.ui.overlay.OverlayManager;

/**
 * Auto Mixology: plays Mastering Mixology (refine, mix, process, hand in).
 *
 * Event handlers here only record facts into {@link LabState} (client thread, no clicks, no sleeps).
 * The script reads them on its own thread.
 */
@PluginDescriptor(
	name = PluginConstants.SYD + "Auto Mixology",
	description = "Mastering Mixology, start to finish: refines herbs or unfinished potions into paste, mixes and processes each order with tick-perfect levers and timed bonus clicks, and hands in. Antiban, breaks and focused/relaxed pacing.",
	tags = {"herblore", "mixology", "mastering mixology", "minigame", "aldarin", "resin", "skilling", "syd"},
	authors = {"Syd"},
	version = AutoMixologyPlugin.version,
	minClientVersion = "2.6.72",
	iconUrl = "https://chsami.github.io/Microbot-Hub/AutoMixologyPlugin/assets/icon.png",
	cardUrl = "https://chsami.github.io/Microbot-Hub/AutoMixologyPlugin/assets/card.png",
	enabledByDefault = PluginConstants.DEFAULT_ENABLED,
	isExternal = PluginConstants.IS_EXTERNAL
)
public class AutoMixologyPlugin extends Plugin
{
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AutoMixologyPlugin.class);

	static final String version = "1.1.0";

	private static final int[] ORDER_TYPE_VARBITS = {
		VarbitID.MM_LAB_ORDER_1_TYPE, VarbitID.MM_LAB_ORDER_2_TYPE, VarbitID.MM_LAB_ORDER_3_TYPE};
	private static final int[] ORDER_MODIFIER_VARBITS = {
		VarbitID.MM_LAB_ORDER_1_MODIFIER, VarbitID.MM_LAB_ORDER_2_MODIFIER, VarbitID.MM_LAB_ORDER_3_MODIFIER};

	@Inject
	private Client client;
	@Inject
	private ClientThread clientThread;
	@Inject
	private AutoMixologyConfig config;
	@Inject
	private AutoMixologyScript script;
	@Inject
	private AutoMixologyOverlay overlay;
	@Inject
	private OverlayManager overlayManager;

	private final LabState lab = new LabState();

	/** Last seen value of each station's potion varbit (client thread only). */
	private final int[] stationPotion = new int[Modifier.values().length];
	private boolean orderRebuildQueued;

	@Provides
	AutoMixologyConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(AutoMixologyConfig.class);
	}

	LabState lab()
	{
		return lab;
	}

	AutoMixologyScript script()
	{
		return script;
	}

	private int lastMixerTick = -1;

	@Override
	protected void startUp()
	{
		lab.reset();
		orderRebuildQueued = false;
		overlayManager.add(overlay);
		clientThread.invokeLater(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				seedStations();
				rebuildOrders();
			}
		});
		script.run(config, lab);
	}

	@Override
	protected void shutDown()
	{
		script.shutdown();
		overlayManager.remove(overlay);
		lab.reset();
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGGED_IN)
		{
			queueOrderRebuild();
			clientThread.invokeLater(this::seedStations); // after a break's logout: the varbits come back without events
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		switch (event.getVarbitId())
		{
			case VarbitID.MM_LAB_ORDER_1_TYPE:
			case VarbitID.MM_LAB_ORDER_1_MODIFIER:
			case VarbitID.MM_LAB_ORDER_2_TYPE:
			case VarbitID.MM_LAB_ORDER_2_MODIFIER:
			case VarbitID.MM_LAB_ORDER_3_TYPE:
			case VarbitID.MM_LAB_ORDER_3_MODIFIER:
				queueOrderRebuild();
				break;
			case VarbitID.MM_HERB_READY_1:
			case VarbitID.MM_HERB_READY_2:
			case VarbitID.MM_HERB_READY_3:
			case VarbitID.MM_HERB_READY_4:
				if (event.getValue() == 1)
				{
					lab.digweedSpawned();
				}
				break;
			case VarbitID.MM_LAB_MIXER_SLOT_0:
				mixerChanged(0, event.getValue());
				break;
			case VarbitID.MM_LAB_MIXER_SLOT_1:
				mixerChanged(1, event.getValue());
				break;
			case VarbitID.MM_LAB_MIXER_SLOT_2:
				mixerChanged(2, event.getValue());
				break;
			case VarbitID.MM_LAB_VESSEL_READY:
				lab.setVesselReady(event.getValue());
				break;
			case VarbitID.MM_RETORT_PROGRESS:
				log.info("[AutoMixology] RETORT progress {}", event.getValue());
				break;
			case VarbitID.MM_ALEMBIC_PROGRESS:
				lab.alembicProgressChanged();
				break;
			case VarbitID.MM_AGITATOR_PROGRESS:
				lab.agitatorProgressChanged();
				break;
			case VarbitID.MM_LAB_AGITATOR_POTION:
				stationChanged(Modifier.HOMOGENOUS, event.getValue());
				break;
			case VarbitID.MM_LAB_RETORT_POTION:
				stationChanged(Modifier.CONCENTRATED, event.getValue());
				break;
			case VarbitID.MM_LAB_ALEMBIC_POTION:
				stationChanged(Modifier.CRYSTALISED, event.getValue());
				break;
			default:
				break;
		}
	}

	@Subscribe
	public void onGraphicsObjectCreated(GraphicsObjectCreated event)
	{
		int id = event.getGraphicsObject().getId();
		// Bonus cues: only while that station holds a potion (same rule as the original plugin).
		if (id == SpotanimID.VFX_MACHINERY_ALCHEMY01_AGITATOR01 && stationPotion[Modifier.HOMOGENOUS.ordinal()] != 0)
		{
			lab.agitatorCue();
			lab.agitatorCueSeen();
		}
		else if (id == SpotanimID.VFX_MACHINERY_ALCHEMY01_ALEMBIC01 && stationPotion[Modifier.CRYSTALISED.ordinal()] != 0)
		{
			lab.alembicCue();
			lab.alembicCueSeen();
		}
	}

	/** One lever pull (or a take) changes several slots on the same tick: count it once per tick. */
	private void mixerChanged(int slot, int value)
	{
		// Count first, then publish the slot: the script reads the count once it sees the slots change.
		int tick = client.getTickCount();
		if (tick != lastMixerTick)
		{
			lastMixerTick = tick;
			lab.mixerPullLanded();
		}
		lab.setMixerSlot(slot, value);
	}

	/** A station's potion varbit going from a mix back to 0 means that potion finished processing. */
	private void stationChanged(Modifier modifier, int value)
	{
		int previous = stationPotion[modifier.ordinal()];
		stationPotion[modifier.ordinal()] = value;
		lab.setStationPotion(modifier.ordinal(), value);
		if (previous != 0 && value == 0)
		{
			Mix mix = Mix.fromVarbit(previous);
			if (mix != null)
			{
				lab.fulfil(mix, modifier);
				log.info("[AutoMixology] FULFIL {} finished {}", modifier.stationName(), mix.displayName());
			}
		}
	}

	private void seedStations()
	{
		for (Modifier m : Modifier.values())
		{
			stationPotion[m.ordinal()] = client.getVarbitValue(m.stationPotionVarbit());
			lab.setStationPotion(m.ordinal(), stationPotion[m.ordinal()]);
		}
		lab.setMixerSlot(0, client.getVarbitValue(VarbitID.MM_LAB_MIXER_SLOT_0));
		lab.setMixerSlot(1, client.getVarbitValue(VarbitID.MM_LAB_MIXER_SLOT_1));
		lab.setMixerSlot(2, client.getVarbitValue(VarbitID.MM_LAB_MIXER_SLOT_2));
		lab.setVesselReady(client.getVarbitValue(VarbitID.MM_LAB_VESSEL_READY));
	}

	/** The six order varbits change one by one; read them once, at the end of the tick. */
	private void queueOrderRebuild()
	{
		if (orderRebuildQueued)
		{
			return;
		}
		orderRebuildQueued = true;
		clientThread.invokeAtTickEnd(() ->
		{
			orderRebuildQueued = false;
			rebuildOrders();
		});
	}

	private void rebuildOrders()
	{
		List<Order> orders = new ArrayList<>(3);
		for (int i = 0; i < ORDER_TYPE_VARBITS.length; i++)
		{
			Mix mix = Mix.fromVarbit(client.getVarbitValue(ORDER_TYPE_VARBITS[i]));
			Modifier modifier = Modifier.fromVarbit(client.getVarbitValue(ORDER_MODIFIER_VARBITS[i]));
			if (mix != null && modifier != null)
			{
				orders.add(new Order(i, mix, modifier));
			}
		}
		lab.setOrders(orders);
	}
}
