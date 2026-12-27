package net.runelite.client.plugins.microbot.aiofighter.bank;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class BankerScriptFinishedTaskTest {

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Slayer> slayer;
    private MockedStatic<Rs2Equipment> equipment;
    private BankerScript script;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        slayer = mockStatic(Rs2Slayer.class);
        equipment = mockStatic(Rs2Equipment.class);
        slayer.when(Rs2Slayer::getSlayerTaskProtectiveEquipment).thenReturn("Mirror shield");
        script = new BankerScript();
        script.config = mock(AIOFighterConfig.class);
        when(script.config.slayerMode()).thenReturn(true);
        when(script.config.slayerLocation()).thenReturn("None");
    }

    @AfterEach
    void tearDown() {
        equipment.close();
        slayer.close();
        microbot.close();
    }

    @Test
    void finishedTaskNeedsNoSlayerItems() {
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(false);
        assertFalse(script.needSlayerItems());
    }

    @Test
    void activeTaskStillNeedsProtectiveEquipment() {
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(true);
        assertTrue(script.needSlayerItems());
    }
}
