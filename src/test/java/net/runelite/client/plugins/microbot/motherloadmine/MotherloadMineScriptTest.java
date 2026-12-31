package net.runelite.client.plugins.microbot.motherloadmine;

import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.api.player.models.Rs2PlayerModel;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsStackCompareID;
import net.runelite.client.plugins.microbot.motherloadmine.enums.MLMMiningSpot;
import net.runelite.client.plugins.microbot.util.antiban.enums.Activity;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class MotherloadMineScriptTest {
    @Test
    void missingAntibanActivityFallsBackToGeneralMining() {
        assertEquals(Activity.GENERAL_MINING.getActivityIntensity(), MotherloadMineScript.miningIntensity(null));
    }

    @Test
    void usesConfiguredAntibanActivityIntensity() {
        assertEquals(Activity.GENERAL_COMBAT.getActivityIntensity(), MotherloadMineScript.miningIntensity(Activity.GENERAL_COMBAT));
    }

    @Test
    void missingLocalPlayerHasNoWorldLocation() {
        assertNull(MotherloadMineScript.worldLocationOf(null));
    }

    @Test
    void localPlayerWorldLocationIsReturned() {
        WorldPoint location = new WorldPoint(3750, 5670, 0);
        Player player = mock(Player.class);
        when(player.getWorldLocation()).thenReturn(location);
        assertEquals(location, MotherloadMineScript.worldLocationOf(player));
    }

    @Test
    void localPlayerNextToVeinDoesNotCountAsCrowding() {
        WorldPoint vein = new WorldPoint(3730, 5660, 0);
        Player self = mock(Player.class);
        Rs2PlayerModel model = mock(Rs2PlayerModel.class);
        when(model.getPlayer()).thenReturn(self);
        when(model.getWorldLocation()).thenReturn(vein.dx(1));
        assertFalse(MotherloadMineScript.isOtherPlayerNear(model, self, vein));
    }

    @Test
    void otherPlayerNextToVeinCountsAsCrowding() {
        WorldPoint vein = new WorldPoint(3730, 5660, 0);
        Rs2PlayerModel model = mock(Rs2PlayerModel.class);
        when(model.getPlayer()).thenReturn(mock(Player.class));
        when(model.getWorldLocation()).thenReturn(vein.dx(2));
        assertTrue(MotherloadMineScript.isOtherPlayerNear(model, mock(Player.class), vein));
    }

    @Test
    void otherPlayerFarFromVeinOrWithoutLocationIsIgnored() {
        WorldPoint vein = new WorldPoint(3730, 5660, 0);
        Rs2PlayerModel far = mock(Rs2PlayerModel.class);
        when(far.getPlayer()).thenReturn(mock(Player.class));
        when(far.getWorldLocation()).thenReturn(vein.dx(3));
        Rs2PlayerModel unknown = mock(Rs2PlayerModel.class);
        when(unknown.getPlayer()).thenReturn(mock(Player.class));
        Player self = mock(Player.class);
        assertFalse(MotherloadMineScript.isOtherPlayerNear(far, self, vein));
        assertFalse(MotherloadMineScript.isOtherPlayerNear(unknown, self, vein));
        assertFalse(MotherloadMineScript.isOtherPlayerNear(null, self, vein));
    }

    @Test
    void crowdingCheckReadsEachPlayerLocationOnce() {
        WorldPoint vein = new WorldPoint(3730, 5660, 0);
        Rs2PlayerModel model = mock(Rs2PlayerModel.class);
        when(model.getPlayer()).thenReturn(mock(Player.class));
        when(model.getWorldLocation()).thenReturn(vein.dx(1));
        assertTrue(MotherloadMineScript.isOtherPlayerNear(model, mock(Player.class), vein));
        verify(model, times(1)).getWorldLocation();
    }

    @Test
    void playerSnapshotSkipsSelfAndUnknownLocationsWithOneReadPerPlayer() {
        WorldPoint near = new WorldPoint(3731, 5660, 0);
        Player self = mock(Player.class);
        Rs2PlayerModel own = mock(Rs2PlayerModel.class);
        when(own.getPlayer()).thenReturn(self);
        Rs2PlayerModel other = mock(Rs2PlayerModel.class);
        when(other.getPlayer()).thenReturn(mock(Player.class));
        when(other.getWorldLocation()).thenReturn(near);
        Rs2PlayerModel unknown = mock(Rs2PlayerModel.class);
        when(unknown.getPlayer()).thenReturn(mock(Player.class));

        List<WorldPoint> locations = MotherloadMineScript.otherPlayerLocations(Arrays.asList(own, other, null, unknown), self);

        assertEquals(Collections.singletonList(near), locations);
        verify(own, never()).getWorldLocation();
        verify(other, times(1)).getWorldLocation();
        verify(unknown, times(1)).getWorldLocation();
        assertTrue(MotherloadMineScript.otherPlayerLocations(null, self).isEmpty());
    }

    @Test
    void veinIsCrowdedOnlyWhenASnapshotLocationIsWithinTwoTiles() {
        WorldPoint vein = new WorldPoint(3730, 5660, 0);
        assertTrue(MotherloadMineScript.isCrowded(vein, Arrays.asList(vein.dx(5), vein.dy(2))));
        assertFalse(MotherloadMineScript.isCrowded(vein, Collections.singletonList(vein.dx(3))));
        assertFalse(MotherloadMineScript.isCrowded(vein, Collections.emptyList()));
        assertFalse(MotherloadMineScript.isCrowded(vein, null));
        assertFalse(MotherloadMineScript.isCrowded(null, Collections.singletonList(vein)));
    }

    @Test
    void veinsOutsideTheSelectedAreaAreRejected() {
        WorldPoint westLower = new WorldPoint(3730, 5660, 0);
        WorldPoint southLower = new WorldPoint(3750, 5645, 0);
        WorldPoint westUpper = new WorldPoint(3750, 5680, 0);
        WorldPoint eastUpper = new WorldPoint(3760, 5670, 0);

        assertTrue(MotherloadMineScript.isInMiningArea(MLMMiningSpot.WEST_LOWER, westLower));
        assertTrue(MotherloadMineScript.isInMiningArea(MLMMiningSpot.WEST_MID, westLower));
        assertFalse(MotherloadMineScript.isInMiningArea(MLMMiningSpot.WEST_LOWER, southLower));
        assertTrue(MotherloadMineScript.isInMiningArea(MLMMiningSpot.SOUTH_WEST, southLower));
        assertTrue(MotherloadMineScript.isInMiningArea(MLMMiningSpot.SOUTH_EAST, southLower));
        assertFalse(MotherloadMineScript.isInMiningArea(MLMMiningSpot.SOUTH_EAST, westLower));
        assertTrue(MotherloadMineScript.isInMiningArea(MLMMiningSpot.WEST_UPPER, westUpper));
        assertFalse(MotherloadMineScript.isInMiningArea(MLMMiningSpot.WEST_UPPER, eastUpper));
        assertTrue(MotherloadMineScript.isInMiningArea(MLMMiningSpot.EAST_UPPER, eastUpper));
        assertFalse(MotherloadMineScript.isInMiningArea(MLMMiningSpot.EAST_UPPER, westUpper));
        assertFalse(MotherloadMineScript.isInMiningArea(MLMMiningSpot.IDLE, westLower));
        assertFalse(MotherloadMineScript.isInMiningArea(null, westLower));
        assertFalse(MotherloadMineScript.isInMiningArea(MLMMiningSpot.WEST_LOWER, null));
    }

    @Test
    void fullInventoryOfOreWithoutHammerSkipsRepair() {
        assertFalse(MotherloadMineScript.canGetHammer(false, true, 0));
    }

    @Test
    void hammerCanBeObtainedWithRoomPayDirtOrHammer() {
        assertTrue(MotherloadMineScript.canGetHammer(true, true, 0));
        assertTrue(MotherloadMineScript.canGetHammer(false, false, 0));
        assertTrue(MotherloadMineScript.canGetHammer(false, true, 1));
    }

    @Test
    void bothSackSizesAreFilledBeforeEmptying() {
        assertEquals(104, sackAmountWhenEmptied(108, 26));
        assertEquals(108, sackAmountWhenEmptied(108, 27));
        assertEquals(108, sackAmountWhenEmptied(108, 28));
        assertEquals(182, sackAmountWhenEmptied(189, 26));
        assertEquals(189, sackAmountWhenEmptied(189, 27));
        assertEquals(189, sackAmountWhenEmptied(189, 28));
    }

    private static int sackAmountWhenEmptied(int maxSackSize, int slots) {
        int sackAmount = 0;
        while (!MotherloadMineScript.isSackFilled(sackAmount, maxSackSize)) {
            int payDirt = 1;
            while (!MotherloadMineScript.needsHopperDeposit(payDirt, payDirt == slots, maxSackSize - sackAmount)) payDirt++;
            assertTrue(sackAmount + payDirt <= maxSackSize);
            sackAmount = MotherloadMineScript.sackAmountAfterDeposit(sackAmount, payDirt, 0, maxSackSize);
        }
        return sackAmount;
    }

    @Test
    void payDirtIsDepositedWhenItFillsTheRemainingSackSpace() {
        assertFalse(MotherloadMineScript.needsHopperDeposit(25, false, 26));
        assertTrue(MotherloadMineScript.needsHopperDeposit(26, false, 26));
        assertTrue(MotherloadMineScript.needsHopperDeposit(28, true, 108));
        assertFalse(MotherloadMineScript.needsHopperDeposit(0, true, 26));
        assertFalse(MotherloadMineScript.needsHopperDeposit(2, false, 0));
    }

    @Test
    void leftoverPayDirtMeansTheSackIsFull() {
        assertEquals(108, MotherloadMineScript.sackAmountAfterDeposit(54, 28, 2, 108));
        assertEquals(189, MotherloadMineScript.sackAmountAfterDeposit(135, 28, 7, 189));
    }

    @Test
    void depositThatDidNotHappenIsNotCounted() {
        assertEquals(54, MotherloadMineScript.sackAmountAfterDeposit(54, 28, 28, 108));
        assertEquals(82, MotherloadMineScript.sackAmountAfterDeposit(82, 26, 27, 108));
    }

    @Test
    void enabledInventorySetupIsCheckedOnceEvenWhenAPickaxeIsCarried() {
        assertTrue(MotherloadMineScript.needsInventorySetup(true, true, false));
        assertFalse(MotherloadMineScript.needsInventorySetup(true, true, true));
    }

    @Test
    void disabledInventorySetupOnlyRunsWithoutAPickaxe() {
        assertFalse(MotherloadMineScript.needsInventorySetup(true, false, false));
        assertTrue(MotherloadMineScript.needsInventorySetup(false, false, false));
        assertTrue(MotherloadMineScript.needsInventorySetup(false, true, true));
    }

    @Test
    void setupLoadFailureNamesTheSetupAndTheFailedPart() {
        assertEquals("Could not load inventory setup 'MLM': some equipment items are missing from your bank. Bank the missing items, or turn off Enable Inventory Setup.",
                MotherloadMineScript.inventorySetupLoadFailedMessage("MLM", false, true, Collections.emptyList()));
        assertTrue(MotherloadMineScript.inventorySetupLoadFailedMessage("MLM", true, false, null).contains("some inventory items"));
        assertTrue(MotherloadMineScript.inventorySetupLoadFailedMessage("MLM", false, false, Collections.emptyList()).contains("some equipment and inventory items"));
    }

    @Test
    void setupLoadFailureNamesTheMissingItemWhenTheLoaderReportsIt() {
        assertEquals("Could not load inventory setup 'MLM': Stamina potion(4) is missing from your bank. Bank more, or turn off Enable Inventory Setup.",
                MotherloadMineScript.inventorySetupLoadFailedMessage("MLM", true, false, Arrays.asList("Stamina potion(4)", "Stamina potion(4)")));
        assertEquals("Could not load inventory setup 'MLM': Gem bag, Stamina potion(4) are missing from your bank. Bank more, or turn off Enable Inventory Setup.",
                MotherloadMineScript.inventorySetupLoadFailedMessage("MLM", false, false, Arrays.asList("Gem bag", "Stamina potion(4)")));
    }

    @Test
    void noUsablePickaxeMessageSaysTheCarriedPickaxeWasBankedOnlyWhenItWas() {
        assertEquals("Your inventory setup 'MLM' has no pickaxe your Mining level can use, so your carried pickaxe was put in the bank. Add a usable pickaxe to the setup, or turn off Enable Inventory Setup.",
                MotherloadMineScript.noUsablePickaxeInSetupMessage("MLM", true));
        assertEquals("Your inventory setup 'MLM' has no pickaxe your Mining level can use. Add a usable pickaxe to the setup, or turn off Enable Inventory Setup.",
                MotherloadMineScript.noUsablePickaxeInSetupMessage("MLM", false));
    }

    @Test
    void depositKeepsSetupItemsButNotEmptySlotsPayDirtOrOre() {
        List<InventorySetupsItem> setupItems = Arrays.asList(
                setupItem(ItemID.JEWL_NECKLACE_OF_SKILLS_6, "Skills necklace(6)", true),
                setupItem(-1, "", false),
                null,
                setupItem(ItemID.PAYDIRT, "Pay-dirt", false),
                setupItem(ItemID.COAL, "Coal", false),
                setupItem(ItemID.GEM_BAG, "Gem bag", false),
                setupItem(ItemID.GEM_BAG, "Gem bag", false));

        assertEquals(Arrays.asList("Skills necklace", "Gem bag"), MotherloadMineScript.setupItemNames(setupItems));
        assertTrue(MotherloadMineScript.setupItemNames(null).isEmpty());
    }

    @Test
    void carriedHammerIsKeptAfterWaterwheelRepair() throws Exception {
        MotherloadMineScript script = new MotherloadMineScript(null, null, null, null);
        Method method = MotherloadMineScript.class.getDeclaredMethod("dropHammerIfNeeded");
        method.setAccessible(true);
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class)) {
            inventory.when(() -> Rs2Inventory.hasItem("hammer")).thenReturn(true);
            equipment.when(() -> Rs2Equipment.isWearing("hammer")).thenReturn(false);
            method.invoke(script);
            inventory.verify(() -> Rs2Inventory.drop(anyString()), never());
        }
    }

    private static InventorySetupsItem setupItem(int id, String name, boolean fuzzy) {
        return new InventorySetupsItem(id, name, 1, fuzzy, InventorySetupsStackCompareID.None, false, -1);
    }

    @Test
    void placeholderMiningSpotsHaveNoTarget() {
        assertNull(MotherloadMineScript.miningTargetOf(null));
        assertNull(MotherloadMineScript.miningTargetOf(MLMMiningSpot.IDLE));
        assertNull(MotherloadMineScript.miningTargetOf(MLMMiningSpot.ANY));
        assertNull(MotherloadMineScript.miningTargetOf(MLMMiningSpot.NORTH));
    }

    @Test
    void realMiningSpotsTargetTheirFirstWorldPoint() {
        for (MLMMiningSpot spot : MLMMiningSpot.values()) {
            if (spot.getWorldPoint() == null) continue;
            assertEquals(spot.getWorldPoint().get(0), MotherloadMineScript.miningTargetOf(spot));
        }
    }

    @Test
    void walkingToPlaceholderSpotIsNotDone() throws Exception {
        assertEquals(Boolean.FALSE, invokeWithSpot(MLMMiningSpot.IDLE, "walkToMiningSpot"));
    }

    @Test
    void repositioningTowardsPlaceholderSpotDoesNothing() throws Exception {
        assertNull(invokeWithSpot(MLMMiningSpot.IDLE, "repositionCameraAndMove"));
    }

    private static Object invokeWithSpot(MLMMiningSpot spot, String methodName) throws Exception {
        MLMMiningSpot previous = MotherloadMineScript.miningSpot;
        MotherloadMineScript script = new MotherloadMineScript(null, null, null, null);
        try {
            MotherloadMineScript.miningSpot = spot;
            Method method = MotherloadMineScript.class.getDeclaredMethod(methodName);
            method.setAccessible(true);
            try {
                return method.invoke(script);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof Exception) throw (Exception) cause;
                throw e;
            }
        } finally {
            MotherloadMineScript.miningSpot = previous;
        }
    }
}
