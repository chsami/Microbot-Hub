package net.runelite.client.plugins.microbot.droslayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class DroSlayerTrollheimAccessTest {
    @Test public void everyTrollheimGodWarsLocationNeedsAccessButWildernessDoesNot() {
        for (DroSlayerLocation location : List.of(DroSlayerLocation.GOD_WARS_DUNGEON,
                DroSlayerLocation.GOD_WARS_AVIANSIES, DroSlayerLocation.GOD_WARS_SPIRITUAL_CREATURES)) {
            assertTrue(DroSlayerTaskRequirements.requiresTrollheimAccess(location.getDisplayName()), location.name());
            assertTrue(DroSlayerTaskRequirements.requiresTrollheimAccess(location.getKey()), location.name());
        }
        assertFalse(DroSlayerTaskRequirements.requiresTrollheimAccess("Wilderness God Wars Dungeon - Spiritual creatures"));
        assertFalse(DroSlayerTaskRequirements.requiresTrollheimAccess("Taverley Dungeon"));
        assertFalse(DroSlayerTaskRequirements.requiresTrollheimAccess(null));
    }

    @Test public void accessIsAMandatoryInventoryRequirementPreferringClimbingBoots() {
        DroSlayerTaskRequirements.Requirement access = DroSlayerTaskRequirements.trollheimAccessRequirement();
        assertFalse(access.isEquipped());
        assertEquals("Climbing boots", access.getPreferredName());
        assertEquals(List.of("Climbing boots", "Trollheim teleport"), Arrays.asList(access.getAcceptedNames()));
        assertFalse(access.getLabel().contains("travel "));
        assertTrue(DroSlayerBankSupplies.keep("Climbing boots", false, false, null, List.of(access)));
    }

    @Test public void departureAddsAccessOnlyForTrollheimGodWars() throws Exception {
        DroSlayerScript script = script(DroSlayerMaster.DURADEL);
        try (var slayer = mockStatic(Rs2Slayer.class)) {
            slayer.when(Rs2Slayer::getSlayerTask).thenReturn("Spiritual creatures");
            field(script, "taskLocationName", "God Wars - Spiritual Creatures");
            assertEquals(1, accessCount(departure(script)));
            assertEquals(0, accessCount(current(script)));
            field(script, "taskLocationName", "Taverley Dungeon");
            assertEquals(0, accessCount(departure(script)));
        }
        DroSlayerScript wilderness = script(DroSlayerMaster.KRYSTILIA);
        field(wilderness, "wildernessAssignment", DroSlayerWildernessTasks.forAssignedTask("Spiritual creatures"));
        field(wilderness, "taskLocationName", "Wilderness God Wars Dungeon - Spiritual creatures");
        try (var reader = mockStatic(DroSlayerWildernessTaskReader.class)) {
            reader.when(DroSlayerWildernessTaskReader::getTaskName).thenReturn("Spiritual creatures");
            assertEquals(0, accessCount(departure(wilderness)));
        }
    }

    @Test public void wornBootsCarriedTabletOrCastableSpellSatisfyAccess() throws Exception {
        DroSlayerScript script = script(DroSlayerMaster.DURADEL);
        DroSlayerTaskRequirements.Requirement access = DroSlayerTaskRequirements.trollheimAccessRequirement();
        Method satisfied = DroSlayerScript.class.getDeclaredMethod("isTaskRequirementSatisfied",
                DroSlayerTaskRequirements.Requirement.class);
        satisfied.setAccessible(true);
        try (var equipment = mockStatic(Rs2Equipment.class);
             var inventory = mockStatic(Rs2Inventory.class);
             var player = mockStatic(Rs2Player.class);
             var magic = mockStatic(Rs2Magic.class)) {
            assertEquals(false, satisfied.invoke(script, access));

            equipment.when(() -> Rs2Equipment.isWearing("Climbing boots", true)).thenReturn(false);
            equipment.when(() -> Rs2Equipment.isWearing("Climbing boots", false)).thenReturn(true);
            assertEquals(true, satisfied.invoke(script, access));
            equipment.when(() -> Rs2Equipment.isWearing("Climbing boots", false)).thenReturn(false);

            inventory.when(() -> Rs2Inventory.itemQuantity("Trollheim teleport", false)).thenReturn(1);
            assertEquals(true, satisfied.invoke(script, access));
            inventory.when(() -> Rs2Inventory.itemQuantity("Trollheim teleport", false)).thenReturn(0);

            magic.when(() -> Rs2Magic.canCast(Rs2Spells.TROLLHEIM_TELEPORT)).thenReturn(true);
            player.when(() -> Rs2Player.getQuestState(Quest.EADGARS_RUSE)).thenReturn(QuestState.IN_PROGRESS);
            assertEquals(false, satisfied.invoke(script, access));
            player.when(() -> Rs2Player.getQuestState(Quest.EADGARS_RUSE)).thenReturn(QuestState.FINISHED);
            assertEquals(true, satisfied.invoke(script, access));
        }
    }

    private static long accessCount(List<DroSlayerTaskRequirements.Requirement> requirements) {
        return requirements.stream()
                .filter(r -> DroSlayerTaskRequirements.TROLLHEIM_ACCESS_LABEL.equals(r.getLabel())).count();
    }

    @SuppressWarnings("unchecked")
    private static List<DroSlayerTaskRequirements.Requirement> departure(DroSlayerScript script) throws Exception {
        return (List<DroSlayerTaskRequirements.Requirement>) call(script, "departureTaskRequirements");
    }

    @SuppressWarnings("unchecked")
    private static List<DroSlayerTaskRequirements.Requirement> current(DroSlayerScript script) throws Exception {
        return (List<DroSlayerTaskRequirements.Requirement>) call(script, "currentTaskRequirements");
    }

    private static DroSlayerScript script(DroSlayerMaster master) throws Exception {
        DroSlayerScript script = new DroSlayerScript();
        DroSlayerConfig config = mock(DroSlayerConfig.class);
        when(config.slayerMaster()).thenReturn(master);
        field(script, "config", config);
        return script;
    }

    private static void field(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name); f.setAccessible(true); f.set(target, value);
    }

    private static Object call(Object target, String name) throws Exception {
        Method m = target.getClass().getDeclaredMethod(name); m.setAccessible(true); return m.invoke(target);
    }
}
