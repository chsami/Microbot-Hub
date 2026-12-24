package net.runelite.client.plugins.microbot.tutorialisland;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

import javax.inject.Inject;
import java.awt.*;

public class TutorialIslandOverlay extends OverlayPanel {
    
    TutorialIslandPlugin plugin;
    @Inject
    TutorialIslandOverlay(TutorialIslandPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
        setPosition(OverlayPosition.TOP_LEFT);
        setNaughty();
    }
    
    @Override
    public Dimension render(Graphics2D graphics) {
        try {
            panelComponent.setPreferredSize(new Dimension(200, 300));
            panelComponent.getChildren().add(TitleComponent.builder()
                    .text("Micro TutorialIsland V" + TutorialIslandPlugin.version)
                    .color(Color.GREEN)
                    .build());

            panelComponent.getChildren().add(LineComponent.builder().build());

            TutorialIslandScript script = plugin.tutorialIslandScript;
            boolean assisted = script.isAssistMode();
            if (assisted) {
                script.getAssist().draw(graphics, getBounds());
            }
            panelComponent.getChildren().add(LineComponent.builder()
                    .left(assisted ? script.getAssist().getStatus() : Microbot.status)
                    .right(assisted ? "ASSIST" : "AUTO")
                    .build());
            
            if (plugin.isToggleDevOverlay()) {
                if (TutorialIslandScript.status != null) {
                    panelComponent.getChildren().add(LineComponent.builder()
                            .left("State:")
                            .right(TutorialIslandScript.status.toString())
                            .build());
                }

                panelComponent.getChildren().add(LineComponent.builder()
                        .left("Progress (281):")
                        .right(Integer.toString(Microbot.getVarbitPlayerValue(281)))
                        .build());
            }
        } catch(Exception ex) {
            System.out.println(ex.getMessage());
        }
        return super.render(graphics);
    }
}
