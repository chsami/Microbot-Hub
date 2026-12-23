package net.runelite.client.plugins.microbot.GemCrabKiller;

import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GemCrabKillerScriptTest {

    @Test
    void dharokModeAtTenHpIsNotLowEvenBelowQuarterHealth() {
        assertFalse(GemCrabKillerScript.isLowHp(true, 10, 10.1d));
    }

    @Test
    void dharokModeIsLowAtTwoHpOrLess() {
        assertTrue(GemCrabKillerScript.isLowHp(true, 2, 2.0d));
        assertTrue(GemCrabKillerScript.isLowHp(true, 1, 1.0d));
        assertFalse(GemCrabKillerScript.isLowHp(true, 3, 3.0d));
    }

    @Test
    void walkingStartWithInventorySetupChecksSetup() {
        assertTrue(GemCrabKillerScript.shouldCheckSetupAtStart(true, GemCrabKillerState.WALKING));
    }

    @Test
    void startWithoutInventorySetupSkipsCheck() {
        for (GemCrabKillerState state : GemCrabKillerState.values()) {
            assertFalse(GemCrabKillerScript.shouldCheckSetupAtStart(false, state));
        }
    }

    @Test
    void startAtCrabOrBankSkipsCheck() {
        assertFalse(GemCrabKillerScript.shouldCheckSetupAtStart(true, GemCrabKillerState.FIGHTING));
        assertFalse(GemCrabKillerScript.shouldCheckSetupAtStart(true, GemCrabKillerState.WAITING));
        assertFalse(GemCrabKillerScript.shouldCheckSetupAtStart(true, GemCrabKillerState.BANKING));
    }

    @Test
    void startWithoutOverrideAlwaysBeginsWalking() {
        for (GemCrabKillerState state : GemCrabKillerState.values()) {
            assertEquals(GemCrabKillerState.WALKING, GemCrabKillerScript.startState(false, state));
            assertEquals(state, GemCrabKillerScript.startState(true, state));
        }
    }

    @Test
    void mismatchedSetupAtWalkingStartGoesToBankOnce() {
        GemCrabKillerScript script = new GemCrabKillerScript();
        script.gemCrabKillerState = GemCrabKillerState.WALKING;
        AtomicInteger checks = new AtomicInteger();

        assertTrue(script.checkSetupOnceAtStart(true, () -> {
            checks.incrementAndGet();
            return false;
        }));
        assertEquals(GemCrabKillerState.BANKING, script.gemCrabKillerState);

        script.gemCrabKillerState = GemCrabKillerState.WALKING;
        assertFalse(script.checkSetupOnceAtStart(true, () -> {
            checks.incrementAndGet();
            return false;
        }));
        assertEquals(GemCrabKillerState.WALKING, script.gemCrabKillerState);
        assertEquals(1, checks.get());
    }

    @Test
    void matchingSetupAtWalkingStartKeepsWalking() {
        GemCrabKillerScript script = new GemCrabKillerScript();
        script.gemCrabKillerState = GemCrabKillerState.WALKING;

        assertFalse(script.checkSetupOnceAtStart(true, () -> true));
        assertEquals(GemCrabKillerState.WALKING, script.gemCrabKillerState);
    }

    @Test
    void overriddenFightingStartDoesNotCheckSetup() {
        GemCrabKillerScript script = new GemCrabKillerScript();
        script.gemCrabKillerState = GemCrabKillerState.FIGHTING;

        assertFalse(script.checkSetupOnceAtStart(true, () -> {
            throw new AssertionError("setup must not be checked");
        }));
        assertEquals(GemCrabKillerState.FIGHTING, script.gemCrabKillerState);
    }

    @Test
    void setupLoadFailureNamesSetupAndShortItem() {
        assertEquals("Could not load inventory setup 'Crab': not enough Shark in your bank (or it is broken)."
                        + " Restock or repair it, or edit the setup, then start the script again.",
                GemCrabKillerScript.setupLoadFailedMessage("Crab", List.of("Shark")));
    }

    @Test
    void setupLoadFailureListsEveryShortItem() {
        String message = GemCrabKillerScript.setupLoadFailedMessage("Crab", List.of("Rune pickaxe", "Shark", "Prayer potion(4)"));
        assertTrue(message.contains("not enough Rune pickaxe, Shark, Prayer potion(4) in your bank (or one is broken)"));
        assertTrue(message.contains("Restock or repair them"));
    }

    @Test
    void setupLoadFailureWithoutItemDoesNotClaimMissingItems() {
        String message = GemCrabKillerScript.setupLoadFailedMessage("Crab", List.of());
        assertTrue(message.startsWith("Could not load inventory setup 'Crab'. Check that your bank has every item"));
        assertTrue(message.endsWith("The log console shows which step failed."));
        assertFalse(message.contains("missing from your bank"));
    }

    @Test
    void attackingOnlyWhileTargetingThatCrab() {
        Rs2NpcModel crab = new Rs2NpcModel(npcWithIndex(42));

        assertTrue(GemCrabKillerScript.isAttacking(interactingWith(npcWithIndex(42)), crab));
        assertTrue(GemCrabKillerScript.isAttacking(npcWithIndex(42), crab));
        assertFalse(GemCrabKillerScript.isAttacking(null, crab));
        assertFalse(GemCrabKillerScript.isAttacking(interactingWith(npcWithIndex(7)), crab));
        assertFalse(GemCrabKillerScript.isAttacking(mock(Player.class), crab));
        assertFalse(GemCrabKillerScript.isAttacking(interactingWith(npcWithIndex(42)), null));
    }

    @Test
    void crabLocationChangeNamesBothMines() {
        assertEquals("No Gemstone Crab at the north mine, checking the east mine next.",
                GemCrabKillerScript.crabLocationChangeMessage(0, 1));
        assertEquals("No Gemstone Crab at the south mine, checking the north mine next.",
                GemCrabKillerScript.crabLocationChangeMessage(2, 0));
        assertEquals(GemCrabKillerScript.CRAB_LOCATIONS.size(), GemCrabKillerScript.CRAB_LOCATION_NAMES.size());
    }

    @Test
    void crabLocationStaysUntilPlayerReachesIt() {
        assertEquals(0, GemCrabKillerScript.nextCrabLocationIndex(0, null));
        assertEquals(0, GemCrabKillerScript.nextCrabLocationIndex(0, new WorldPoint(1240, 3105, 0)));
        assertEquals(1, GemCrabKillerScript.nextCrabLocationIndex(1, new WorldPoint(1274, 3168, 0)));
    }

    @Test
    void emptyCrabLocationMovesToNextOneAndWrapsAround() {
        for (int i = 0; i < GemCrabKillerScript.CRAB_LOCATIONS.size(); i++) {
            WorldPoint location = GemCrabKillerScript.CRAB_LOCATIONS.get(i);
            assertEquals((i + 1) % GemCrabKillerScript.CRAB_LOCATIONS.size(),
                    GemCrabKillerScript.nextCrabLocationIndex(i, location.dx(3)));
        }
    }

    private static NPC npcWithIndex(int index) {
        NPC npc = mock(NPC.class);
        when(npc.getIndex()).thenReturn(index);
        return npc;
    }

    private static Actor interactingWith(NPC npc) {
        return new net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel(npc);
    }

    @Test
    void normalModeKeepsQuarterHealthThreshold() {
        assertTrue(GemCrabKillerScript.isLowHp(false, 20, 24.9d));
        assertFalse(GemCrabKillerScript.isLowHp(false, 25, 25.0d));
        assertFalse(GemCrabKillerScript.isLowHp(false, 2, 50.0d));
    }
}
