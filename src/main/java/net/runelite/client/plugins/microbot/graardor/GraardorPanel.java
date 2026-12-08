package net.runelite.client.plugins.microbot.graardor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

/** Status box: mode, who has control, the cycle state, last desync, weapon check, log file. */
public class GraardorPanel extends OverlayPanel
{
	private final GraardorConfig config;
	private volatile Driver driver;
	private volatile TickLog tlog;

	@Inject
	GraardorPanel(GraardorConfig config)
	{
		this.config = config;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	void bind(Driver driver, TickLog tlog)
	{
		this.driver = driver;
		this.tlog = tlog;
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		Driver d = driver;
		if (d == null || !config.showOverlay())
		{
			return null;
		}
		panelComponent.setPreferredSize(new Dimension(260, 0));
		panelComponent.getChildren().add(TitleComponent.builder().text("GraarDoor-Altar " + GraardorPlugin.version)
			.color(Color.ORANGE).build());
		line("Mode", String.valueOf(config.runMode()));
		if (d.userControl)
		{
			panelComponent.getChildren().add(TitleComponent.builder().text("YOUR CONTROL").color(Color.RED).build());
		}
		if (d.mode == GraardorConfig.Mode.LIVE)
		{
			line("Loop", String.valueOf(d.liveState));
		}
		if (d.last != null)
		{
			line("Bandos KC", String.valueOf(d.last.bandosKc));
		}
		CycleController c = d.controller();
		line("Phase", c.phase() + (c.lane() == null ? "" : " " + c.lane().name + " " + c.dir()));
		line("Shots / recov.", c.shots() + " / " + c.recoveries());
		if (!c.lastDesync().isEmpty())
		{
			line("Last desync", c.lastDesync());
		}
		Snap s = d.last;
		if (s != null)
		{
			line("Weapon", s.weaponNote);
			line("HP / prayer", s.hpPercent() + "% / " + s.prayerPercent() + "%  brews " + s.brews + " restores " + s.restores);
			if (s.otherPlayers > 0)
			{
				line("Players", s.otherPlayers + " others in the room");
			}
		}
		if (!d.status.isEmpty())
		{
			line("", d.status);
		}
		TickLog t = tlog;
		if (t != null && t.getFile() != null)
		{
			line("Log", t.getFile().getName());
		}
		return super.render(g);
	}

	private void line(String left, String right)
	{
		panelComponent.getChildren().add(LineComponent.builder().left(left).right(right).build());
	}
}
