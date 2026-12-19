package net.runelite.client.plugins.microbot.emirsarena;

import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

import javax.inject.Inject;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;

public class EmirsArenaOverlay extends OverlayPanel
{
	private final EmirsArenaConfig config;
	private final EmirsArenaScript script;

	@Inject
	EmirsArenaOverlay(EmirsArenaPlugin plugin, EmirsArenaConfig config, EmirsArenaScript script)
	{
		super(plugin);
		this.config = config;
		this.script = script;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.showOverlay())
		{
			return null;
		}
		panelComponent.getChildren().clear();
		panelComponent.setPreferredSize(new Dimension(175, 0));
		panelComponent.getChildren().add(TitleComponent.builder()
			.text("Emir's Arena " + EmirsArenaPlugin.version)
			.color(new Color(0x9AAE5E))
			.build());
		int goal = config.pointsGoal();
		panelComponent.getChildren().add(LineComponent.builder()
			.left("Points:")
			.right(goal > 0 ? script.getPointsGained() + " / " + goal : String.valueOf(script.getPointsGained()))
			.build());
		panelComponent.getChildren().add(LineComponent.builder()
			.left("Runtime:")
			.right(formatRuntime(script.getRuntimeMs()))
			.build());
		panelComponent.getChildren().add(LineComponent.builder()
			.left("Duels:")
			.right(String.valueOf(script.getDuels()))
			.build());
		panelComponent.getChildren().add(LineComponent.builder()
			.left("Doing:")
			.right(script.getStatus())
			.build());
		return super.render(graphics);
	}

	/** 4m 1s style; hours only once there are any. */
	private static String formatRuntime(long ms)
	{
		long t = ms / 1000;
		long h = t / 3600, m = (t % 3600) / 60, sec = t % 60;
		return h > 0 ? h + "h " + m + "m " + sec + "s" : m + "m " + sec + "s";
	}
}
