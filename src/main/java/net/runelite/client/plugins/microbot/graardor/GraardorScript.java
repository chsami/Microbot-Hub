package net.runelite.client.plugins.microbot.graardor;

import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController.Phase;
import net.runelite.client.plugins.microbot.graardor.input.BreakGate;

/**
 * The slow loop. The fight itself is tick-driven ({@link Driver}, on its own thread right after
 * each GameTick), so this only holds the break-handler lock while a live kill is running: a break
 * mid-cycle is a desync at best, a logout in the room at worst.
 */
public class GraardorScript extends Script
{
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GraardorScript.class);

	private final GraardorConfig config;
	private final BreakGate breakGate = new BreakGate();
	private volatile Driver driver;
	private volatile TickLog tlog;

	@Inject
	public GraardorScript(GraardorConfig config)
	{
		this.config = config;
	}

	public boolean run(Driver driver, TickLog tlog)
	{
		this.driver = driver;
		this.tlog = tlog;
		breakGate.arm();
		mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() ->
		{
			try
			{
				if (!Microbot.isLoggedIn())
				{
					return;
				}
				Driver d = this.driver;
				Snap s = d == null ? null : d.last;
				Phase p = d == null ? Phase.IDLE : d.controller().phase();
				boolean live = d != null && d.mode == GraardorConfig.Mode.LIVE && !d.userControl && s != null && s.inRoom
					&& d.liveState != Driver.LiveState.STOPPED;
				boolean practice = d != null && d.mode == GraardorConfig.Mode.PRACTICE && !d.userControl
					&& p != Phase.IDLE && p != Phase.DONE && p != Phase.HANDOFF;
				boolean fighting = live || practice;
				breakGate.sync(fighting, msg -> this.tlog.line("BREAK", msg));
			}
			catch (Exception ex)
			{
				log.trace("graardor loop", ex);
			}
		}, 0, 600, TimeUnit.MILLISECONDS);
		driver.scriptFuture = mainScheduledFuture;
		return true;
	}

	@Override
	public void shutdown()
	{
		breakGate.release();
		driver = null;
		super.shutdown();
	}
}
