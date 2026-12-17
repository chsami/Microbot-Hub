package net.runelite.client.plugins.microbot.herbrun;

import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Rs2Leprechaun;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HerbrunPlantRetryTest {

    private MockedStatic<Microbot> microbot;
    private HerbrunConfig config;
    private HerbPatch patch;
    private HerbrunScript script;

    @BeforeEach
    void setUp() throws Exception {
        microbot = mockStatic(Microbot.class);
        config = mock(HerbrunConfig.class);
        script = new HerbrunScript(mock(HerbrunPlugin.class), config);
        patch = mock(HerbPatch.class);
        when(patch.getRegionName()).thenReturn("Weiss");
        when(patch.getDisplayName()).thenReturn("Weiss");
        when(patch.getToggleName()).thenReturn("Enable Weiss Patch");
        Field field = HerbrunScript.class.getDeclaredField("currentPatch");
        field.setAccessible(true);
        field.set(script, patch);
    }

    @AfterEach
    void tearDown() {
        microbot.close();
    }

    @Test
    void failedPlantKeepsTheHerbPhaseAtFirst() {
        assertFalse(script.giveUpPlantingHerbPatch());
        assertFalse(script.giveUpPlantingHerbPatch());
    }

    @Test
    void unplantableWeissPatchIsSkippedWithFirePitHint() {
        script.giveUpPlantingHerbPatch();
        script.giveUpPlantingHerbPatch();

        assertTrue(script.giveUpPlantingHerbPatch());
        microbot.verify(() -> Microbot.log(argThat((String message) -> message.contains("Weiss herb patch after 3 tries")
                && message.contains("light the fire pit")
                && message.contains("Enable Weiss Patch"))));
    }

    @Test
    void otherPatchesAreSkippedWithoutFirePitHint() {
        when(patch.getRegionName()).thenReturn("Ardougne");
        when(patch.getDisplayName()).thenReturn("Ardougne");
        for (int i = 0; i < 3; i++) {
            script.giveUpPlantingHerbPatch();
        }

        microbot.verify(() -> Microbot.log(argThat((String message) -> message.contains("Ardougne herb patch after 3 tries")
                && !message.contains("fire pit"))));
    }

    @Test
    void plantRetryBudgetStartsOverAfterGivingUp() {
        for (int i = 0; i < 3; i++) {
            script.giveUpPlantingHerbPatch();
        }

        assertFalse(script.giveUpPlantingHerbPatch());
    }

    @Test
    void missingCompostWithoutLeprechaunPlantsWithoutCompost() {
        when(config.compostType()).thenReturn(CompostType.ULTRA);
        Rs2TileObjectModel obj = mock(Rs2TileObjectModel.class);
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Leprechaun> leprechaun = mockStatic(Rs2Leprechaun.class)) {
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.BUCKET_ULTRACOMPOST)).thenReturn(false);
            leprechaun.when(() -> Rs2Leprechaun.withdrawCompost(ItemID.BUCKET_ULTRACOMPOST)).thenReturn(false);

            assertTrue(script.applyCompost(obj));
        }
        verify(obj, never()).click(anyString());
        microbot.verify(() -> Microbot.log(argThat((String message) -> message.contains("Ultracompost")
                && message.contains("Planting without compost"))));
    }
}
