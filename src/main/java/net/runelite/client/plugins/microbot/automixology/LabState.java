package net.runelite.client.plugins.microbot.automixology;

import java.util.List;
import net.runelite.client.plugins.microbot.automixology.data.Mix;
import net.runelite.client.plugins.microbot.automixology.data.Modifier;
import net.runelite.client.plugins.microbot.automixology.data.Order;
import net.runelite.client.plugins.microbot.automixology.data.OrderBook;

/**
 * Facts the plugin's event handlers record on the client thread for the script thread to read:
 * the order book (with which orders are fulfilled) and when the agitator / alembic bonus cues
 * last showed. Writers synchronize; readers get an immutable {@link OrderBook}.
 */
public final class LabState
{
	private volatile OrderBook book = OrderBook.EMPTY;
	private volatile long agitatorCueAt;
	private volatile long alembicCueAt;
	private volatile long digweedSpawnAt;
	/** Per station (Modifier ordinal): holds a potion right now, per the plugin's varbit events (authoritative). */
	private final boolean[] stationBusy = new boolean[3];
	/** Per station (Modifier ordinal): MM_LAB_*_POTION value (mix ordinal + 1, 0 = empty), from varbit events. */
	private final int[] stationPotion = new int[3];
	/** MM_LAB_MIXER_SLOT_0..2, from varbit events (the cached getVarbitValue lags a tick behind). */
	private final int[] mixer = new int[3];
	/** MM_LAB_VESSEL_READY (mix ordinal + 1 when the vessel holds a full mix, else 0), from varbit events. */
	private volatile int vesselReady;
	/** Ticks on which the vessel's slots changed (= lever pulls landed), counted by the plugin. */
	private volatile int mixerPulls;
	/**
	 * Alembic bonus window: opens on its cue (spotanim 2955 while it holds a potion), closes on the next
	 * MM_ALEMBIC_PROGRESS change (that's when the game moves on, so a click after that is mistimed).
	 * The id goes up each time a window opens, so the script clicks once per window.
	 */
	private volatile boolean alembicWindow;
	private volatile int alembicWindowId;
	/** Agitator bonus window: 1 on its cue, 2 after the first progress change, closed (0) after the second. */
	private volatile int agitatorStage;
	private volatile int agitatorWindowId;

	public OrderBook book()
	{
		return book;
	}

	public synchronized void setOrders(List<Order> orders)
	{
		book = book.withOrders(orders);
	}

	public synchronized void fulfil(Mix mix, Modifier modifier)
	{
		book = book.withFulfilled(mix, modifier);
	}

	/** After a hand-in: if the game handed out the same three orders again, they start open. */
	public synchronized void clearFulfilled()
	{
		book = book.withNoneFulfilled();
	}

	public synchronized void reset()
	{
		book = OrderBook.EMPTY;
		agitatorCueAt = 0;
		alembicCueAt = 0;
		digweedSpawnAt = 0;
		java.util.Arrays.fill(stationBusy, false);
		java.util.Arrays.fill(stationPotion, 0);
		java.util.Arrays.fill(mixer, 0);
		vesselReady = 0;
		alembicWindow = false;
		agitatorStage = 0;
	}

	public void agitatorCue()
	{
		agitatorCueAt = System.currentTimeMillis();
	}

	public void alembicCue()
	{
		alembicCueAt = System.currentTimeMillis();
	}

	public synchronized void setStationBusy(int modifierOrdinal, boolean busy)
	{
		stationBusy[modifierOrdinal] = busy;
		if (!busy)
		{
			if (modifierOrdinal == 2)
			{
				alembicWindow = false;
			}
			else if (modifierOrdinal == 0)
			{
				agitatorStage = 0;
			}
		}
	}

	public synchronized boolean stationBusy(int modifierOrdinal)
	{
		return stationBusy[modifierOrdinal];
	}

	public synchronized void setStationPotion(int modifierOrdinal, int value)
	{
		stationPotion[modifierOrdinal] = value;
		setStationBusy(modifierOrdinal, value != 0);
	}

	/** MM_LAB_*_POTION of this station (mix ordinal + 1, 0 = empty). */
	public synchronized int stationPotion(int modifierOrdinal)
	{
		return stationPotion[modifierOrdinal];
	}

	public synchronized void setMixerSlot(int slot, int value)
	{
		mixer[slot] = value;
	}

	public synchronized int[] mixer()
	{
		return mixer.clone();
	}

	public void mixerPullLanded()
	{
		mixerPulls++;
	}

	public int mixerPulls()
	{
		return mixerPulls;
	}

	public void setVesselReady(int value)
	{
		vesselReady = value;
	}

	public int vesselReady()
	{
		return vesselReady;
	}

	public void alembicCueSeen()
	{
		alembicWindowId++;
		alembicWindow = true;
	}

	public void alembicProgressChanged()
	{
		alembicWindow = false;
	}

	public boolean alembicWindowOpen()
	{
		return alembicWindow;
	}

	public int alembicWindowId()
	{
		return alembicWindowId;
	}

	public void agitatorCueSeen()
	{
		agitatorWindowId++;
		agitatorStage = 1;
	}

	public void agitatorProgressChanged()
	{
		agitatorStage = agitatorStage == 1 ? 2 : 0;
	}

	public boolean agitatorWindowOpen()
	{
		return agitatorStage > 0;
	}

	public int agitatorWindowId()
	{
		return agitatorWindowId;
	}

	/** Digweed just grew (a MM_HERB_READY varbit went to 1). */
	public void digweedSpawned()
	{
		digweedSpawnAt = System.currentTimeMillis();
	}

	/** When the current digweed grew (ms since epoch), 0 if not seen. */
	public long digweedSpawnAt()
	{
		return digweedSpawnAt;
	}

	/** Time of the last agitator bonus cue (ms since epoch), 0 if none. */
	public long agitatorCueAt()
	{
		return agitatorCueAt;
	}

	public long alembicCueAt()
	{
		return alembicCueAt;
	}
}
