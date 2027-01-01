package net.runelite.client.plugins.microbot.actionreplay;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.MenuAction;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.actionreplay.model.RecordedAction;
import net.runelite.client.plugins.microbot.actionreplay.model.Recording;
import net.runelite.client.plugins.microbot.actionreplay.model.TargetType;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.awt.Rectangle;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

@Slf4j
public class ActionReplayScript extends Script
{
	private static final int TARGET_LOOKUP_RADIUS = 20;
	private static final long HOLD_POLL_MS = 200;

	private final AtomicBoolean abortFlag = new AtomicBoolean(false);
	private Recording recording;
	private Runnable onFinished;

	public boolean play(Recording recording, Runnable onFinished)
	{
		if (recording == null || recording.getActions() == null || recording.getActions().isEmpty())
		{
			log.warn("ActionReplay: recording is empty, nothing to play");
			return false;
		}
		this.recording = recording;
		this.onFinished = onFinished;
		this.abortFlag.set(false);

		log.info("ActionReplay: starting playback of '{}' ({} actions)", recording.getName(), recording.size());

		mainScheduledFuture = scheduledExecutorService.schedule(this::playbackLoop, 0, TimeUnit.MILLISECONDS);
		return true;
	}

	@Override
	public void shutdown()
	{
		abortFlag.set(true);
		super.shutdown();
	}

	private void playbackLoop()
	{
		try
		{
			while (!abortFlag.get() && !Thread.currentThread().isInterrupted())
			{
				runOnce();
			}
		}
		catch (RuntimeException e)
		{
			if (e.getCause() instanceof InterruptedException || abortFlag.get())
			{
				log.info("ActionReplay: playback stopped");
			}
			else
			{
				log.error("ActionReplay playback failed", e);
			}
		}
		finally
		{
			Runnable cb = onFinished;
			onFinished = null;
			if (cb != null)
			{
				cb.run();
			}
		}
	}

	private void runOnce()
	{
		clearSelectedWidget();
		for (int i = 0; i < recording.getActions().size(); i++)
		{
			if (abortFlag.get())
			{
				return;
			}
			RecordedAction action = recording.getActions().get(i);

			Integer ticks = action.getDelayTicksBefore();
			long delayDeadline = System.nanoTime();
			if (ticks != null && ticks > 0)
			{
				delayDeadline += TimeUnit.MILLISECONDS.toNanos(ticks * 600L);
				sleep(ticks * 600);
			}

			if (!holdStep(abortFlag::get,
				() -> InputArbiter.isHuman() || Microbot.pauseAllScripts.get(),
				Microbot::isLoggedIn, delayDeadline))
			{
				return;
			}

			if (action.getCondition() != null && !action.getCondition().check())
			{
				log.info("ActionReplay: skipping step #{} ({}) — condition '{}' false",
					i, action.describe(), action.getCondition().describe());
				continue;
			}

			if (!executeStep(action))
			{
				log.warn("ActionReplay: skipping step #{} ({})", i, action.describe());
				clearSelectedWidget();
			}
		}
	}

	static boolean holdStep(BooleanSupplier aborted, BooleanSupplier paused, BooleanSupplier loggedIn, long delayDeadline)
	{
		boolean loginWaitLogged = false;
		while (!aborted.getAsBoolean() && !Thread.currentThread().isInterrupted())
		{
			long remainingNanos = delayDeadline - System.nanoTime();
			if (!paused.getAsBoolean() && remainingNanos <= 0)
			{
				if (loggedIn.getAsBoolean())
				{
					return true;
				}
				if (!loginWaitLogged)
				{
					log.info("ActionReplay: not logged in, playback is waiting for login");
					loginWaitLogged = true;
				}
			}
			long waitMs = remainingNanos > 0
				? Math.min(HOLD_POLL_MS, TimeUnit.NANOSECONDS.toMillis(remainingNanos) + 1)
				: HOLD_POLL_MS;
			try
			{
				Thread.sleep(waitMs);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return false;
	}

	private boolean executeStep(RecordedAction a)
	{
		TargetType type = a.getTargetType();
		if (type == null)
		{
			type = TargetType.UNKNOWN;
		}

		String option = a.getMenuOption();
		log.debug("ActionReplay: step {} {} (type={})", option, a.getTargetName(), type);

		switch (type)
		{
			case NPC:
				return replayNpc(a);
			case GAME_OBJECT:
				return replayGameObject(a);
			case GROUND_ITEM:
				return replayGroundItem(a);
			case WALK:
				return replayWalk(a);
			case WIDGET:
			case PLAYER:
			case UNKNOWN:
			default:
				return replayRaw(a);
		}
	}

	private boolean replayNpc(RecordedAction a)
	{
		if (a.getTargetName() == null)
		{
			return false;
		}
Rs2NpcModel match = Microbot.getRs2NpcCache().query()
			.withName(a.getTargetName())
			.nearestOnClientThread(TARGET_LOOKUP_RADIUS);
		if (match == null)
		{
			return false;
		}
		return Rs2Npc.interact(match.getId(), a.getMenuOption());
	}

	private boolean replayGameObject(RecordedAction a)
	{
		if (a.getTargetName() == null)
		{
			log.warn("ActionReplay: no target name for game object step, skipping '{}'", a.describe());
			return false;
		}
Rs2TileObjectModel match = Microbot.getRs2TileObjectCache().query()
			.withName(a.getTargetName())
			.nearestOnClientThread(TARGET_LOOKUP_RADIUS);
		if (match == null)
		{
			log.warn("ActionReplay: no '{}' within {} tiles, skipping '{}'",
				a.getTargetName(), TARGET_LOOKUP_RADIUS, a.describe());
			return false;
		}
		return match.click(a.getMenuOption());
	}

	private boolean replayWalk(RecordedAction a)
	{
		WorldPoint dest = new WorldPoint(a.getTargetX(), a.getTargetY(), a.getTargetPlane());
		return Rs2Walker.walkTo(dest);
	}

	private boolean replayGroundItem(RecordedAction a)
	{
		if (a.getTargetName() == null)
		{
			return false;
		}
		return Rs2GroundItem.loot(a.getTargetName(), TARGET_LOOKUP_RADIUS);
	}

	private boolean replayRaw(RecordedAction a)
	{
		MenuAction ma = parseMenuAction(a.getMenuAction());
		if (ma == null)
		{
			log.warn("ActionReplay: unknown MenuAction '{}', cannot replay raw step", a.getMenuAction());
			return false;
		}

		int param1 = a.getParam1();

		if (ma == MenuAction.WIDGET_TARGET_ON_GAME_OBJECT || ma == MenuAction.WIDGET_TARGET_ON_NPC)
		{
			return replayTargetOnEntity(a, ma);
		}

		if (isTargetOnInventoryItem(a, ma))
		{
			return replayTargetOnInventoryItem(a, ma);
		}

		if ((param1 >>> 16) == InterfaceID.MAGIC_SPELLBOOK && !Rs2Widget.isWidgetVisible(param1))
		{
			Rs2Tab.switchTo(InterfaceTab.MAGIC);
		}

		if ((param1 >>> 16) > 0 && !Rs2Widget.isWidgetVisible(param1))
		{
			log.warn("ActionReplay: widget {} not visible, skipping '{}'", param1, a.describe());
			return false;
		}

		if (a.getItemId() > 0 && param1 > 0 && (param1 >>> 16) == InterfaceID.INVENTORY
			&& a.getMenuOption() != null && !a.getMenuOption().isEmpty())
		{
			String itemName = a.getTargetName();
			if (itemName == null || itemName.isEmpty())
			{
				log.warn("ActionReplay: no item name for inventory step, skipping '{}'", a.describe());
				return false;
			}
			if (!Rs2Inventory.hasItem(itemName, true))
			{
				log.warn("ActionReplay: item '{}' not in inventory, skipping '{}'", itemName, a.describe());
				return false;
			}
			return Rs2Inventory.interact(itemName, a.getMenuOption(), true);
		}

		return invoke(a, buildMenuEntry(a, ma, a.getParam0()));
	}

	private boolean replayTargetOnEntity(RecordedAction a, MenuAction ma)
	{
		String name = targetAfterArrow(a.getTargetName());
		if (name == null)
		{
			log.warn("ActionReplay: no target name after '->', skipping '{}'", a.describe());
			return false;
		}
		if (!sleepUntil(() -> Microbot.getClient().isWidgetSelected(), 1800))
		{
			log.warn("ActionReplay: the spell or item for '{}' was not selected, skipping", a.describe());
			return false;
		}
		if (ma == MenuAction.WIDGET_TARGET_ON_NPC)
		{
			Rs2NpcModel npc = Microbot.getRs2NpcCache().query()
				.withName(name)
				.nearestOnClientThread(TARGET_LOOKUP_RADIUS);
			if (npc != null)
			{
				return Rs2Npc.interact(npc.getId(), a.getMenuOption());
			}
		}
		else
		{
			Rs2TileObjectModel object = Microbot.getRs2TileObjectCache().query()
				.withName(name)
				.nearestOnClientThread(TARGET_LOOKUP_RADIUS);
			if (object != null)
			{
				return object.click(a.getMenuOption());
			}
		}
		log.warn("ActionReplay: no '{}' within {} tiles, skipping '{}'", name, TARGET_LOOKUP_RADIUS, a.describe());
		return false;
	}

	static String targetAfterArrow(String targetName)
	{
		if (targetName == null)
		{
			return null;
		}
		int arrow = targetName.lastIndexOf("->");
		if (arrow < 0)
		{
			return null;
		}
		String name = targetName.substring(arrow + 2).trim();
		return name.isEmpty() ? null : name;
	}

	private boolean replayTargetOnInventoryItem(RecordedAction a, MenuAction ma)
	{
		Rs2ItemModel item = Rs2Inventory.get(a.getItemId());
		if (item == null)
		{
			log.warn("ActionReplay: no item for '{}' in your inventory, skipping", a.describe());
			return false;
		}
		if (!sleepUntil(() -> Microbot.getClient().isWidgetSelected(), 1800))
		{
			log.warn("ActionReplay: the spell or item for '{}' was not selected, so the step was skipped. Check that you have the runes and Magic level for the spell and that the step before it (clicking the spell or item) worked.", a.describe());
			return false;
		}
		if (!Rs2Widget.isWidgetVisible(a.getParam1()) && !Rs2Tab.switchTo(InterfaceTab.INVENTORY))
		{
			log.warn("ActionReplay: could not open the inventory tab (close any open interface), skipping '{}'", a.describe());
			return false;
		}
		return invoke(a, buildMenuEntry(a, ma, item.getSlot()));
	}

	static boolean isTargetOnInventoryItem(RecordedAction a, MenuAction ma)
	{
		return ma == MenuAction.WIDGET_TARGET_ON_WIDGET
			&& a.getItemId() > 0
			&& a.getParam1() > 0
			&& (a.getParam1() >>> 16) == InterfaceID.INVENTORY;
	}

	static NewMenuEntry buildMenuEntry(RecordedAction a, MenuAction ma, int param0)
	{
		NewMenuEntry entry = new NewMenuEntry(
			a.getMenuOption(),
			a.getTargetName() != null ? a.getTargetName() : "",
			a.getIdentifier(),
			ma,
			param0,
			a.getParam1(),
			false
		);
		entry.setItemId(a.getItemId());
		return entry;
	}

	private boolean invoke(RecordedAction a, NewMenuEntry entry)
	{
		try
		{
			Rectangle rect = buildClickRect(a);
			Microbot.doInvoke(entry, rect);
			return true;
		}
		catch (Exception e)
		{
			log.warn("ActionReplay: doInvoke failed for step {}: {}", a.describe(), e.getMessage());
			return false;
		}
	}

	private void clearSelectedWidget()
	{
		Microbot.getClientThread().invoke(() ->
		{
			if (Microbot.getClient().isWidgetSelected())
			{
				Microbot.getClient().setWidgetSelected(false);
			}
		});
	}

	private Rectangle buildClickRect(RecordedAction a)
	{
		if (a.getCanvasX() > 0 && a.getCanvasY() > 0)
		{
			return new Rectangle(a.getCanvasX() - 2, a.getCanvasY() - 2, 4, 4);
		}
		return new Rectangle(1, 1);
	}

	private MenuAction parseMenuAction(String s)
	{
		if (s == null || s.isEmpty())
		{
			return null;
		}
		try
		{
			return MenuAction.valueOf(s);
		}
		catch (IllegalArgumentException ex)
		{
			return null;
		}
	}

	public boolean isPlaying()
	{
		return mainScheduledFuture != null && !mainScheduledFuture.isDone() && !abortFlag.get();
	}
}
