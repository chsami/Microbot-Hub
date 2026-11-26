package net.runelite.client.plugins.microbot.droslayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.droefficientwalker.TravelEquipment;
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

            equipment.when(() -> Rs2Equipment.isWearing(any(int[].class))).thenAnswer(wearing(ItemID.CLIMBING_BOOTS_G));
            assertEquals(true, satisfied.invoke(script, access));
            equipment.when(() -> Rs2Equipment.isWearing(any(int[].class))).thenAnswer(wearing(ItemID.DEATH_CLIMBINGBOOTS));
            assertEquals(true, satisfied.invoke(script, access));
            equipment.when(() -> Rs2Equipment.isWearing(any(int[].class))).thenAnswer(wearing(ItemID.LEATHER_BOOTS));
            assertEquals(false, satisfied.invoke(script, access));
            equipment.when(() -> Rs2Equipment.isWearing(any(int[].class))).thenReturn(false);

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

    @Test public void efficientWalkerAcceptsTheSameClimbingBootsDroSlayerCountsAsAccess() throws Exception {
        DroSlayerScript script = script(DroSlayerMaster.DURADEL);
        DroSlayerTaskRequirements.Requirement access = DroSlayerTaskRequirements.trollheimAccessRequirement();
        Method satisfied = DroSlayerScript.class.getDeclaredMethod("isTaskRequirementSatisfied",
                DroSlayerTaskRequirements.Requirement.class);
        satisfied.setAccessible(true);
        List<Class<?>> catalogs = List.of(
                Class.forName("net.runelite.client.plugins.microbot.droefficientwalker.TransportCatalog"),
                Class.forName("net.runelite.client.plugins.microbot.droefficientwalker.engine.TransportCatalog"));
        for (int boots : new int[]{ItemID.DEATH_CLIMBINGBOOTS, ItemID.CLIMBING_BOOTS_G, ItemID.LEATHER_BOOTS}) {
            try (var equipment = mockStatic(Rs2Equipment.class);
                 var travel = mockStatic(TravelEquipment.class);
                 var inventory = mockStatic(Rs2Inventory.class);
                 var player = mockStatic(Rs2Player.class);
                 var magic = mockStatic(Rs2Magic.class)) {
                equipment.when(() -> Rs2Equipment.isWearing(any(int[].class))).thenAnswer(wearing(boots));
                travel.when(() -> TravelEquipment.isWearing(any(int[].class))).thenAnswer(wearing(boots));
                inventory.when(() -> Rs2Inventory.hasItem(any(int[].class))).thenAnswer(wearing(boots));
                inventory.when(() -> Rs2Inventory.wield(any(int[].class))).thenAnswer(wearing(boots));
                boolean slayerAccepts = (boolean) satisfied.invoke(script, access);
                assertEquals(boots != ItemID.LEATHER_BOOTS, slayerAccepts, "boots " + boots);
                for (Class<?> catalog : catalogs) {
                    String name = catalog.getName() + " boots " + boots;
                    assertEquals(slayerAccepts, staticCall(catalog, "hasEquippedSpecialItemRequirement",
                            new Class<?>[]{String.class, int.class}, "CLIMBING_BOOTS", 1), name);
                    assertEquals(slayerAccepts, staticCall(catalog, "hasInventoryEquipmentRequirement",
                            new Class<?>[]{String.class}, "CLIMBING_BOOTS"), name);
                    assertEquals(slayerAccepts, staticCall(catalog, "equipRequirement",
                            new Class<?>[]{String.class}, "CLIMBING_BOOTS"), name);
                }
            }
        }
    }

    private static org.mockito.stubbing.Answer<Boolean> wearing(int id) {
        return invocation -> Arrays.stream((int[]) invocation.getRawArguments()[0]).anyMatch(value -> value == id);
    }

    private static Object staticCall(Class<?> type, String name, Class<?>[] parameters, Object... args) throws Exception {
        Method m = type.getDeclaredMethod(name, parameters); m.setAccessible(true); return m.invoke(null, args);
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
