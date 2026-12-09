package net.runelite.client.plugins.microbot.firemakingplus;

import net.runelite.api.Client;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.ui.overlay.components.LayoutableRenderableEntity;
import net.runelite.client.ui.overlay.components.LineComponent;
import org.junit.jupiter.api.Test;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AutoFiremakingPlusTargetLevelTest {

    @Test
    void effectiveTargetLevelCapsAtTheMaxRealLevel() {
        assertEquals(0, AutoFiremakingPlusScript.effectiveTargetLevel(0));
        assertEquals(50, AutoFiremakingPlusScript.effectiveTargetLevel(50));
        assertEquals(99, AutoFiremakingPlusScript.effectiveTargetLevel(99));
        assertEquals(99, AutoFiremakingPlusScript.effectiveTargetLevel(500));
        assertDoesNotThrow(() -> Experience.getXpForLevel(AutoFiremakingPlusScript.effectiveTargetLevel(500)));
    }

    @Test
    void overlayRendersTargetAndEtaWhenTheSavedTargetLevelIsAboveTheMax() throws Exception {
        AutoFiremakingPlusScript script = new AutoFiremakingPlusScript();
        setField(script, "startTimeMillis", System.currentTimeMillis() - 3_600_000L);
        setField(script, "startSkillXp", 100_000);
        setField(script, "startSkillLevel", 50);

        AutoFiremakingPlusPlugin plugin = mock(AutoFiremakingPlusPlugin.class);
        when(plugin.getScript()).thenReturn(script);
        Client client = mock(Client.class);
        when(client.getRealSkillLevel(Skill.FIREMAKING)).thenReturn(60);
        when(client.getSkillExperience(Skill.FIREMAKING)).thenReturn(300_000);
        AutoFiremakingPlusConfig config = mock(AutoFiremakingPlusConfig.class);
        when(config.targetLevel()).thenReturn(500);

        AutoFiremakingPlusOverlay overlay = new AutoFiremakingPlusOverlay(plugin, client, config);
        overlay.setClearChildren(false);

        Graphics2D graphics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        try {
            overlay.render(graphics);
        } finally {
            graphics.dispose();
        }

        Map<String, String> lines = new HashMap<>();
        for (LayoutableRenderableEntity child : overlay.getPanelComponent().getChildren()) {
            if (child instanceof LineComponent) {
                lines.put((String) getField(child, "left"), (String) getField(child, "right"));
            }
        }
        assertEquals("99 (39 to go)", lines.get("Target:"));
        assertTrue(lines.containsKey("ETA:"));
        assertTrue(overlay.getPanelComponent().getChildren().contains(overlay.pauseButton));
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object getField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
