package net.runelite.client.plugins.microbot.hellrathunter;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.util.Locale;
import javax.inject.Inject;
import net.runelite.client.plugins.microbot.hellrathunter.HellratHunterConfig.Spice;
import net.runelite.client.plugins.microbot.hellrathunter.HellratHunterScript.Hitpoints;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.ProgressBarComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

public class HellratHunterOverlay extends OverlayPanel
{
    private static final Color ERROR = new Color(255, 158, 153);
    private static final Color TRACK = new Color(34, 39, 45);
    private static final Color HEALTHY = new Color(44, 115, 77);
    private static final Color LOW_HEALTH = new Color(154, 52, 50);
    private static final Color RAT_HEALTH = new Color(134, 83, 58);

    private final HellratHunterScript script;

    @Inject
    public HellratHunterOverlay(HellratHunterPlugin plugin, HellratHunterScript script)
    {
        super(plugin);
        this.script = script;
        panelComponent.setPreferredSize(new Dimension(252, 0));
        panelComponent.setGap(new Point(0, 3));
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        panelComponent.getChildren().add(TitleComponent.builder().text("[AnM] Hellrat Hunter").build());
        panelComponent.getChildren().add(LineComponent.builder().left(script.getStatus()).build());
        String error = script.getErrorMessage();
        if (!error.isEmpty())
        {
            panelComponent.getChildren().add(LineComponent.builder().left("Error: " + error).leftColor(ERROR).build());
        }
        long seconds = script.getRuntimeSeconds();
        addLine("Runtime", String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60));

        HellratHunterScript.CombatHealth health = script.getCombatHealth();
        addHealthBar("Cat", health.cat, health.cat.fraction() <= 0.5 ? LOW_HEALTH : HEALTHY);
        addHealthBar("Behemoth", health.rat, RAT_HEALTH);

        addLine("Food", "Raw karambwanji ×" + script.getFoodRemaining());
        int healed = script.getLastHealHitpoints();
        addLine("Last heal", healed < 0 ? "—" : "+" + healed + " HP observed");

        int target = script.getTargetSpices();
        if (target > 0)
        {
            addLine("Spice target", script.getTotalCollected() + " / " + target);
        }
        addSpice(Spice.RED, new Color(250, 142, 138));
        addSpice(Spice.ORANGE, new Color(255, 178, 115));
        addSpice(Spice.YELLOW, new Color(239, 211, 121));
        addSpice(Spice.BROWN, new Color(212, 166, 137));
        return super.render(graphics);
    }

    private void addLine(String label, String value)
    {
        panelComponent.getChildren().add(LineComponent.builder().left(label).right(value).build());
    }

    private void addHealthBar(String name, Hitpoints hitpoints, Color fill)
    {
        ProgressBarComponent bar = new ProgressBarComponent();
        bar.setLabelDisplayMode(ProgressBarComponent.LabelDisplayMode.TEXT_ONLY);
        bar.setBackgroundColor(TRACK);
        bar.setForegroundColor(fill);
        bar.setValue(100 * hitpoints.fraction());
        bar.setLeftLabel(name);
        bar.setRightLabel(hitpoints.current < 0 ? "—"
            : (hitpoints.estimated ? "~" : "") + hitpoints.current + " / " + hitpoints.maximum + " HP");
        panelComponent.getChildren().add(bar);
    }

    private void addSpice(Spice spice, Color color)
    {
        panelComponent.getChildren().add(LineComponent.builder()
            .left(spice.label + " spice").leftColor(color)
            .right(Integer.toString(script.getCollected(spice))).build());
    }
}
