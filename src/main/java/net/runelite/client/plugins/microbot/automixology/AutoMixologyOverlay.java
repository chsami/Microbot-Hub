package net.runelite.client.plugins.microbot.automixology;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import net.runelite.client.plugins.microbot.automixology.data.Order;
import net.runelite.client.plugins.microbot.automixology.data.OrderBook;
import net.runelite.client.plugins.microbot.automixology.data.Paste;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

/** State, orders, hopper paste and resin gained. Reads only values the script and plugin already hold. */
public class AutoMixologyOverlay extends OverlayPanel
{
	private final AutoMixologyPlugin plugin;

	@Inject
	AutoMixologyOverlay(AutoMixologyPlugin plugin)
	{
		super(plugin);
		this.plugin = plugin;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		AutoMixologyScript script = plugin.script();
		panelComponent.setPreferredSize(new Dimension(230, 0));
		panelComponent.getChildren().add(TitleComponent.builder()
			.text("Auto Mixology v" + AutoMixologyPlugin.version)
			.color(new Color(0xA855F7))
			.build());

		AutoMixologyScript.State state = script.getCurrentState();
		boolean stopped = state == AutoMixologyScript.State.STOPPED;
		panelComponent.getChildren().add(LineComponent.builder()
			.left("State")
			.right(state == null ? "-" : state.name())
			.rightColor(stopped ? Color.RED : Color.GREEN)
			.build());
		String status = script.getStatus();
		if (status != null && !status.isEmpty())
		{
			panelComponent.getChildren().add(LineComponent.builder()
				.left(status)
				.leftColor(stopped ? Color.RED : Color.WHITE)
				.build());
		}

		String pace = script.getPace();
		if (pace != null)
		{
			panelComponent.getChildren().add(LineComponent.builder()
				.left("Pace")
				.right(pace)
				.rightColor(script.isFocused() ? Color.CYAN : Color.ORANGE)
				.build());
		}

		OrderBook book = plugin.lab().book();
		List<Order> orders = book.orders();
		for (int i = 0; i < orders.size(); i++)
		{
			Order o = orders.get(i);
			boolean done = book.isFulfilled(i);
			panelComponent.getChildren().add(LineComponent.builder()
				.left(o.modifier().displayName() + " " + o.mix().code())
				.right(done ? "done" : "open")
				.rightColor(done ? Color.GREEN : Color.LIGHT_GRAY)
				.build());
		}

		AutoMixologyScript.Obs obs = script.getObs();
		if (obs != null)
		{
			panelComponent.getChildren().add(LineComponent.builder()
				.left("Hopper M/A/L")
				.right(obs.hopper.get(Paste.MOX) + "/" + obs.hopper.get(Paste.AGA) + "/" + obs.hopper.get(Paste.LYE))
				.build());

			Map<Paste, Integer> start = script.getStartPoints();
			if (start != null)
			{
				Duration run = script.getRunTime();
				double hours = Math.max(run.getSeconds(), 1) / 3600.0;
				int m = obs.points.get(Paste.MOX) - start.get(Paste.MOX);
				int a = obs.points.get(Paste.AGA) - start.get(Paste.AGA);
				int l = obs.points.get(Paste.LYE) - start.get(Paste.LYE);
				panelComponent.getChildren().add(LineComponent.builder()
					.left("Resin M/A/L")
					.right("+" + m + "/+" + a + "/+" + l)
					.build());
				panelComponent.getChildren().add(LineComponent.builder()
					.left("Per hour")
					.right((int) (m / hours) + "/" + (int) (a / hours) + "/" + (int) (l / hours))
					.rightColor(Color.YELLOW)
					.build());
			}
		}

		panelComponent.getChildren().add(LineComponent.builder()
			.left("Hand-ins")
			.right(String.valueOf(script.getHandIns()))
			.build());

		if (Rs2AntibanSettings.antibanEnabled)
		{
			Rs2Antiban.renderAntibanOverlayComponents(panelComponent);
		}

		Duration run = script.getRunTime();
		panelComponent.getChildren().add(LineComponent.builder()
			.left("Runtime")
			.right(String.format("%02d:%02d:%02d", run.toHours(), run.toMinutesPart(), run.toSecondsPart()))
			.build());

		return super.render(graphics);
	}
}
