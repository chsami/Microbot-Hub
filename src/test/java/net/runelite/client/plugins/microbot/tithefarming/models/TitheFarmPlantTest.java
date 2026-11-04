package net.runelite.client.plugins.microbot.tithefarming.models;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class TitheFarmPlantTest {

    private static final WorldPoint PATCH = new WorldPoint(1792 + 35, 3520 + 25, 0);

    @Test
    void blightedPlantsAreFoundAsPatchesAndReportedDead() {
        assertDead(ObjectID.HOSIDIUS_TITHE_A_1_DEAD);
        assertDead(ObjectID.HOSIDIUS_TITHE_A_2_DEAD);
        assertDead(ObjectID.HOSIDIUS_TITHE_A_3_DEAD);
        assertDead(ObjectID.HOSIDIUS_TITHE_A_4_DEAD);
        assertDead(ObjectID.HOSIDIUS_TITHE_B_2_DEAD);
        assertDead(ObjectID.HOSIDIUS_TITHE_C_3_DEAD);
    }

    @Test
    void growingPlantsAndEmptyPatchesAreNotDead() {
        for (int id : new int[]{ObjectID.HOSIDIUS_TITHE_EMPTY, ObjectID.HOSIDIUS_TITHE_A_2_DRY, ObjectID.HOSIDIUS_TITHE_A_4}) {
            Lookup lookup = lookUp(id);
            assertTrue(lookup.matches, "patch id " + id + " should be found");
            assertFalse(lookup.dead, "patch id " + id + " should not be dead");
        }
    }

    @Test
    void aDryPlantWithMostOfItsStageLeftCanWaitForThePlantingPass() {
        assertFalse(windowClosing(ObjectID.HOSIDIUS_TITHE_A_2_DRY, Instant.now().minusSeconds(70)));
        assertFalse(windowClosing(ObjectID.HOSIDIUS_TITHE_B_3_DRY, Instant.now().minusSeconds(130)));
    }

    @Test
    void aDryPlantCloseToItsNextGrowthMustBeWateredNow() {
        assertTrue(windowClosing(ObjectID.HOSIDIUS_TITHE_A_2_DRY, Instant.now().minusSeconds(100)));
        assertTrue(windowClosing(ObjectID.HOSIDIUS_TITHE_C_3_DRY, Instant.now().minusSeconds(160)));
        assertTrue(windowClosing(ObjectID.HOSIDIUS_TITHE_A_2_DRY, Instant.now().minusSeconds(125)));
    }

    @Test
    void aDryPlantWithAnUnknownPlantingTimeIsTreatedAsUrgent() {
        assertTrue(windowClosing(ObjectID.HOSIDIUS_TITHE_A_2_DRY, null));
    }

    @Test
    void aDryPlantWithinThePlantingMarginIsUrgentOnlyWhileThePlantingPassRuns() {
        Instant planted = Instant.now().minusSeconds(85);
        assertFalse(windowClosing(ObjectID.HOSIDIUS_TITHE_A_2_DRY, planted, TitheFarmPlant.WATERING_MARGIN));
        assertTrue(windowClosing(ObjectID.HOSIDIUS_TITHE_A_2_DRY, planted, TitheFarmPlant.PLANTING_MARGIN));
    }

    @Test
    void theWateringDeadlineIsTheNextGrowthOfADryPlant() {
        Instant planted = Instant.now().minusSeconds(70);
        assertEquals(planted.plusSeconds(120), deadline(ObjectID.HOSIDIUS_TITHE_A_2_DRY, planted));
        assertEquals(planted.plusSeconds(180), deadline(ObjectID.HOSIDIUS_TITHE_B_3_DRY, planted));
        assertEquals(Instant.MIN, deadline(ObjectID.HOSIDIUS_TITHE_C_2_DRY, null));
        assertNull(deadline(ObjectID.HOSIDIUS_TITHE_A_2_WET, planted));
        assertNull(deadline(ObjectID.HOSIDIUS_TITHE_A_1_DRY, planted));
    }

    @Test
    void onlyDrySeedlingsAreSeedlings() {
        assertTrue(seedling(ObjectID.HOSIDIUS_TITHE_A_1_DRY));
        assertTrue(seedling(ObjectID.HOSIDIUS_TITHE_B_1_DRY));
        assertTrue(seedling(ObjectID.HOSIDIUS_TITHE_C_1_DRY));
        assertFalse(seedling(ObjectID.HOSIDIUS_TITHE_A_1_WET));
        assertFalse(seedling(ObjectID.HOSIDIUS_TITHE_A_2_DRY));
        assertFalse(seedling(ObjectID.HOSIDIUS_TITHE_EMPTY));
    }

    @Test
    void wateredSeedlingsEmptyPatchesAndHarvestablePlantsAreNeverUrgent() {
        Instant longAgo = Instant.now().minusSeconds(175);
        for (int id : new int[]{ObjectID.HOSIDIUS_TITHE_A_2_WET, ObjectID.HOSIDIUS_TITHE_A_1_DRY, ObjectID.HOSIDIUS_TITHE_EMPTY, ObjectID.HOSIDIUS_TITHE_A_4}) {
            assertFalse(windowClosing(id, longAgo), "patch id " + id + " should not be urgent");
        }
    }

    private static void assertDead(int id) {
        Lookup lookup = lookUp(id);
        assertTrue(lookup.matches, "dead id " + id + " should be found as a tithe patch");
        assertTrue(lookup.dead, "dead id " + id + " should be reported dead");
    }

    private static Lookup lookUp(int id) {
        return withPatch(id, plant -> new Lookup(plant.getGameObject() != null, plant.isDead()));
    }

    private static boolean windowClosing(int id, Instant planted) {
        return withPatch(id, plant -> {
            plant.setPlanted(planted);
            return plant.isWateringWindowClosing();
        });
    }

    private static boolean windowClosing(int id, Instant planted, Duration margin) {
        return withPatch(id, plant -> {
            plant.setPlanted(planted);
            return plant.isWateringWindowClosing(margin);
        });
    }

    private static boolean seedling(int id) {
        return withPatch(id, TitheFarmPlant::isSeedling);
    }

    private static Instant deadline(int id, Instant planted) {
        return withPatch(id, plant -> {
            plant.setPlanted(planted);
            return plant.getWateringDeadline();
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T withPatch(int id, Function<TitheFarmPlant, T> check) {
        Rs2TileObjectModel model = mock(Rs2TileObjectModel.class);
        when(model.getId()).thenReturn(id);
        when(model.getWorldLocation()).thenReturn(PATCH);
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
        ArgumentCaptor<Predicate<Rs2TileObjectModel>> filter = ArgumentCaptor.forClass(Predicate.class);
        when(query.where(filter.capture())).thenReturn(query);
        when(query.first()).thenAnswer(call -> filter.getValue().test(model) ? model : null);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            return check.apply(new TitheFarmPlant(35, 25, 1));
        }
    }

    private static final class Lookup {
        final boolean matches;
        final boolean dead;

        Lookup(boolean matches, boolean dead) {
            this.matches = matches;
            this.dead = dead;
        }
    }
}
