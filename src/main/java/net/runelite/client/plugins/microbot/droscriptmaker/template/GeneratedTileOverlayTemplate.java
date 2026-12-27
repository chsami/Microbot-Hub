package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Polygon;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

/**
 * Optional 3D world tile indicator highlighting the active step's anchor tile.
 */
public class GeneratedTileOverlayTemplate extends Overlay
{
    private static final Color TILE_OUTLINE = new Color(200, 160, 84, 210);
    private static final Color TILE_FILL = new Color(200, 160, 84, 42);

    private final Client client;
    private final GeneratedScriptTemplate script;
    private final GeneratedConfigTemplate config;

    @Inject
    public GeneratedTileOverlayTemplate(
            Client client,
            GeneratedPluginTemplate plugin,
            GeneratedScriptTemplate script,
            GeneratedConfigTemplate config)
    {
        super(plugin);
        this.client = client;
        this.script = script;
        this.config = config;
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_SCENE);
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        if (!config.showTargetTileOverlay() || !script.isRunning())
        {
            return null;
        }
        WorldPoint target = script.getActiveTargetTile();
        if (target == null || client.getTopLevelWorldView() == null
                || target.getPlane() != client.getTopLevelWorldView().getPlane())
        {
            return null;
        }
        LocalPoint local = LocalPoint.fromWorld(client.getTopLevelWorldView(), target);
        if (local == null)
        {
            return null;
        }
        Polygon poly = Perspective.getCanvasTilePoly(client, local);
        if (poly != null)
        {
            OverlayUtil.renderPolygon(graphics, poly, TILE_OUTLINE, TILE_FILL, new BasicStroke(1.5f));
            String label = script.getActiveTargetLabel();
            if (label != null && !label.isEmpty())
            {
                Point textLoc = Perspective.getCanvasTextLocation(client, graphics, local, label, 18);
                if (textLoc != null)
                {
                    OverlayUtil.renderTextLocation(graphics, textLoc, label, new Color(232, 222, 200));
                }
            }
        }
        return null;
    }
}
