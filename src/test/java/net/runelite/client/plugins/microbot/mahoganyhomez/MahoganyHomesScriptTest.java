package net.runelite.client.plugins.microbot.mahoganyhomez;

import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MahoganyHomesScriptTest {

    @Test
    void closestContractLocationIsNullWithoutPlayerLocation() {
        assertNull(MahoganyHomesScript.getClosestContractLocation(null));
    }

    @Test
    void closestContractLocationPicksNearestOffice() {
        assertEquals(ContractLocation.MAHOGANY_HOMES_VARROCK.getLocation(),
                MahoganyHomesScript.getClosestContractLocation(new WorldPoint(3213, 3424, 0)));
        assertEquals(ContractLocation.MAHOGANY_HOMES_FALADOR.getLocation(),
                MahoganyHomesScript.getClosestContractLocation(new WorldPoint(2965, 3380, 0)));
        assertEquals(ContractLocation.MAHOGANY_HOMES_ARDOUGNE.getLocation(),
                MahoganyHomesScript.getClosestContractLocation(new WorldPoint(2662, 3305, 0)));
        assertEquals(ContractLocation.MAHOGANY_HOMES_HOSIDIUS.getLocation(),
                MahoganyHomesScript.getClosestContractLocation(new WorldPoint(1760, 3600, 0)));
    }

    @Test
    void isAwayFromHomeIsFalseWithoutHomeOrPlayerLocation() {
        MahoganyHomesScript script = scriptWithPlugin();
        assertFalse(script.isAwayFromHome(null, new WorldPoint(3213, 3424, 0)));
        assertFalse(script.isAwayFromHome(Home.JESS, null));
        assertFalse(script.isAwayFromHome(null, null));
    }

    @Test
    void isAwayFromHomeComparesPlayerLocationToHomeArea() {
        MahoganyHomesScript script = scriptWithPlugin();
        assertTrue(script.isAwayFromHome(Home.JESS, new WorldPoint(3213, 3424, 0)));
        assertFalse(script.isAwayFromHome(Home.JESS, new WorldPoint(2615, 3293, 1)));
    }

    @Test
    void fixableObjectIdsSkipsHotspotsBeyondHomeObjectCount() {
        Set<Integer> ids = MahoganyHomesScript.getFixableObjectIds(Arrays.asList(Hotspot.values()), HotspotObjects.ROSS);
        assertEquals(HotspotObjects.ROSS.objects.length, ids.size());
        assertTrue(ids.contains(HotspotObjects.ROSS.objects[6].getObjectId()));
    }

    @Test
    void fixableObjectIdsSkipsHotspotsBeyondSixObjectHome() {
        Set<Integer> ids = MahoganyHomesScript.getFixableObjectIds(
                Arrays.asList(Hotspot.MAHOGANY_HOMES_HOTSPOT_1, Hotspot.MAHOGANY_HOMES_HOTSPOT_7, Hotspot.MAHOGANY_HOMES_HOTSPOT_8),
                HotspotObjects.SARAH);
        assertEquals(Set.of(HotspotObjects.SARAH.objects[0].getObjectId()), ids);
    }

    @Test
    void fixableObjectIdsMapsAllHotspotsForEightObjectHome() {
        Set<Integer> ids = MahoganyHomesScript.getFixableObjectIds(Arrays.asList(Hotspot.values()), HotspotObjects.JESS);
        assertEquals(8, ids.size());
        assertTrue(ids.contains(HotspotObjects.JESS.objects[7].getObjectId()));
    }

    @Test
    void fixableObjectsIsEmptyWhenCurrentHomeIsCleared() {
        MahoganyHomesScript script = scriptWithPlugin();
        assertTrue(script.getFixableObjects(null).isEmpty());
    }

    @Test
    void readyFurnitureIsNullWhenCurrentHomeIsCleared() {
        MahoganyHomesScript script = scriptWithPlugin();
        assertNull(script.readyFurniture(null));
    }

    @Test
    void contactActionIndexFindsNpcOptionOnSpell() {
        assertEquals(1, MahoganyHomesScript.contactActionIndex(new String[] {"Cast", "<col=ff9040>Amy</col>", null, "Honest Jimmy"}, "Amy"));
        assertEquals(0, MahoganyHomesScript.contactActionIndex(new String[] {"amy"}, "Amy"));
    }

    @Test
    void contactActionIndexIsNegativeWithoutNpcOption() {
        assertEquals(-1, MahoganyHomesScript.contactActionIndex(null, "Amy"));
        assertEquals(-1, MahoganyHomesScript.contactActionIndex(new String[] {"Cast", null, "Honest Jimmy"}, "Amy"));
        assertEquals(-1, MahoganyHomesScript.contactActionIndex(new String[] {"Cast"}, null));
    }

    @Test
    void contractTierDialogueRecognisesAmysOptions() {
        assertTrue(MahoganyHomesScript.isContractTierDialogue(Arrays.asList(
                "Beginner Contract",
                "<col=000000>Novice Contract (Requires 20 Construction)</col>",
                "Adept Contract (Requires 50 Construction)",
                "Expert Contract (Requires 70 Construction)",
                "I'll pass actually.")));
    }

    @Test
    void contractTierDialogueRejectsOtherContacts() {
        assertFalse(MahoganyHomesScript.isContractTierDialogue(null));
        assertFalse(MahoganyHomesScript.isContractTierDialogue(Arrays.asList()));
        assertFalse(MahoganyHomesScript.isContractTierDialogue(Arrays.asList(
                "Can you repair my pouches?",
                null,
                "Nothing, sorry.")));
    }

    @Test
    void hasLeftPlaneIsFalseWithoutPlayerLocation() {
        assertFalse(MahoganyHomesScript.hasLeftPlane(null, 0));
        assertFalse(MahoganyHomesScript.hasLeftPlane(null, 1));
    }

    @Test
    void hasLeftPlaneComparesPlayerPlane() {
        assertFalse(MahoganyHomesScript.hasLeftPlane(new WorldPoint(2615, 3293, 0), 0));
        assertTrue(MahoganyHomesScript.hasLeftPlane(new WorldPoint(2615, 3293, 1), 0));
        assertTrue(MahoganyHomesScript.hasLeftPlane(new WorldPoint(2615, 3293, 0), 1));
    }

    @Test
    void isOnPlaneIsFalseWithoutPlayerLocation() {
        assertFalse(MahoganyHomesScript.isOnPlane(null, 0));
        assertFalse(MahoganyHomesScript.isOnPlane(null, 1));
    }

    @Test
    void isOnPlaneComparesPlayerPlane() {
        assertTrue(MahoganyHomesScript.isOnPlane(new WorldPoint(2615, 3293, 0), 0));
        assertTrue(MahoganyHomesScript.isOnPlane(new WorldPoint(2615, 3293, 1), 1));
        assertFalse(MahoganyHomesScript.isOnPlane(new WorldPoint(2615, 3293, 1), 0));
    }

    @Test
    void contractIsDroppedAfterTwoUnrewardedHomeownerTalks() {
        MahoganyHomesScript script = new MahoganyHomesScript();
        assertFalse(script.shouldDropContract(Home.ROSS, Home.ROSS));
        assertTrue(script.shouldDropContract(Home.ROSS, Home.ROSS));
    }

    @Test
    void rewardedHomeownerTalkResetsUnrewardedCount() {
        MahoganyHomesScript script = new MahoganyHomesScript();
        assertFalse(script.shouldDropContract(Home.ROSS, Home.ROSS));
        assertFalse(script.shouldDropContract(Home.ROSS, null));
        assertFalse(script.shouldDropContract(Home.ROSS, Home.ROSS));
        assertTrue(script.shouldDropContract(Home.ROSS, Home.ROSS));
    }

    @Test
    void unrewardedTalksAreCountedPerHome() {
        MahoganyHomesScript script = new MahoganyHomesScript();
        assertFalse(script.shouldDropContract(Home.ROSS, Home.ROSS));
        assertFalse(script.shouldDropContract(Home.BARBARA, Home.BARBARA));
        assertTrue(script.shouldDropContract(Home.BARBARA, Home.BARBARA));
        assertFalse(script.shouldDropContract(null, null));
    }

    private static MahoganyHomesScript scriptWithPlugin() {
        MahoganyHomesScript script = new MahoganyHomesScript();
        script.plugin = new MahoganyHomesPlugin();
        return script;
    }

    @Test
    void pickLadderPrefersReachableLadderOverNearerSealedOne() {
        WorldPoint player = new WorldPoint(2614, 3314, 0);
        WorldPoint sealed = new WorldPoint(2617, 3315, 0);
        WorldPoint open = new WorldPoint(2610, 3320, 0);
        assertEquals(open, MahoganyHomesScript.pickLadder(Arrays.asList(sealed, open),
                open::equals, wp -> wp.distanceTo(player)));
    }

    @Test
    void pickLadderFallsBackToNearestWhenNoneReachable() {
        WorldPoint player = new WorldPoint(2614, 3314, 0);
        WorldPoint near = new WorldPoint(2617, 3315, 0);
        WorldPoint far = new WorldPoint(2610, 3320, 0);
        assertEquals(near, MahoganyHomesScript.pickLadder(Arrays.asList(far, near),
                wp -> false, wp -> wp.distanceTo(player)));
    }

    @Test
    void pickLadderIsNullWithoutLadders() {
        assertNull(MahoganyHomesScript.pickLadder(Collections.<WorldPoint>emptyList(),
                wp -> true, wp -> 0));
    }

    @Test
    void homeLadderRejectsSameLadderInNeighbouringHouses() {
        assertTrue(MahoganyHomesScript.isHomeLadder(Home.ROSS, new WorldPoint(2617, 3315, 0), 0));
        assertTrue(MahoganyHomesScript.isHomeLadder(Home.ROSS, new WorldPoint(2617, 3315, 1), 1));
        assertFalse(MahoganyHomesScript.isHomeLadder(Home.ROSS, new WorldPoint(2617, 3323, 0), 0));
        assertFalse(MahoganyHomesScript.isHomeLadder(Home.ROSS, new WorldPoint(2617, 3323, 1), 1));
        assertFalse(MahoganyHomesScript.isHomeLadder(Home.ROSS, new WorldPoint(2610, 3306, 0), 0));
    }

    @Test
    void homeLadderRejectsLadderOnAnotherFloor() {
        assertFalse(MahoganyHomesScript.isHomeLadder(Home.ROSS, new WorldPoint(2617, 3315, 1), 0));
        assertFalse(MahoganyHomesScript.isHomeLadder(Home.ROSS, null, 0));
    }

    @Test
    void homeLadderKeepsBothStaircasesOfNoella() {
        assertTrue(MahoganyHomesScript.isHomeLadder(Home.NOELLA, new WorldPoint(2655, 3322, 0), 0));
        assertTrue(MahoganyHomesScript.isHomeLadder(Home.NOELLA, new WorldPoint(2662, 3321, 0), 0));
    }
}
