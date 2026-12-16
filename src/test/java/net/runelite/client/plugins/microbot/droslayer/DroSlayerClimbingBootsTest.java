package net.runelite.client.plugins.microbot.droslayer;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DroSlayerClimbingBootsTest {
    @Test
    void onlyTrollheimGodWarsTasksNeedClimbingBoots() {
        assertTrue(DroSlayerTaskRequirements.needsClimbingBoots("God Wars - Spiritual Creatures"));
        assertTrue(DroSlayerTaskRequirements.needsClimbingBoots("God Wars - Aviansies"));
        assertFalse(DroSlayerTaskRequirements.needsClimbingBoots("Wilderness God Wars Dungeon - Spiritual creatures"));
        assertFalse(DroSlayerTaskRequirements.needsClimbingBoots("Taverley Dungeon"));
        assertFalse(DroSlayerTaskRequirements.needsClimbingBoots(null));
    }

    @Test
    void climbingBootsAreADepartureItemThatIsKeptAtTheBank() {
        DroSlayerTaskRequirements.Requirement boots = DroSlayerTaskRequirements.climbingBoots();
        assertFalse(boots.isEquipped());
        assertEquals("Climbing boots", boots.getPreferredName());
        assertTrue(boots.getLabel().contains("travel "));
        assertTrue(DroSlayerBankSupplies.keep("Climbing boots", false, false, null, List.of(boots)));
        assertTrue(DroSlayerBankSupplies.keep("Climbing boots (g)", false, false, null, List.of(boots)));
        assertArrayEquals(new int[]{3105, 23413}, DroSlayerTaskRequirements.CLIMBING_BOOTS_IDS);
    }

    @Test
    void travelStopNamesClimbingBootsOnlyWhenTheyAreMissing() {
        String missing = DroSlayerTaskRequirements.travelStopMessage("God Wars - Spiritual Creatures", false);
        assertTrue(missing.contains("cannot reach God Wars without Climbing boots"));
        assertTrue(missing.contains("Trollheim Teleport"));
        String generic = "[Dro] Slayer 2 could not recover task travel. Logging out safely.";
        assertEquals(generic, DroSlayerTaskRequirements.travelStopMessage("God Wars - Spiritual Creatures", true));
        assertEquals(generic, DroSlayerTaskRequirements.travelStopMessage("Wilderness God Wars Dungeon - Bloodveld", false));
        assertEquals(generic, DroSlayerTaskRequirements.travelStopMessage("Taverley Dungeon", false));
    }
}
