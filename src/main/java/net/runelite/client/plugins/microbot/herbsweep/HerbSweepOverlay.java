package net.runelite.client.plugins.microbot.herbsweep;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

public class HerbSweepOverlay extends OverlayPanel
{
	private static final Color HERB_GREEN = new Color(0x00, 0xC8, 0x53);

	private final SweepStatus status;
	private final HerbSweepConfig config;

	@Inject
	HerbSweepOverlay(SweepStatus status, HerbSweepConfig config)
	{
		this.status = status;
		this.config = config;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.showOverlay() || (!status.running && status.startedAt == 0))
		{
			return null;
		}
		panelComponent.setPreferredSize(new Dimension(190, 0));
		panelComponent.getChildren().add(TitleComponent.builder().text("Herb Sweep v" + HerbSweepPlugin.version).color(HERB_GREEN).build());
		panelComponent.getChildren().add(LineComponent.builder().left(status.state).right(status.job).build());
		panelComponent.getChildren().add(LineComponent.builder().left("Potions").right(String.format("%,d", status.potionsMade)).build());
		panelComponent.getChildren().add(LineComponent.builder().left("Unf / cleaned").right(String.format("%,d / %,d", status.unfMade, status.herbsCleaned)).build());
		if (status.secondariesSaved > 0)
		{
			panelComponent.getChildren().add(LineComponent.builder().left("Goggles saved").right(String.format("%,d", status.secondariesSaved)).build());
		}
		panelComponent.getChildren().add(LineComponent.builder().left("XP (per hour)").right(String.format("%,d (%,d)", status.xpGained, status.xpPerHour())).build());
		panelComponent.getChildren().add(LineComponent.builder().left("Runtime").right(HerbSweepPanel.formatDuration(status.elapsedMs())).build());
		return super.render(graphics);
	}
}
