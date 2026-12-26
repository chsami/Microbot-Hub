package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.inject.Inject;
import net.runelite.api.Skill;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayPriority;
import net.runelite.client.ui.overlay.components.BackgroundComponent;

/**
 * Clean, minimal 2-toned DRO status overlay bundled into every generated plugin JAR.
 */
public class GeneratedOverlayTemplate extends Overlay
{
    private static final int WIDTH = 240;
    private static final int PADDING = 10;
    private static final int ROW_HEIGHT = 16;

    private static final Font TITLE_FONT = FontManager.getRunescapeFont();
    private static final Font LABEL_FONT = FontManager.getRunescapeSmallFont();
    private static final Font VALUE_FONT = FontManager.getRunescapeFont();

    private final GeneratedScriptTemplate script;
    private final GeneratedConfigTemplate config;

    @Inject
    public GeneratedOverlayTemplate(
            GeneratedPluginTemplate plugin,
            GeneratedScriptTemplate script,
            GeneratedConfigTemplate config)
    {
        super(plugin);
        this.script = script;
        this.config = config;
        setPosition(OverlayPosition.TOP_LEFT);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(OverlayPriority.HIGH);
        setResizable(false);
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        if (!config.showOverlay())
        {
            return null;
        }

        Palette p = palette(config.overlayStyle());

        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"Runtime", script.getRuntimeDisplay()});
        int limit = config.loopLimit();
        String loopVal = limit > 0
                ? script.getCompletedLoops() + " / " + limit
                : String.valueOf(script.getCompletedLoops());
        if (script.getLoopsPerHour() > 0)
        {
            loopVal += " (" + script.getLoopsPerHour() + "/hr)";
        }
        rows.add(new String[]{"Loops", loopVal});
        rows.add(new String[]{"Doing", script.getCurrentStepLabel()});

        Skill primary = script.getPrimarySkill();
        if (primary != null)
        {
            rows.add(new String[]{primary.getName() + " XP",
                    String.format(Locale.US, "%,d (%,d/hr)",
                            script.getPrimarySkillXpGained(), script.getPrimarySkillXpPerHour())});
        }

        int height = 56 + rows.size() * ROW_HEIGHT + 8;

        Graphics2D g = (Graphics2D) graphics.create();
        try
        {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            new BackgroundComponent(p.bg, new Rectangle(0, 0, WIDTH, height), true).render(g);
            g.setStroke(new BasicStroke(1f));
            g.setColor(p.outerBorder);
            g.drawRect(0, 0, WIDTH - 1, height - 1);

            g.setColor(p.accent);
            g.fillRect(1, 1, WIDTH - 2, 2);

            drawText(g, TITLE_FONT, p.title, fit(g, TITLE_FONT, script.getPluginTitle(), WIDTH - PADDING * 2), PADDING, 18);
            drawText(g, LABEL_FONT, p.muted, fit(g, LABEL_FONT, script.getStatus(), WIDTH - PADDING * 2), PADDING, 32);

            // Subtle thin progress bar
            if (script.getTotalSteps() > 0)
            {
                int barW = WIDTH - PADDING * 2;
                g.setColor(new Color(0, 0, 0, 140));
                g.fillRect(PADDING, 40, barW, 4);
                double ratio = Math.max(0.0, Math.min(1.0,
                        (double) script.getCurrentStepNumber() / (double) script.getTotalSteps()));
                g.setColor(p.accent);
                g.fillRect(PADDING, 40, Math.max(4, (int) Math.round(barW * ratio)), 4);
            }

            int y = 60;
            FontMetrics valMetrics = g.getFontMetrics(VALUE_FONT);
            for (String[] row : rows)
            {
                drawText(g, LABEL_FONT, p.muted, row[0], PADDING, y);
                int maxValWidth = WIDTH - PADDING * 2 - 64;
                String fitted = fit(g, VALUE_FONT, row[1], maxValWidth);
                drawText(g, VALUE_FONT, p.text, fitted, WIDTH - PADDING - valMetrics.stringWidth(fitted), y);
                y += ROW_HEIGHT;
            }
        }
        finally
        {
            g.dispose();
        }
        return new Dimension(WIDTH, height);
    }

    private static void drawText(Graphics2D g, Font font, Color color, String text, int x, int y)
    {
        g.setFont(font);
        g.setColor(new Color(0, 0, 0, 180));
        g.drawString(text, x + 1, y + 1);
        g.setColor(color);
        g.drawString(text, x, y);
    }

    private static String fit(Graphics2D g, Font font, String value, int maxWidth)
    {
        String text = value == null ? "-" : value;
        FontMetrics fm = g.getFontMetrics(font);
        if (fm.stringWidth(text) <= maxWidth) return text;
        int end = text.length();
        while (end > 1 && fm.stringWidth(text.substring(0, end) + "...") > maxWidth) end--;
        return text.substring(0, end).trim() + "...";
    }

    private static Palette palette(GeneratedOverlayStyle style)
    {
        GeneratedOverlayStyle s = style == null ? GeneratedOverlayStyle.DRO_BRASS : style;
        switch (s)
        {
            case DRO_SLATE:
                return new Palette(new Color(42, 42, 42, 175), new Color(0, 0, 0, 225),
                        new Color(205, 211, 218, 225), new Color(232, 236, 240),
                        new Color(218, 222, 228), new Color(176, 184, 194));
            case MICROBOT_DARK:
                return new Palette(new Color(26, 29, 35, 205), new Color(50, 56, 66, 230),
                        new Color(184, 247, 4, 210), new Color(232, 236, 240),
                        new Color(212, 218, 224), new Color(148, 156, 166));
            case RUNELITE_STANDARD:
                return new Palette(new Color(38, 35, 32, 185), new Color(0, 0, 0, 210),
                        new Color(220, 138, 0, 220), new Color(255, 255, 255),
                        new Color(228, 228, 228), new Color(175, 175, 175));
            case DRO_BRASS:
            default:
                return new Palette(new Color(24, 27, 33, 212), new Color(122, 98, 56, 215),
                        new Color(200, 160, 84, 235), new Color(232, 226, 212),
                        new Color(218, 222, 228), new Color(142, 150, 162));
        }
    }

    private static final class Palette
    {
        final Color bg, outerBorder, accent, title, text, muted;

        Palette(Color bg, Color outerBorder, Color accent, Color title, Color text, Color muted)
        {
            this.bg = bg; this.outerBorder = outerBorder; this.accent = accent;
            this.title = title; this.text = text; this.muted = muted;
        }
    }
}
